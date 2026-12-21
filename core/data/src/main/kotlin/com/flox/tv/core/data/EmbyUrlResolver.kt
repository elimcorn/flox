package com.flox.tv.core.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Strict, non-mutating Emby endpoint URL resolver shared by video streams, subtitles, and images.
 *
 * v0.5.5 rules:
 * 1. NEVER guess, inject, delete, or deduplicate path segments (such as `/emby`).
 * 2. Absolute URL (`http://` / `https://`): preserve the URL path verbatim.
 * 3. Relative path (`/Videos/...`, `/emby/Videos/...`, `/Items/...`):
 *    - If `baseUrl` has NO path (root server, e.g. `https://emby.example.com`): prepend `scheme://host[:port]` only.
 *    - If `baseUrl` HAS a path prefix (e.g. `https://host/myemby`):
 *      - If relative path already starts with that exact prefix, prepend `scheme://host[:port]` only.
 *      - Otherwise prepend full `baseUrl` (preserving user-configured subpath).
 * 4. Attach `api_key` and optional `PlaySessionId` ONLY when targeting the Emby host,
 *    never leaking Emby tokens to third-party 302 redirect/CDN hosts.
 */
object EmbyUrlResolver {

    fun joinEmbyEndpoint(
        baseUrl: String,
        rawPathOrUrl: String,
        accessToken: String? = null,
        playSessionId: String? = null
    ): String {
        val trimmedBase = baseUrl.trim().trimEnd('/')
        val trimmedRaw = rawPathOrUrl.trim()
        if (trimmedRaw.isEmpty()) return trimmedBase

        val isAbsolute = trimmedRaw.startsWith("http://", ignoreCase = true) ||
            trimmedRaw.startsWith("https://", ignoreCase = true)

        val joined = if (isAbsolute) {
            trimmedRaw
        } else {
            joinRelativePreservingBasePrefix(trimmedBase, trimmedRaw)
        }

        val parsedJoined = joined.toHttpUrlOrNull() ?: return joined
        val parsedBase = trimmedBase.toHttpUrlOrNull()
        val isEmbyHost = parsedBase == null || (
            parsedJoined.host.equals(parsedBase.host, ignoreCase = true) &&
                parsedJoined.port == parsedBase.port
            )

        // Never inject Emby api_key into 3rd-party redirect / CDN hosts
        if (!isEmbyHost) return parsedJoined.toString()

        val builder = parsedJoined.newBuilder()
        val existingParamNames = parsedJoined.queryParameterNames.map { it.lowercase() }.toSet()
        if (!accessToken.isNullOrBlank() &&
            "api_key" !in existingParamNames &&
            "x-emby-token" !in existingParamNames
        ) {
            builder.addQueryParameter("api_key", accessToken)
        }
        if (!playSessionId.isNullOrBlank() && "playsessionid" !in existingParamNames) {
            builder.addQueryParameter("PlaySessionId", playSessionId)
        }
        return builder.build().toString()
    }

    /**
     * Joins [baseUrl] with [relativePath] WITHOUT adding, removing, or guessing `/emby`:
     * - base = "https://emby.example.com",            rel = "/Videos/1/stream"       -> "https://emby.example.com/Videos/1/stream"
     * - base = "https://emby.example.com",            rel = "/emby/Videos/1/stream"  -> "https://emby.example.com/emby/Videos/1/stream"
     * - base = "https://host/emby",           rel = "/Videos/1/stream"       -> "https://host/emby/Videos/1/stream"
     * - base = "https://host/emby",           rel = "/emby/Videos/1/stream"  -> "https://host/emby/Videos/1/stream"
     * - base = "https://proxy.host/sub",      rel = "/Videos/1/stream"       -> "https://proxy.host/sub/Videos/1/stream"
     * - base = "https://proxy.host/sub",      rel = "/sub/Videos/1/stream"   -> "https://proxy.host/sub/Videos/1/stream"
     */
    fun joinRelativePreservingBasePrefix(baseUrl: String, relativePath: String): String {
        val base = baseUrl.trim().trimEnd('/')
        val rel = if (relativePath.startsWith("/")) relativePath else "/$relativePath"

        val parsedBase = base.toHttpUrlOrNull() ?: return "$base$rel"
        val origin = "${parsedBase.scheme}://${parsedBase.host}" +
            if (isDefaultPort(parsedBase)) "" else ":${parsedBase.port}"
        val basePath = parsedBase.encodedPath.trimEnd('/')

        if (basePath.isEmpty() || basePath == "/") {
            return origin + rel
        }

        // If server already included the user's configured basePath at the start of relativePath,
        // prepend only origin so we don't duplicate basePath.
        return if (rel.startsWith("$basePath/", ignoreCase = true) || rel.equals(basePath, ignoreCase = true)) {
            origin + rel
        } else {
            origin + basePath + rel
        }
    }

    fun sanitizeForDiagnostics(url: String?): String {
        if (url.isNullOrBlank()) return "-"
        val parsed = url.toHttpUrlOrNull()
        if (parsed != null) {
            val builder = parsed.newBuilder()
            val sensitiveKeys = setOf("api_key", "x-emby-token", "token", "signature", "sig", "auth")
            for (name in parsed.queryParameterNames) {
                if (name.lowercase() in sensitiveKeys) {
                    builder.setQueryParameter(name, "***")
                }
            }
            return builder.build().toString()
        }
        return url.replace(Regex("(api_key|X-Emby-Token|token)=[^&\\s]+", RegexOption.IGNORE_CASE), "$1=***")
    }

    private fun isDefaultPort(url: HttpUrl): Boolean =
        (url.scheme == "http" && url.port == 80) || (url.scheme == "https" && url.port == 443)
}
