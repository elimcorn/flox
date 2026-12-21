package com.flox.tv.core.data

import android.content.Context
import com.flox.tv.core.auth.AccountEntity
import com.flox.tv.core.auth.AuthRepository
import com.flox.tv.core.auth.ServerRouteEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

@Serializable
data class BackupAccountRecord(
    val id: String,
    val serverId: String,
    val serverName: String,
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarKey: String,
    val accentHex: String,
    val sortOrder: Int,
    /**
     * Security design: Plaintext passwords are NEVER exported.
     * Existing Keystore-encrypted token is omitted across devices (since Android Keystore keys are device-bound);
     * after restoring on a new device, user simply re-authenticates once while keeping all routes, appearance,
     * settings, and playback memories intact. On the SAME device, existing encrypted credentials are preserved.
     */
    val routes: List<BackupRouteRecord> = emptyList()
)

@Serializable
data class BackupRouteRecord(
    val id: String,
    val label: String,
    val baseUrl: String,
    val isSelected: Boolean,
    val allowSelfSignedCert: Boolean = false
)

@Serializable
data class BackupSelectionRecord(
    val selectionKey: String,
    val accountId: String,
    val itemId: String,
    val mediaSourceId: String? = null,
    val audioLanguage: String? = null,
    val audioTrackTitle: String? = null,
    val subtitleLanguage: String? = null,
    val subtitleTrackTitle: String? = null,
    val subtitlesDisabled: Boolean = false,
    val secondarySubtitleIndex: Int? = null,
    val secondarySubtitleLang: String? = null,
    val danmakuEnabled: Boolean? = null,
    val danmakuSourceUrl: String? = null,
    val dandanAnimeId: Int? = null,
    val dandanAnimeTitle: String? = null,
    val dandanEpisodeOffset: Int = 0
)

@Serializable
data class BackupSeasonSegmentRecord(
    val seasonKey: String,
    val accountId: String,
    val seriesId: String,
    val seasonNumber: Int,
    val introStartMs: Long? = null,
    val introEndMs: Long? = null,
    val outroStartMs: Long? = null,
    val outroEndMs: Long? = null
)

@Serializable
data class FloxBackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val appVersion: String = "",
    val containsPlaintextPasswords: Boolean = false,
    val accounts: List<BackupAccountRecord> = emptyList(),
    val settings: UserSettings = UserSettings(),
    val homeSections: List<HomeSectionConfig> = emptyList(),
    val selections: List<BackupSelectionRecord> = emptyList(),
    val seasonSegments: List<BackupSeasonSegmentRecord> = emptyList()
)

/**
 * One-click Configuration Backup & Restore (Local JSON file + LAN QR Code HTTP portal).
 * Strictly excludes plaintext passwords; preserves same-device encrypted credentials on restore.
 */
class BackupRestoreManager(
    private val context: Context,
    private val authRepository: AuthRepository,
    private val embyRepository: EmbyRepository,
    private val settingsRepository: SettingsRepository,
    private val playbackStateDao: PlaybackStateDao
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }
    private var lanServerSocket: ServerSocket? = null
    private val lanRunning = AtomicBoolean(false)

    suspend fun exportToJson(): String = withContext(Dispatchers.IO) {
        val (accounts, routesMap) = authRepository.getAllAccountsAndRoutes()
        val settings = settingsRepository.settings.first()
        val sections = embyRepository.getHomeSectionConfigs()
        val selections = playbackStateDao.getAllSelections()
        val segments = playbackStateDao.getAllSeasonSegments()

        val payload = FloxBackupPayload(
            appVersion = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull().orEmpty(),
            accounts = accounts.map { acc ->
                BackupAccountRecord(
                    id = acc.id,
                    serverId = acc.serverId,
                    serverName = acc.serverName,
                    userId = acc.userId,
                    username = acc.username,
                    displayName = acc.displayName,
                    avatarKey = acc.avatarKey,
                    accentHex = acc.accentHex,
                    sortOrder = acc.sortOrder,
                    routes = routesMap[acc.id].orEmpty().map { r ->
                        BackupRouteRecord(r.id, r.label, r.baseUrl, r.isSelected, r.allowSelfSignedCert)
                    }
                )
            },
            // v0.5.15: never export API keys / update feed in plaintext backup.
            settings = settings.copy(
                tmdbApiKey = "", omdbApiKey = "", doubanApiKey = "",
                chartSourceApiKey = "", updateFeedUrl = ""
            ),
            homeSections = sections,
            selections = selections.map { s ->
                BackupSelectionRecord(
                    s.selectionKey, s.accountId, s.itemId, s.mediaSourceId,
                    s.audioLanguage, s.audioTrackTitle, s.subtitleLanguage, s.subtitleTrackTitle,
                    s.subtitlesDisabled, s.secondarySubtitleIndex, s.secondarySubtitleLang,
                    s.danmakuEnabled, s.danmakuSourceUrl, s.dandanAnimeId, s.dandanAnimeTitle,
                    s.dandanEpisodeOffset
                )
            },
            seasonSegments = segments.map { g ->
                BackupSeasonSegmentRecord(
                    g.seasonKey, g.accountId, g.seriesId, g.seasonNumber,
                    g.introStartMs, g.introEndMs, g.outroStartMs, g.outroEndMs
                )
            }
        )
        json.encodeToString(payload)
    }

    suspend fun exportToFile(): File = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val tmp = File(dir, "flox-backup-latest.json.tmp")
        val file = File(dir, "flox-backup-latest.json")
        tmp.writeText(exportToJson(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
        file
    }

    suspend fun importFromJson(rawJson: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = json.decodeFromString<FloxBackupPayload>(rawJson)
            // H34: Full upfront validation before mutating any local state
            require(payload.schemaVersion in 1..10) { "不支持的备份版本：${payload.schemaVersion}" }
            payload.accounts.forEach { acc ->
                require(acc.id.isNotBlank() && acc.username.isNotBlank()) { "备份账号数据不完整" }
                acc.routes.forEach { r ->
                    require(r.id.isNotBlank() && (r.baseUrl.startsWith("http://") || r.baseUrl.startsWith("https://"))) {
                        "备份线路地址无效：${r.baseUrl}"
                    }
                }
            }
            val (existingAccounts, _) = authRepository.getAllAccountsAndRoutes()
            val existingById = existingAccounts.associateBy { it.id }

            payload.accounts.forEach { bAcc ->
                val existing = existingById[bAcc.id]
                val entity = AccountEntity(
                    id = bAcc.id,
                    serverId = bAcc.serverId,
                    serverName = bAcc.serverName,
                    userId = bAcc.userId,
                    username = bAcc.username,
                    displayName = bAcc.displayName,
                    encryptedPassword = existing?.encryptedPassword.orEmpty(),
                    encryptedToken = existing?.encryptedToken.orEmpty(),
                    avatarKey = bAcc.avatarKey,
                    accentHex = bAcc.accentHex,
                    isActive = existing?.isActive ?: false,
                    sortOrder = bAcc.sortOrder
                )
                val routes = bAcc.routes.map { r ->
                    ServerRouteEntity(
                        id = r.id,
                        accountId = bAcc.id,
                        label = r.label,
                        baseUrl = r.baseUrl,
                        isSelected = r.isSelected,
                        allowSelfSignedCert = r.allowSelfSignedCert
                    )
                }
                authRepository.importAccountAndRoutes(entity, routes)
            }

            settingsRepository.update { payload.settings }
            if (payload.homeSections.isNotEmpty()) {
                embyRepository.saveHomeSectionConfigs(payload.homeSections)
            }
            payload.selections.forEach { s ->
                playbackStateDao.upsertSelection(
                    MediaSelectionEntity(
                        selectionKey = s.selectionKey,
                        accountId = s.accountId,
                        itemId = s.itemId,
                        mediaSourceId = s.mediaSourceId,
                        audioLanguage = s.audioLanguage,
                        audioTrackTitle = s.audioTrackTitle,
                        subtitleLanguage = s.subtitleLanguage,
                        subtitleTrackTitle = s.subtitleTrackTitle,
                        subtitlesDisabled = s.subtitlesDisabled,
                        secondarySubtitleIndex = s.secondarySubtitleIndex,
                        secondarySubtitleLang = s.secondarySubtitleLang,
                        danmakuEnabled = s.danmakuEnabled,
                        danmakuSourceUrl = s.danmakuSourceUrl,
                        dandanAnimeId = s.dandanAnimeId,
                        dandanAnimeTitle = s.dandanAnimeTitle,
                        dandanEpisodeOffset = s.dandanEpisodeOffset
                    )
                )
            }
            payload.seasonSegments.forEach { g ->
                playbackStateDao.upsertSeasonSegment(
                    SeasonSegmentEntity(
                        seasonKey = g.seasonKey,
                        accountId = g.accountId,
                        seriesId = g.seriesId,
                        seasonNumber = g.seasonNumber,
                        introStartMs = g.introStartMs,
                        introEndMs = g.introEndMs,
                        outroStartMs = g.outroStartMs,
                        outroEndMs = g.outroEndMs
                    )
                )
            }
            "已恢复 ${payload.accounts.size} 个账号配置、${payload.selections.size} 条播放记忆与全部设置（不含明文密码）"
        }
    }

    suspend fun importFromLocalFile(): Result<String> = withContext(Dispatchers.IO) {
        val file = File(File(context.filesDir, "exports"), "flox-backup-latest.json")
        if (!file.exists()) {
            return@withContext Result.failure(IllegalStateException("未找到本地备份文件：${file.absolutePath}"))
        }
        importFromJson(file.readText(Charsets.UTF_8))
    }

    /**
     * Starts a lightweight LAN HTTP portal so the user can scan a QR code on their phone
     * to download the backup JSON or upload a backup JSON to restore on TV.
     */
    @Volatile
    private var lanPortalToken: String = ""

    fun startLanPortal(
        exportJsonSnapshot: String,
        onImportedJson: (String) -> Unit
    ): String? {
        stopLanPortal()
        val ip = detectLanIp() ?: return null
        val server = runCatching { ServerSocket(0) }.getOrNull() ?: return null
        val token = (UUID.randomUUID().toString() + UUID.randomUUID().toString()).replace("-", "").take(32)
        lanPortalToken = token
        lanServerSocket = server
        lanRunning.set(true)
        val port = server.localPort

        Thread {
            while (lanRunning.get() && !server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                Thread { handleLanClient(sock, token, exportJsonSnapshot, onImportedJson) }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()

        return "http://$ip:$port/?token=$token"
    }

    fun stopLanPortal() {
        lanRunning.set(false)
        runCatching { lanServerSocket?.close() }
        lanServerSocket = null
    }

    private fun readHttpLine(rawIn: java.io.InputStream): String? {
        val baos = java.io.ByteArrayOutputStream()
        var prev = -1
        while (baos.size() < 8192) {
            val b = rawIn.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("UTF-8")
            if (b == 10) {
                val bytes = baos.toByteArray()
                val len = if (prev == 13 && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            baos.write(b)
            prev = b
        }
        return baos.toString("UTF-8")
    }

    private fun handleLanClient(
        socket: Socket,
        expectedToken: String,
        exportJson: String,
        onImportedJson: (String) -> Unit
    ) {
        runCatching {
            socket.soTimeout = 10_000
            val rawIn = socket.getInputStream()
            val requestLine = readHttpLine(rawIn) ?: return
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0).orEmpty()
            val fullPath = parts.getOrNull(1).orEmpty()
            val pathOnly = fullPath.substringBefore("?")
            val query = fullPath.substringAfter("?", "")
            val suppliedToken = query.split("&")
                .firstOrNull { it.startsWith("token=") }
                ?.substringAfter("token=")
                .orEmpty()
            var contentLength = 0
            while (true) {
                val line = readHttpLine(rawIn) ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }

            val out = socket.getOutputStream()
            if (expectedToken.isBlank() || suppliedToken != expectedToken) {
                val err = """{"error":"unauthorized"}""".toByteArray(Charsets.UTF_8)
                out.write("HTTP/1.1 403 Forbidden\r\nContent-Type: application/json\r\nCache-Control: no-store\r\nContent-Length: ${err.size}\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(err)
                out.flush()
                return
            }

            when {
                method == "GET" && pathOnly == "/backup.json" -> {
                    val bytes = exportJson.toByteArray(Charsets.UTF_8)
                    val hdr = "HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\nCache-Control: no-store\r\nContent-Disposition: attachment; filename=\"flox-backup.json\"\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                    out.write(hdr.toByteArray(Charsets.UTF_8))
                    out.write(bytes)
                }
                method == "POST" && pathOnly == "/restore" -> {
                    val targetLen = contentLength.coerceIn(0, 2_000_000)
                    val byteBuf = ByteArray(targetLen)
                    var read = 0
                    while (read < targetLen) {
                        val n = rawIn.read(byteBuf, read, targetLen - read)
                        if (n <= 0) break
                        read += n
                    }
                    val body = String(byteBuf, 0, read, Charsets.UTF_8)
                    val validJson = runCatching {
                        json.decodeFromString(FloxBackupPayload.serializer(), body)
                    }.isSuccess
                    if (!validJson) {
                        val bad = """{"status":"error","message":"invalid backup json"}""".toByteArray(Charsets.UTF_8)
                        out.write("HTTP/1.1 400 Bad Request\r\nContent-Type: application/json\r\nCache-Control: no-store\r\nContent-Length: ${bad.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(bad)
                    } else {
                        onImportedJson(body)
                        val ok = """{"status":"ok"}""".toByteArray(Charsets.UTF_8)
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nCache-Control: no-store\r\nContent-Length: ${ok.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(ok)
                    }
                }
                else -> {
                    val html = """
                        <!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                        <title>Flox 配置备份与恢复</title>
                        <style>body{font-family:sans-serif;background:#0b1120;color:#fff;padding:24px;max-width:560px;margin:auto}
                        a,button{display:inline-block;background:#3b82f6;color:#fff;padding:12px 18px;border-radius:8px;border:none;text-decoration:none;font-size:16px;margin:8px 0}
                        textarea{width:100%;height:180px;background:#1e293b;color:#fff;border:1px solid #334155;border-radius:8px;padding:10px}</style></head>
                        <body><h2>Flox TV 配置备份与恢复</h2>
                        <p>备份包含账号结构、线路、设置与全部剧集记忆，<b>不含明文密码</b>。</p>
                        <a href="/backup.json?token=$expectedToken" download="flox-backup.json">下载当前电视配置备份 (.json)</a>
                        <hr><h3>上传备份恢复到电视</h3>
                        <input type="file" id="f" accept=".json"><br>
                        <textarea id="t" placeholder="或直接粘贴 flox-backup.json 内容"></textarea><br>
                        <button onclick="send()">恢复到电视</button><p id="s"></p>
                        <script>
                        document.getElementById('f').onchange=e=>{const r=new FileReader();r.onload=()=>document.getElementById('t').value=r.result;r.readAsText(e.target.files[0]);};
                        async function send(){const r=await fetch('/restore?token=$expectedToken',{method:'POST',body:document.getElementById('t').value});document.getElementById('s').innerText=r.ok?'已发送到电视端恢复！':'发送失败（请检查 JSON 格式）';}
                        </script></body></html>
                    """.trimIndent().toByteArray(Charsets.UTF_8)
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: ${html.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(html)
                }
            }
            out.flush()
        }
        runCatching { socket.close() }
    }

    private fun detectLanIp(): String? {
        return runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull()
    }
}
