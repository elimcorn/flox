package com.flox.tv.core.player

import android.net.Uri
import android.os.Build
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.flox.tv.core.auth.CleartextAllowlist
import com.flox.tv.core.auth.FloxHttpConstants
import com.flox.tv.core.auth.ScopedCleartextInterceptor
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * High-throughput Media3 HttpDataSource tailored for Emby + 302 cloud-drive direct links:
 * 1. Reuses a single shared OkHttpClient + ConnectionPool across all DataSource instances.
 * 2. Caches resolved 302 redirect target URLs per origin URL (15-min TTL) and evicts on expiry.
 * 3. v0.5.7 HTTP 403 Fix:
 *    - Removed forbidden `Connection: keep-alive` header (RFC 9113 §8.2.2 violation on HTTP/2
 *      that caused nginx/Cloudflare/Emby reverse proxies to return HTTP 403/400).
 *    - Replaced spoofed `Emby/4.8.10` UA with clean standard `Flox/0.5.7 ... AndroidXMedia3/1.5.1`.
 *    - Captures exact 403/error diagnostics hint (`Server`, `CF-Ray`, sanitized error body snippet)
 *      and exposes whether the 403 came from the Emby origin host vs third-party CDN.
 * 4. Injects X-Emby-Token ONLY on the active Emby host; strips it on 302 redirects to
 *    third-party storage hosts.
 */
@UnstableApi
class EmbyRedirectHttpDataSource(
    private val embyBaseUrl: String,
    private val accessToken: String,
    private val deviceAuthHeader: String
) : BaseDataSource(/* isNetwork = */ true), HttpDataSource {

    private val embyHost = embyBaseUrl.toHttpUrlOrNull()?.host.orEmpty()
    private val embyPort = embyBaseUrl.toHttpUrlOrNull()?.port ?: -1

    private var currentDataSpec: DataSpec? = null
    private var response: Response? = null
    private var inputStream: InputStream? = null
    private var opened = false
    private var bytesRemaining: Long = 0L
    private var resolvedUri: Uri? = null
    private val customHeaders = mutableMapOf<String, String>()
    var onHttpStatusObserved: ((Int, String) -> Unit)? = null
    var onHttpErrorDetailObserved: ((Int, String, String) -> Unit)? = null

    init {
        CleartextAllowlist.allowUrl(embyBaseUrl)
    }

    override fun open(dataSpec: DataSpec): Long {
        currentDataSpec = dataSpec
        transferInitializing(dataSpec)

        val originUrl = dataSpec.uri.toString()
        val cachedTarget = getCachedRedirect(originUrl)
        val resp = if (cachedTarget != null) {
            try {
                executeWithManualRedirects(
                    startUrl = cachedTarget,
                    originUrl = originUrl,
                    dataSpec = dataSpec,
                    allowExpiryRetry = true,
                    usedCachedRedirect = true
                )
            } catch (_: IOException) {
                redirectCache.remove(originUrl)
                executeWithManualRedirects(
                    startUrl = originUrl,
                    originUrl = originUrl,
                    dataSpec = dataSpec,
                    allowExpiryRetry = false,
                    usedCachedRedirect = false
                )
            }
        } else {
            executeWithManualRedirects(
                startUrl = originUrl,
                originUrl = originUrl,
                dataSpec = dataSpec,
                allowExpiryRetry = true,
                usedCachedRedirect = false
            )
        }

        response = resp
        resolvedUri = Uri.parse(resp.request.url.toString())
        val rawStream = resp.body?.byteStream()
        val buffered = if (rawStream != null) BufferedInputStream(rawStream, READ_BUFFER_BYTES) else null
        // If server ignored Range header and returned 200 OK for position > 0, skip forward safely
        // so MKV/MP4 extractors never receive offset-0 bytes when seeking (prevents 0 KB/s infinite stall).
        var effectiveContentLength = resp.body?.contentLength() ?: -1L
        if (resp.code == 200 && dataSpec.position > 0L && buffered != null) {
            var remainingToSkip = dataSpec.position
            val skipBuf = ByteArray(16 * 1024)
            while (remainingToSkip > 0L) {
                val n = buffered.read(skipBuf, 0, minOf(remainingToSkip, skipBuf.size.toLong()).toInt())
                if (n <= 0) break
                remainingToSkip -= n
            }
            if (effectiveContentLength > 0L) {
                effectiveContentLength = (effectiveContentLength - dataSpec.position).coerceAtLeast(0L)
            }
        }
        inputStream = buffered
        opened = true

        bytesRemaining = if (dataSpec.length != androidx.media3.common.C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else {
            effectiveContentLength
        }
        transferStarted(dataSpec)
        return bytesRemaining
    }

    private fun executeWithManualRedirects(
        startUrl: String,
        originUrl: String,
        dataSpec: DataSpec,
        allowExpiryRetry: Boolean,
        usedCachedRedirect: Boolean
    ): Response {
        var targetUrl = startUrl
        var redirects = 0

        while (redirects <= MAX_REDIRECTS) {
            val parsed = targetUrl.toHttpUrlOrNull()
                ?: throw HttpDataSource.HttpDataSourceException(
                    IOException("Invalid URL: $targetUrl"),
                    dataSpec,
                    androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )

            val isEmbyHost = parsed.host.equals(embyHost, ignoreCase = true) && parsed.port == embyPort
            val reqBuilder = Request.Builder().url(parsed)
                .header("User-Agent", buildStreamUserAgent())
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
            // NOTE (v0.5.7): NEVER set `Connection: keep-alive` here!
            // OkHttp manages keep-alive automatically; explicit Connection header violates HTTP/2 RFC 9113 §8.2.2
            // and causes nginx/Cloudflare/Emby reverse proxies to return HTTP 403/400.

            if (dataSpec.position > 0 || dataSpec.length != androidx.media3.common.C.LENGTH_UNSET.toLong()) {
                val rangeEnd = if (dataSpec.length != androidx.media3.common.C.LENGTH_UNSET.toLong()) {
                    (dataSpec.position + dataSpec.length - 1).toString()
                } else ""
                reqBuilder.header("Range", "bytes=${dataSpec.position}-$rangeEnd")
            }

            if (isEmbyHost) {
                if (accessToken.isNotBlank()) reqBuilder.header("X-Emby-Token", accessToken)
                if (deviceAuthHeader.isNotBlank()) reqBuilder.header("X-Emby-Authorization", deviceAuthHeader)
            }
            customHeaders.forEach { (k, v) ->
                if (!k.equals("Connection", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }

            val resp = try {
                sharedClient.newCall(reqBuilder.build()).execute()
            } catch (e: IOException) {
                if (usedCachedRedirect && allowExpiryRetry) {
                    redirectCache.remove(originUrl)
                    return executeWithManualRedirects(
                        startUrl = originUrl,
                        originUrl = originUrl,
                        dataSpec = dataSpec,
                        allowExpiryRetry = false,
                        usedCachedRedirect = false
                    )
                }
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e, dataSpec, HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }

            if (resp.code in setOf(301, 302, 303, 307, 308)) {
                val location = resp.header("Location")
                resp.close()
                if (location.isNullOrBlank()) {
                    throw HttpDataSource.InvalidResponseCodeException(
                        resp.code, resp.message, null, resp.headers.toMultimap(), dataSpec, ByteArray(0)
                    )
                }
                val nextUrl = parsed.resolve(location)?.toString() ?: location
                if (isEmbyHost) {
                    CleartextAllowlist.allowUrl(nextUrl)
                }
                targetUrl = nextUrl
                redirects++
                continue
            }

            // Only retry expired third-party CDN links once; NEVER hammer Emby origin on 401/403
            if (resp.code in setOf(401, 403, 404, 410) && !isEmbyHost && allowExpiryRetry) {
                resp.close()
                redirectCache.remove(originUrl)
                return executeWithManualRedirects(
                    startUrl = originUrl,
                    originUrl = originUrl,
                    dataSpec = dataSpec,
                    allowExpiryRetry = false,
                    usedCachedRedirect = false
                )
            }

            if (!resp.isSuccessful) {
                val code = resp.code
                val msg = resp.message
                val headers = resp.headers.toMultimap()
                val sanitized = EmbyStreamUrlBuilder.sanitizeForDiagnostics(targetUrl)
                val hint = buildHttpErrorHint(resp, isEmbyHost)
                onHttpStatusObserved?.invoke(code, sanitized)
                onHttpErrorDetailObserved?.invoke(code, sanitized, hint)
                resp.close()
                throw HttpDataSource.InvalidResponseCodeException(
                    code, msg, null, headers, dataSpec, ByteArray(0)
                )
            }

            if (redirects > 0 && targetUrl != originUrl) {
                putCachedRedirect(originUrl, targetUrl)
            }
            return resp
        }

        throw HttpDataSource.HttpDataSourceException(
            IOException("Too many redirects (> $MAX_REDIRECTS)"),
            dataSpec,
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            HttpDataSource.HttpDataSourceException.TYPE_OPEN
        )
    }

    private fun buildHttpErrorHint(resp: Response, isEmbyHost: Boolean): String {
        val hostRole = if (isEmbyHost) "Emby源站" else "302直链节点"
        val serverHeader = resp.header("Server")?.take(40)
        val cfRay = resp.header("CF-Ray")?.take(24)
        val contentType = resp.header("Content-Type").orEmpty().lowercase()
        val bodySnippet = if (contentType.contains("text") || contentType.contains("json") || contentType.isBlank()) {
            runCatching {
                resp.peekBody(256L).string()
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(120)
            }.getOrNull()?.takeIf { it.isNotBlank() }
        } else null

        val parts = buildList {
            add("来源:$hostRole")
            if (!serverHeader.isNullOrBlank()) add("Server:$serverHeader")
            if (!cfRay.isNullOrBlank()) add("CF-WAF")
            if (!bodySnippet.isNullOrBlank()) add("响应:$bodySnippet")
        }
        return parts.joinToString(" · ")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return androidx.media3.common.C.RESULT_END_OF_INPUT
        val stream = inputStream ?: return androidx.media3.common.C.RESULT_END_OF_INPUT
        val toRead = if (bytesRemaining > 0) minOf(length.toLong(), bytesRemaining).toInt() else length
        val read = try {
            stream.read(buffer, offset, toRead)
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e, currentDataSpec!!, HttpDataSource.HttpDataSourceException.TYPE_READ
            )
        }
        if (read == -1) return androidx.media3.common.C.RESULT_END_OF_INPUT
        if (bytesRemaining > 0) bytesRemaining -= read
        totalBytesReadCounter.addAndGet(read.toLong())
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = resolvedUri ?: currentDataSpec?.uri

    override fun getResponseCode(): Int = response?.code ?: -1

    override fun getResponseHeaders(): Map<String, List<String>> =
        response?.headers?.toMultimap() ?: emptyMap()

    override fun setRequestProperty(name: String, value: String) {
        if (!name.equals("Connection", ignoreCase = true)) {
            customHeaders[name] = value
        }
    }

    override fun clearRequestProperty(name: String) {
        customHeaders.remove(name)
    }

    override fun clearAllRequestProperties() {
        customHeaders.clear()
    }

    override fun close() {
        runCatching { inputStream?.close() }
        runCatching { response?.close() }
        inputStream = null
        response = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(
        private val embyBaseUrl: String,
        private val accessToken: String,
        private val deviceAuthHeader: String,
        private val onHttpStatusObserved: ((Int, String) -> Unit)? = null,
        private val onHttpErrorDetailObserved: ((Int, String, String) -> Unit)? = null
    ) : HttpDataSource.Factory {
        private val defaultProps = mutableMapOf<String, String>()

        override fun createDataSource(): HttpDataSource {
            return EmbyRedirectHttpDataSource(embyBaseUrl, accessToken, deviceAuthHeader).apply {
                this.onHttpStatusObserved = this@Factory.onHttpStatusObserved
                this.onHttpErrorDetailObserved = this@Factory.onHttpErrorDetailObserved
                defaultProps.forEach { (k, v) -> setRequestProperty(k, v) }
            }
        }

        override fun setDefaultRequestProperties(defaultRequestProperties: Map<String, String>): HttpDataSource.Factory {
            defaultProps.clear()
            defaultProps.putAll(defaultRequestProperties)
            return this
        }
    }

    internal data class CachedRedirect(
        val resolvedUrl: String,
        val expiresAtMs: Long
    )

    companion object {
        private const val MAX_REDIRECTS = 8
        private const val READ_BUFFER_BYTES = 64 * 1024
        private val totalBytesReadCounter = AtomicLong(0L)

        fun getTotalBytesRead(): Long = totalBytesReadCounter.get()
        private const val REDIRECT_CACHE_TTL_MS = 15 * 60_000L
        private const val REDIRECT_CACHE_MAX_SIZE = 32

        fun buildStreamUserAgent(): String = FloxHttpConstants.USER_AGENT

        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .addInterceptor(ScopedCleartextInterceptor())
                .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
                .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        private val redirectCache = ConcurrentHashMap<String, CachedRedirect>()

        internal fun putCachedRedirect(originUrl: String, resolvedUrl: String, nowMs: Long = System.currentTimeMillis()) {
            if (redirectCache.size >= REDIRECT_CACHE_MAX_SIZE) {
                redirectCache.clear()
            }
            redirectCache[originUrl] = CachedRedirect(resolvedUrl, nowMs + REDIRECT_CACHE_TTL_MS)
        }

        internal fun getCachedRedirect(originUrl: String, nowMs: Long = System.currentTimeMillis()): String? {
            val entry = redirectCache[originUrl] ?: return null
            if (nowMs >= entry.expiresAtMs) {
                redirectCache.remove(originUrl)
                return null
            }
            return entry.resolvedUrl
        }

        internal fun clearRedirectCache() {
            redirectCache.clear()
        }
    }
}
