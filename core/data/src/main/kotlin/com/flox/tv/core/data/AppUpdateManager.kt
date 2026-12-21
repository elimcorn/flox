package com.flox.tv.core.data

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.flox.tv.core.auth.CleartextAllowlist
import com.flox.tv.core.auth.ScopedCleartextInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.flox.tv.core.auth.FloxHttpConstants
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val changelog: String,
    val downloadUrl: String,
    val sha256: String = "",
    val sizeBytes: Long = 0L
)

/**
 * Silent, user-configurable in-app update checker & APK installer.
 * - Supports custom JSON manifest (`{ versionCode, versionName, changelog, arm64Url, armv7Url }`)
 *   OR standard GitHub Releases JSON (`tag_name`, `body`, `assets[]`).
 * - Never interrupts the user if updateFeedUrl is empty or network fails.
 */
class AppUpdateManager(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .addInterceptor(ScopedCleartextInterceptor())
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun checkForUpdate(feedUrl: String, currentVersionCode: Int): AppUpdateInfo? =
        withContext(Dispatchers.IO) {
            val clean = feedUrl.trim()
            if (clean.isBlank()) return@withContext null
            // v0.5.15: update feed/download must be https (was cleartext-allowlisted).
            if (!clean.startsWith("https://", ignoreCase = true)) return@withContext null

            val body = runCatching {
                val req = Request.Builder()
                    .url(clean)
                    .header("Accept", "application/json")
                    .header("User-Agent", FloxHttpConstants.USER_AGENT)
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
            }.getOrNull() ?: return@withContext null

            val parsed = parseUpdateManifest(body, isArm64 = isDeviceArm64()) ?: return@withContext null
            if (parsed.versionCode > currentVersionCode && parsed.downloadUrl.isNotBlank()) {
                parsed
            } else null
        }

    suspend fun downloadAndLaunchInstaller(info: AppUpdateInfo): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(info.downloadUrl.startsWith("https://", ignoreCase = true)) { "更新下载地址必须为 https" }
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val safeName = info.versionName.replace(Regex("[^0-9A-Za-z._-]"), "_")
            val apkFile = File(dir, "Flox-$safeName.apk")
            val tmpFile = File(dir, "Flox-$safeName.apk.part")
            val req = Request.Builder()
                .url(info.downloadUrl)
                .header("User-Agent", FloxHttpConstants.USER_AGENT)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("下载失败：HTTP ${resp.code}")
                val body = resp.body ?: error("响应体为空")
                val maxBytes = 200L * 1024 * 1024
                if (body.contentLength() > maxBytes) error("更新包过大")
                tmpFile.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    body.byteStream().use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > maxBytes) error("更新包过大")
                            out.write(buf, 0, n)
                        }
                    }
                }
            }
            if (info.sizeBytes > 0 && tmpFile.length() != info.sizeBytes) {
                tmpFile.delete(); error("更新包大小校验失败")
            }
            if (info.sha256.isNotBlank()) {
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                tmpFile.inputStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(info.sha256.trim(), ignoreCase = true)) {
                    tmpFile.delete(); error("更新包 SHA-256 校验失败")
                }
            }
            if (apkFile.exists()) apkFile.delete()
            check(tmpFile.renameTo(apkFile)) { "更新包落盘失败" }

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            apkFile
        }
    }

    private fun isDeviceArm64(): Boolean =
        Build.SUPPORTED_ABIS.any { it.contains("arm64", ignoreCase = true) }

    companion object {
        fun parseUpdateManifest(rawJson: String, isArm64: Boolean): AppUpdateInfo? {
            val obj = runCatching { Json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null

            // Format A: Direct Flox JSON manifest
            val explicitCode = obj["versionCode"]?.jsonPrimitive?.intOrNull
            if (explicitCode != null) {
                val vName = obj["versionName"]?.jsonPrimitive?.contentOrNull ?: explicitCode.toString()
                val notes = obj["changelog"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val url = if (isArm64) {
                    obj["arm64Url"]?.jsonPrimitive?.contentOrNull ?: obj["downloadUrl"]?.jsonPrimitive?.contentOrNull
                } else {
                    obj["armv7Url"]?.jsonPrimitive?.contentOrNull ?: obj["downloadUrl"]?.jsonPrimitive?.contentOrNull
                }.orEmpty()
                val sha = obj["sha256"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val size = obj["sizeBytes"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                return AppUpdateInfo(explicitCode, vName, notes, url, sha, size)
            }

            // Format B: GitHub Releases latest API
            val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.removePrefix("v") ?: return null
            val parts = tag.split(".").mapNotNull { it.toIntOrNull() }
            val code = if (parts.size >= 3) parts[0] * 10000 + parts[1] * 100 + parts[2] else return null
            val notes = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val assets = runCatching { obj["assets"]?.jsonArray }.getOrNull() ?: return null
            val abiKeyword = if (isArm64) "arm64-v8a" else "armeabi-v7a"
            val matchedAsset = assets.firstOrNull { a ->
                runCatching { a.jsonObject }.getOrNull()?.get("name")?.jsonPrimitive?.contentOrNull?.contains(abiKeyword, ignoreCase = true) == true
            } ?: assets.firstOrNull { a ->
                runCatching { a.jsonObject }.getOrNull()?.get("name")?.jsonPrimitive?.contentOrNull?.endsWith(".apk", ignoreCase = true) == true
            }
            val url = matchedAsset?.let { runCatching { it.jsonObject }.getOrNull() }?.get("browser_download_url")?.jsonPrimitive?.contentOrNull.orEmpty()
            return AppUpdateInfo(code, tag, notes, url)
        }
    }
}
