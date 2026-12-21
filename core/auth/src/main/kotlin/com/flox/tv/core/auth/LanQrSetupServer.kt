package com.flox.tv.core.auth

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID

/**
 * Hardened temporary LAN HTTP server for TV QR-code server setup.
 * - Uses its own isolated SupervisorJob + Dispatchers.IO scope so socket/parse errors never crash the TV UI.
 * - Performs safe URL-decoding (handles raw '%' in passwords without throwing IllegalArgumentException).
 * - Dispatches UI callbacks safely on the Android Main Looper (or directly in JVM unit tests).
 * - Auto-stops on successful login (after dispatching callback) or after 5 minutes of inactivity.
 */
class LanQrSetupServer(
    private val authRepository: AuthRepository? = null,
    private val loginHandler: (suspend (server: String, username: String, password: String) -> AuthResult)? = null,
    private val onStatusChanged: (String?) -> Unit = {},
    private val onLoginSucceeded: () -> Unit
) {
    private var serverScope: CoroutineScope? = null
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var timeoutJob: Job? = null
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)
    private val failedAttempts = java.util.concurrent.atomic.AtomicInteger(0)
    private val activeSockets = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
    @Volatile
    private var secretToken = generateSecretToken()

    private fun generateSecretToken(): String =
        (UUID.randomUUID().toString() + UUID.randomUUID().toString()).replace("-", "").take(32)

    @Volatile
    var port: Int = 0
        private set

    fun start(@Suppress("UNUSED_PARAMETER") callerScope: CoroutineScope? = null): List<String> {
        stop()
        secretToken = generateSecretToken()
        failedAttempts.set(0)
        running.set(true)
        val isolated = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serverScope = isolated

        val socket = runCatching { ServerSocket(0) }.getOrElse { err ->
            dispatchMain { onStatusChanged("局域网扫码服务启动失败：${err.message ?: "端口绑定异常"}，请使用手动添加") }
            return emptyList()
        }
        serverSocket = socket
        port = socket.localPort

        acceptJob = isolated.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch {
                    try {
                        handleClient(client)
                    } catch (t: Throwable) {
                        runCatching { client.close() }
                        dispatchMain { onStatusChanged("扫码连接处理异常，请重试提交（${t.javaClass.simpleName}）") }
                    }
                }
            }
        }

        // Security rule 16.3: auto-close after 5 minutes of inactivity
        timeoutJob = isolated.launch {
            delay(5 * 60 * 1000L)
            stop()
        }

        return discoverLanIpv4Addresses()
    }

    fun buildSetupUrl(ip: String): String = "http://$ip:$port/setup/$secretToken"

    fun stop() {
        running.set(false)
        timeoutJob?.cancel()
        timeoutJob = null
        acceptJob?.cancel()
        acceptJob = null
        activeSockets.forEach { runCatching { it.close() } }
        activeSockets.clear()
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { serverScope?.cancel() }
        serverScope = null
    }

    private suspend fun executeLogin(server: String, username: String, password: String): AuthResult {
        return try {
            when {
                loginHandler != null -> loginHandler.invoke(server, username, password)
                authRepository != null -> authRepository.loginManual(server, username, password)
                else -> AuthResult.Failure(AuthErrorKind.SERVER_ERROR, "认证模块未初始化")
            }
        } catch (t: Throwable) {
            AuthResult.Failure(AuthErrorKind.UNREACHABLE, "连接服务器异常：${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun readHttpLine(input: java.io.InputStream, maxBytes: Int = 8192): String? {
        val baos = java.io.ByteArrayOutputStream(128)
        while (baos.size() < maxBytes) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("UTF-8")
            if (b == 10) break
            if (b != 13) baos.write(b)
        }
        return baos.toString("UTF-8")
    }

    private suspend fun handleClient(socket: Socket) {
        activeSockets.add(socket)
        try {
            socket.use { s ->
                s.soTimeout = 15_000
                val rawIn = s.getInputStream()
                val requestLine = runCatching { readHttpLine(rawIn) }.getOrNull() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val path = parts[1].substringBefore("?")

                var contentLength = 0
                var headerCount = 0
                while (headerCount++ < 128) {
                    val line = runCatching { readHttpLine(rawIn) }.getOrNull() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                    }
                }

                if (failedAttempts.get() >= 8) {
                    safeWriteHtml(s, 429, "<h3>错误尝试次数过多，局域网扫码服务已临时锁定，请在电视端重新打开二维码。</h3>")
                    return
                }

                if (path != "/setup/$secretToken") {
                    failedAttempts.incrementAndGet()
                    safeWriteHtml(s, 404, "<h3>链接已失效或校验码错误，请重新扫描电视上的二维码。</h3>")
                    return
                }

                if (method.equals("GET", ignoreCase = true)) {
                    safeWriteHtml(s, 200, renderFormHtml(errorMessage = null))
                    return
                }

                if (method.equals("POST", ignoreCase = true)) {
                    val cappedLen = contentLength.coerceIn(0, 32_768)
                    val buf = ByteArray(cappedLen)
                    var read = 0
                    while (read < cappedLen) {
                        val n = runCatching { rawIn.read(buf, read, cappedLen - read) }.getOrDefault(-1)
                        if (n <= 0) break
                        read += n
                    }
                    val form = parseFormUrlEncoded(String(buf, 0, read, Charsets.UTF_8))
                val server = form["server"].orEmpty().trim()
                val username = form["username"].orEmpty().trim()
                val password = form["password"].orEmpty()

                if (server.isBlank() || username.isBlank()) {
                    safeWriteHtml(s, 200, renderFormHtml("请填写服务器地址和用户名", server, username))
                    dispatchMain { onStatusChanged("手机提交缺少服务器地址或用户名") }
                    return
                }

                dispatchMain { onStatusChanged("收到手机提交，正在连接 $server ...") }

                when (val res = executeLogin(server, username, password)) {
                    is AuthResult.Success -> {
                        safeWriteHtml(
                            s,
                            200,
                            """
                            <!DOCTYPE html>
                            <html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                            <title>Flox 登录成功</title>
                            <style>body{font-family:-apple-system,sans-serif;background:#0e1014;color:#f4f5f7;display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0;padding:24px;text-align:center}.card{background:#171a21;border:1px solid #2b303c;padding:28px;border-radius:16px;max-width:420px;width:100%}h2{color:#22c55e;margin-top:0}</style>
                            </head><body><div class="card"><h2>登录成功</h2><p>已连接至 <b>${escapeHtml(res.session.serverName)}</b>，电视端正在自动进入首页。</p><p style="color:#a7aebc;font-size:13px">此局域网配置页已自动关闭，你现在可以关闭手机浏览器。</p></div></body></html>
                            """.trimIndent()
                        )
                        // H47: Only dispatch login callback if server is still active (dialog wasn't closed)
                        if (running.get()) {
                            dispatchMain {
                                onStatusChanged(null)
                                onLoginSucceeded()
                            }
                        }
                        stop()
                    }
                    is AuthResult.Failure -> {
                        failedAttempts.incrementAndGet()
                        safeWriteHtml(s, 200, renderFormHtml(errorMessage = res.message, server = server, username = username))
                        if (running.get()) {
                            dispatchMain { onStatusChanged("登录失败：${res.message}") }
                        }
                    }
                }
                }
            }
        } finally {
            activeSockets.remove(socket)
        }
    }

    private fun dispatchMain(block: () -> Unit) {
        val looper = runCatching { Looper.getMainLooper() }.getOrNull()
        if (looper != null) {
            if (Looper.myLooper() == looper) {
                runCatching { block() }
            } else {
                Handler(looper).post { runCatching { block() } }
            }
        } else {
            // Pure JVM unit test environment without Android Looper
            runCatching { block() }
        }
    }

    private fun renderFormHtml(
        errorMessage: String?,
        server: String = "",
        username: String = ""
    ): String {
        val errHtml = if (!errorMessage.isNullOrBlank()) {
            """<div class="err">${escapeHtml(errorMessage)}</div>"""
        } else ""
        return """
        <!DOCTYPE html>
        <html lang="zh-CN">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width,initial-scale=1">
          <title>Flox TV · 扫码配置 Emby</title>
          <style>
            body{font-family:-apple-system,BlinkMacSystemFont,sans-serif;background:#0e1014;color:#f4f5f7;margin:0;padding:20px;display:flex;justify-content:center}
            .card{background:#171a21;border:1px solid #2b303c;border-radius:16px;padding:24px;max-width:440px;width:100%;margin-top:20px}
            h2{margin:0 0 8px;color:#f4f5f7}
            p{color:#a7aebc;font-size:13px;line-height:1.5;margin:0 0 18px}
            label{display:block;font-size:13px;color:#cbd5e1;margin:12px 0 6px}
            input{width:100%;box-sizing:border-box;padding:12px;border-radius:10px;border:1px solid #333947;background:#0e1014;color:#fff;font-size:15px}
            button{width:100%;margin-top:20px;padding:13px;border:none;border-radius:999px;background:#ffffff;color:#0e1014;font-size:16px;font-weight:600;cursor:pointer}
            .err{background:#450a0a;border:1px solid #ef4444;color:#fecaca;padding:10px 12px;border-radius:8px;font-size:13px;margin-bottom:12px}
          </style>
        </head>
        <body>
          <div class="card">
            <h2>Flox · 连接 Emby 服务器</h2>
            <p>凭据仅在当前局域网内传输至电视，并以 Android Keystore 加密保存。</p>
            $errHtml
            <form method="POST" action="/setup/$secretToken">
              <label>服务器地址</label>
              <input name="server" type="text" required placeholder="例如 http://192.168.1.10:8096 或 https://emby.example.com" value="${escapeHtml(server)}" autocomplete="url">
              <label>用户名</label>
              <input name="username" type="text" required placeholder="输入 Emby 用户名" value="${escapeHtml(username)}" autocomplete="username">
              <label>密码（无密码可留空）</label>
              <input name="password" type="password" placeholder="输入密码" autocomplete="current-password">
              <button type="submit">连接并登录电视端</button>
            </form>
          </div>
        </body>
        </html>
        """.trimIndent()
    }

    private fun safeWriteHtml(socket: Socket, code: Int, html: String) {
        runCatching {
            val bytes = html.toByteArray(Charsets.UTF_8)
            val statusText = if (code == 200) "OK" else "Not Found"
            val header = "HTTP/1.1 $code $statusText\r\n" +
                "Content-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
            socket.getOutputStream().apply {
                write(header.toByteArray(Charsets.US_ASCII))
                write(bytes)
                flush()
            }
        }
    }

    private fun safeUrlDecode(raw: String): String =
        runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrElse {
            raw.replace("+", " ")
        }

    private fun parseFormUrlEncoded(body: String): Map<String, String> {
        if (body.isBlank()) return emptyMap()
        return body.split("&").mapNotNull { pair ->
            val idx = pair.indexOf("=")
            if (idx <= 0) null
            else safeUrlDecode(pair.substring(0, idx)) to safeUrlDecode(pair.substring(idx + 1))
        }.toMap()
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    companion object {
        fun discoverLanIpv4Addresses(): List<String> {
            val preferred = mutableListOf<String>()
            val others = mutableListOf<String>()
            val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }
                .getOrDefault(emptyList())
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
                for (addr in ni.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (ServerUrlNormalizer.isLikelyLanHost(ip)) {
                            preferred.add(ip)
                        } else if (ip.isNotBlank()) {
                            others.add(ip)
                        }
                    }
                }
            }
            return (preferred + others).distinct()
        }
    }
}
