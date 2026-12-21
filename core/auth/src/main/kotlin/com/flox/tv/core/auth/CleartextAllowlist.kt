package com.flox.tv.core.auth

import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Source
import okio.buffer
import okio.sink
import okio.source
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * Runtime host allowlist for cleartext (HTTP) traffic.
 * System-level network_security_config.xml sets base-config cleartextTrafficPermitted="false".
 * Only hosts explicitly configured by the user (saved Emby routes, active login/probe target,
 * user-configured danmaku/rating/chart/update endpoints, and 302 targets from an allowlisted Emby host)
 * are permitted over plain HTTP via AllowlistedHttp1Transport.
 */
object CleartextAllowlist {
    private val allowedHosts = ConcurrentHashMap.newKeySet<String>().apply {
        add("localhost")
        add("127.0.0.1")
    }
    private val allowedEndpoints = ConcurrentHashMap.newKeySet<String>()

    fun allowUrl(rawUrl: String?) {
        val url = rawUrl?.trim()?.toHttpUrlOrNull() ?: return
        if (url.scheme.equals("http", ignoreCase = true)) {
            val h = url.host.lowercase()
            allowedEndpoints.add("$h:${url.port}")
        }
    }

    fun revokeUrl(rawUrl: String?) {
        val url = rawUrl?.trim()?.toHttpUrlOrNull() ?: return
        val h = url.host.lowercase()
        allowedEndpoints.remove("$h:${url.port}")
    }

    fun allowHost(host: String?) {
        val clean = host?.trim()?.lowercase().orEmpty()
        if (clean.isNotEmpty()) allowedHosts.add(clean)
    }

    fun isEndpointAllowed(host: String, port: Int): Boolean {
        val h = host.lowercase()
        return allowedHosts.contains(h) || allowedEndpoints.contains("$h:$port")
    }

    fun isHostAllowed(host: String): Boolean {
        val h = host.lowercase()
        return allowedHosts.contains(h) || allowedEndpoints.any { it.startsWith("$h:") }
    }

    fun snapshot(): Set<String> = (allowedHosts + allowedEndpoints).toSet()
}

class ScopedCleartextInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (!req.url.scheme.equals("http", ignoreCase = true)) {
            return chain.proceed(req)
        }
        val host = req.url.host.lowercase()
        val port = req.url.port
        if (!CleartextAllowlist.isEndpointAllowed(host, port)) {
            throw IOException("已拦截未授权的明文 HTTP 请求：$host:$port（Flox 系统默认禁止明文，仅放行用户配置的服务器）")
        }
        // localhost / 127.0.0.1 are permitted in network_security_config domain-config directly
        if (host == "localhost" || host == "127.0.0.1") {
            return chain.proceed(req)
        }
        // For user-configured remote/LAN HTTP hosts, execute via app-layer HTTP/1.1 transport
        // with redirect + gzip support while respecting caller timeouts.
        return AllowlistedHttp1Transport.executeWithRedirects(
            chain = chain,
            initialRequest = req,
            connectTimeoutMs = chain.connectTimeoutMillis().coerceAtLeast(1_500),
            readTimeoutMs = chain.readTimeoutMillis().coerceAtLeast(2_000)
        )
    }
}

/**
 * Minimal, streaming-capable HTTP/1.1 client over java.net.Socket used strictly for
 * hosts explicitly allowlisted in [CleartextAllowlist] while Android's network_security_config
 * enforces base-config cleartextTrafficPermitted="false".
 */
internal object AllowlistedHttp1Transport {

    fun executeWithRedirects(
        chain: Interceptor.Chain,
        initialRequest: Request,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        maxRedirects: Int = 5
    ): Response {
        var currentReq = initialRequest
        var hops = 0
        while (true) {
            val resp = execute(currentReq, connectTimeoutMs, readTimeoutMs)
            val isRedirect = resp.code in setOf(301, 302, 303, 307, 308)
            val location = resp.header("Location")
            if (!isRedirect || location.isNullOrBlank() || hops >= maxRedirects) {
                return resp
            }
            val nextUrl = currentReq.url.resolve(location) ?: return resp
            resp.close()
            hops++
            val nextMethod = if (resp.code == 303 || ((resp.code == 301 || resp.code == 302) && !currentReq.method.equals("HEAD", true))) {
                "GET"
            } else {
                currentReq.method
            }
            val nextBuilder = currentReq.newBuilder().url(nextUrl)
            if (nextMethod != currentReq.method) {
                nextBuilder.method(nextMethod, null)
            }
            // Strip auth headers on cross-host redirect
            if (!nextUrl.host.equals(currentReq.url.host, ignoreCase = true) || nextUrl.port != currentReq.url.port) {
                nextBuilder.removeHeader("Authorization")
                nextBuilder.removeHeader("X-Emby-Token")
                nextBuilder.removeHeader("X-Emby-Authorization")
            }
            currentReq = nextBuilder.build()
            if (nextUrl.scheme.equals("https", ignoreCase = true)) {
                return chain.proceed(currentReq)
            }
            // Allow HTTP redirect target from an already-allowlisted Emby host
            CleartextAllowlist.allowUrl(nextUrl.toString())
        }
    }

    fun execute(request: Request, connectTimeoutMs: Int, readTimeoutMs: Int): Response {
        val url = request.url
        val port = url.port
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(url.host, port), connectTimeoutMs)
            socket.soTimeout = readTimeoutMs

            val sink = socket.sink().buffer()
            val source = socket.source().buffer()

            val pathAndQuery = buildString {
                append(url.encodedPath)
                url.encodedQuery?.let { append('?').append(it) }
            }
            val formattedHost = if (url.host.contains(":")) "[${url.host}]" else url.host
            val hostHeader = if (port == 80) formattedHost else "$formattedHost:$port"

            val bodyBuffer = Buffer()
            request.body?.writeTo(bodyBuffer)
            val bodySize = bodyBuffer.size

            sink.writeUtf8("${request.method} $pathAndQuery HTTP/1.1\r\n")
            if (request.header("Host") == null) {
                sink.writeUtf8("Host: $hostHeader\r\n")
            }
            if (request.header("Connection") == null) {
                sink.writeUtf8("Connection: close\r\n")
            }
            if (request.header("Accept-Encoding") == null) {
                sink.writeUtf8("Accept-Encoding: identity\r\n")
            }
            for (i in 0 until request.headers.size) {
                val name = request.headers.name(i)
                if (name.equals("Connection", ignoreCase = true)) continue
                sink.writeUtf8("$name: ${request.headers.value(i)}\r\n")
            }
            if (request.body != null) {
                request.body?.contentType()?.let { ct ->
                    if (request.header("Content-Type") == null) {
                        sink.writeUtf8("Content-Type: $ct\r\n")
                    }
                }
                if (request.header("Content-Length") == null) {
                    sink.writeUtf8("Content-Length: $bodySize\r\n")
                }
            }
            sink.writeUtf8("\r\n")
            if (bodySize > 0L) {
                sink.write(bodyBuffer, bodySize)
            }
            sink.flush()

            // Parse status line (skipping any 1xx interim responses) & cap header count
            var code: Int
            var message: String
            var respHeaders: Headers
            while (true) {
                val statusLine = source.readUtf8LineStrict(65536)
                val parts = statusLine.split(" ", limit = 3)
                code = parts.getOrNull(1)?.toIntOrNull()
                    ?: throw IOException("Invalid HTTP status line: $statusLine")
                message = parts.getOrNull(2).orEmpty()

                val headersBuilder = Headers.Builder()
                var headerCount = 0
                while (true) {
                    val line = source.readUtf8LineStrict(65536)
                    if (line.isEmpty()) break
                    if (++headerCount > 256) throw IOException("Too many HTTP response headers")
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headersBuilder.addUnsafeNonAscii(
                            line.substring(0, colon).trim(),
                            line.substring(colon + 1).trim()
                        )
                    }
                }
                respHeaders = headersBuilder.build()
                if (code !in 100..199) break
            }
            val contentType = respHeaders["Content-Type"]?.toMediaTypeOrNull()
            val contentLength = respHeaders["Content-Length"]?.toLongOrNull() ?: -1L
            val isChunked = respHeaders["Transfer-Encoding"]?.contains("chunked", ignoreCase = true) == true
            val isGzip = respHeaders["Content-Encoding"]?.contains("gzip", ignoreCase = true) == true

            val rawBodySource: Source = when {
                request.method.equals("HEAD", ignoreCase = true) || code == 204 || code == 304 -> {
                    runCatching { socket.close() }
                    Buffer()
                }
                isChunked -> ChunkedDecodingSource(source, socket)
                contentLength >= 0L -> FixedLengthClosingSource(source, socket, contentLength)
                else -> SocketClosingSource(source, socket)
            }
            val bodySource: BufferedSource = if (isGzip && rawBodySource !is Buffer) {
                okio.GzipSource(rawBodySource).buffer()
            } else {
                rawBodySource.buffer()
            }

            val responseBody = object : ResponseBody() {
                override fun contentType() = contentType
                override fun contentLength() = if (isChunked) -1L else contentLength
                override fun source() = bodySource
                override fun close() {
                    runCatching { bodySource.close() }
                    runCatching { socket.close() }
                }
            }

            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(message)
                .headers(respHeaders)
                .body(responseBody)
                .build()
        } catch (e: Exception) {
            runCatching { socket.close() }
            if (e is IOException) throw e
            throw IOException("HTTP/1.1 transport error: ${e.message}", e)
        }
    }

    private class FixedLengthClosingSource(
        delegate: Source,
        private val socket: Socket,
        private var remaining: Long
    ) : ForwardingSource(delegate) {
        override fun read(sink: Buffer, byteCount: Long): Long {
            if (remaining <= 0L) return -1L
            val toRead = minOf(byteCount, remaining)
            val n = super.read(sink, toRead)
            if (n > 0L) remaining -= n
            return n
        }

        override fun close() {
            try {
                super.close()
            } finally {
                runCatching { socket.close() }
            }
        }
    }

    private class SocketClosingSource(
        delegate: Source,
        private val socket: Socket
    ) : ForwardingSource(delegate) {
        override fun close() {
            try {
                super.close()
            } finally {
                runCatching { socket.close() }
            }
        }
    }

    private class ChunkedDecodingSource(
        private val raw: BufferedSource,
        private val socket: Socket
    ) : Source {
        private var remainingInChunk = 0L
        private var eof = false

        override fun read(sink: Buffer, byteCount: Long): Long {
            if (eof) return -1L
            if (byteCount == 0L) return 0L
            if (remainingInChunk == 0L) {
                var sizeLine = raw.readUtf8LineStrict(4096).trim()
                if (sizeLine.isEmpty()) sizeLine = raw.readUtf8LineStrict(4096).trim()
                val semi = sizeLine.indexOf(';')
                val hex = if (semi >= 0) sizeLine.substring(0, semi).trim() else sizeLine
                remainingInChunk = hex.toLongOrNull(16)
                    ?: throw IOException("Invalid chunk size: $sizeLine")
                if (remainingInChunk == 0L) {
                    eof = true
                    return -1L
                }
            }
            val toRead = minOf(byteCount, remainingInChunk)
            val read = raw.read(sink, toRead)
            if (read == -1L) {
                eof = true
                return -1L
            }
            remainingInChunk -= read
            if (remainingInChunk == 0L) {
                raw.readUtf8LineStrict(4096) // trailing CRLF
            }
            return read
        }

        override fun timeout() = raw.timeout()

        override fun close() {
            runCatching { raw.close() }
            runCatching { socket.close() }
        }
    }
}
