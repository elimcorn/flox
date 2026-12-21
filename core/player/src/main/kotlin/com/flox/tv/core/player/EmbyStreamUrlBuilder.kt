package com.flox.tv.core.player

import com.flox.tv.core.data.EmbyUrlResolver

/**
 * Unified Emby stream & subtitle URL builder delegating to [EmbyUrlResolver].
 *
 * Fixes v0.5.3 HTTP 404 on reverse-proxied Emby servers (e.g. emby.example.com):
 * - DirectPlay, DirectStream, Transcode, and Subtitles ALL route through the same
 *   [EmbyUrlResolver.joinEmbyEndpoint] function shared with [com.flox.tv.core.data.ImageUrlBuilder].
 * - Never strips user-configured server path prefixes; only deduplicates genuinely repeated `/emby`.
 * - Always attaches `api_key` and `PlaySessionId` on Emby host requests; never leaks to 302 third-party CDNs.
 *
 * Design reference: Jellyfin Android TV (GPL-2.0) — URL normalization & token isolation strategy only.
 */
object EmbyStreamUrlBuilder {

    fun buildStreamUrl(
        baseUrl: String,
        itemId: String,
        mediaSourceId: String,
        playSessionId: String?,
        accessToken: String,
        method: PlayMethod,
        directStreamUrl: String?,
        transcodingUrl: String?
    ): String {
        val rawUrl = when (method) {
            PlayMethod.DIRECT_PLAY ->
                directStreamUrl?.takeIf { it.isNotBlank() }
                    ?: buildDirectPlayPath(itemId, mediaSourceId, playSessionId)
            PlayMethod.DIRECT_STREAM ->
                directStreamUrl?.takeIf { it.isNotBlank() }
                    ?: buildDirectPlayPath(itemId, mediaSourceId, playSessionId)
            PlayMethod.TRANSCODE ->
                transcodingUrl?.takeIf { it.isNotBlank() }
                    ?: directStreamUrl?.takeIf { it.isNotBlank() }
                    ?: buildDirectPlayPath(itemId, mediaSourceId, playSessionId)
        }
        return resolveAndAttachToken(
            baseUrl = baseUrl,
            rawPathOrUrl = rawUrl,
            accessToken = accessToken,
            playSessionId = playSessionId
        )
    }

    fun buildSubtitleUrl(
        baseUrl: String,
        rawDeliveryUrl: String?,
        itemId: String,
        mediaSourceId: String,
        streamIndex: Int,
        accessToken: String
    ): String? {
        val raw = rawDeliveryUrl?.takeIf { it.isNotBlank() }
            ?: "/Videos/$itemId/$mediaSourceId/Subtitles/$streamIndex/0/Stream.srt"
        return resolveAndAttachToken(baseUrl, raw, accessToken, playSessionId = null)
    }

    fun resolveAndAttachToken(
        baseUrl: String,
        rawPathOrUrl: String,
        accessToken: String,
        playSessionId: String? = null
    ): String = EmbyUrlResolver.joinEmbyEndpoint(
        baseUrl = baseUrl,
        rawPathOrUrl = rawPathOrUrl,
        accessToken = accessToken,
        playSessionId = playSessionId
    )

    fun joinWithoutDuplicatePrefix(baseUrl: String, relativePath: String): String =
        EmbyUrlResolver.joinRelativePreservingBasePrefix(baseUrl, relativePath)

    fun sanitizeForDiagnostics(url: String?): String =
        EmbyUrlResolver.sanitizeForDiagnostics(url)

    private fun buildDirectPlayPath(itemId: String, mediaSourceId: String, playSessionId: String?): String {
        val sid = if (!playSessionId.isNullOrBlank()) "&PlaySessionId=$playSessionId" else ""
        return "/Videos/$itemId/stream?Static=true&MediaSourceId=$mediaSourceId$sid"
    }

    private fun buildFallbackTranscodePath(itemId: String, mediaSourceId: String, playSessionId: String?): String {
        val sid = if (!playSessionId.isNullOrBlank()) "&PlaySessionId=$playSessionId" else ""
        return "/Videos/$itemId/master.m3u8?MediaSourceId=$mediaSourceId$sid"
    }
}
