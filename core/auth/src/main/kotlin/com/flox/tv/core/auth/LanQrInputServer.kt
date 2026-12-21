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
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID

/**
 * Reusable temporary LAN HTTP server for phone QR-code text input on Android TV.
 * Powers Search, Danmaku Search, External API URL/Key configuration, and any manual text field.
 * Auto-closes after receiving input or 5 minutes of inactivity.
 */
class LanQrInputServer(
    private val fieldTitle: String,
    private val placeholder: String = "",
    private val initialValue: String = "",
    private val multiline: Boolean = false,
    private val onTextSubmitted: (String) -> Unit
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

    fun start(): List<String> {
        stop()
        secretToken = generateSecretToken()
        failedAttempts.set(0)
        running.set(true)
        val isolated = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serverScope = isolated
        val socket = runCatching { ServerSocket(0) }.getOrNull() ?: return emptyList()
        serverSocket = socket
        port = socket.localPort

        acceptJob = isolated.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch {
                    try {
                        handleClient(client)
                    } catch (_: Throwable) {
                        runCatching { client.close() }
                    }
                }
            }
        }

        timeoutJob = isolated.launch {
            delay(5 * 60 * 1000L)
            stop()
        }

        return LanQrSetupServer.discoverLanIpv4Addresses()
    }

    fun buildInputUrl(ip: String): String = "http://$ip:$port/input/$secretToken"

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

    private fun handleClient(socket: Socket) {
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
                    safeWriteHtml(s, 429, "<h3>错误尝试次数过多，请重新打开二维码。</h3>")
                    return
                }

                if (path != "/input/$secretToken") {
                    failedAttempts.incrementAndGet()
                    safeWriteHtml(s, 404, "<h3>二维码已失效，请重新扫描电视上的二维码。</h3>")
                    return
                }

                if (method.equals("GET", ignoreCase = true)) {
                    safeWriteHtml(s, 200, renderInputHtml())
                    return
                }

                if (method.equals("POST", ignoreCase = true)) {
                    val cappedLen = contentLength.coerceIn(0, 65_536)
                    val buf = ByteArray(cappedLen)
                    var read = 0
                    while (read < cappedLen) {
                        val n = runCatching { rawIn.read(buf, read, cappedLen - read) }.getOrDefault(-1)
                        if (n <= 0) break
                        read += n
                    }
                    val rawBody = String(buf, 0, read, Charsets.UTF_8)
                    val value = parseValue(rawBody)
                    safeWriteHtml(
                        s,
                        200,
                        """
                        <!DOCTYPE html>
                        <html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                        <title>已发送到电视</title>
                        <style>body{font-family:-apple-system,sans-serif;background:#0e1014;color:#f4f5f7;display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0;padding:24px;text-align:center}.card{background:#171a21;border:1px solid #2b303c;padding:28px;border-radius:16px;max-width:420px;width:100%}h2{color:#22c55e;margin-top:0}</style>
                        </head><body><div class="card"><h2>已回填至电视</h2><p>内容已同步至「${escapeHtml(fieldTitle)}」，可以关闭此页面。</p></div></body></html>
                        """.trimIndent()
                    )
                    if (running.get() && value.isNotBlank()) {
                        dispatchMain { onTextSubmitted(value) }
                    }
                    stop()
                }
            }
        } finally {
            activeSockets.remove(socket)
        }
    }

    private fun parseValue(body: String): String {
        val pair = body.split("&").firstOrNull { it.startsWith("value=") } ?: return ""
        val encoded = pair.substringAfter("value=")
        return runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrElse { encoded.replace("+", " ") }
    }

    private fun isSensitiveField(): Boolean {
        val lower = (fieldTitle + " " + placeholder).lowercase()
        return listOf("key", "token", "secret", "password", "密码", "密钥").any { lower.contains(it) }
    }

    private fun renderInputHtml(): String {
        val safeInitial = if (isSensitiveField()) "" else initialValue
        val inputEl = if (multiline) {
            """<textarea name="value" rows="5" placeholder="${escapeHtml(placeholder)}">${escapeHtml(safeInitial)}</textarea>"""
        } else {
            """<input name="value" type="text" autocomplete="off" autofocus placeholder="${escapeHtml(placeholder)}" value="${escapeHtml(safeInitial)}">"""
        }
        return """
        <!DOCTYPE html>
        <html lang="zh-CN">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width,initial-scale=1">
          <title>Flox · 手机扫码输入</title>
          <style>
            body{font-family:-apple-system,BlinkMacSystemFont,sans-serif;background:#0e1014;color:#f4f5f7;margin:0;padding:20px;display:flex;justify-content:center}
            .card{background:#171a21;border:1px solid #2b303c;border-radius:16px;padding:24px;max-width:460px;width:100%;margin-top:20px}
            h2{margin:0 0 8px;font-size:20px}
            p{color:#a7aebc;font-size:13px;margin:0 0 16px}
            input,textarea{width:100%;box-sizing:border-box;padding:12px;border-radius:10px;border:1px solid #333947;background:#0e1014;color:#fff;font-size:15px}
            button{width:100%;margin-top:16px;padding:13px;border:none;border-radius:999px;background:#ffffff;color:#0e1014;font-size:16px;font-weight:600;cursor:pointer}
          </style>
        </head>
        <body>
          <div class="card">
            <h2>${escapeHtml(fieldTitle)}</h2>
            <p>输入后点击发送，内容将自动填入电视端对应输入框。</p>
            <form method="POST" action="/input/$secretToken">
              $inputEl
              <button type="submit">发送到电视</button>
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

    private fun dispatchMain(block: () -> Unit) {
        val looper = runCatching { Looper.getMainLooper() }.getOrNull()
        if (looper != null) {
            if (Looper.myLooper() == looper) runCatching { block() }
            else Handler(looper).post { runCatching { block() } }
        } else {
            runCatching { block() }
        }
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
