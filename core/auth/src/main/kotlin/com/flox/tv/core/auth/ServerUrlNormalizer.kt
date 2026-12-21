package com.flox.tv.core.auth

import java.net.URI

/**
 * Normalizes user-entered Emby server addresses and generates ordered probe
 * candidates with protocol and default Emby port (8096 / 8920) completion.
 */
object ServerUrlNormalizer {

    fun buildProbeCandidates(rawInput: String): List<String> {
        val trimmed = rawInput.trim().trimEnd('/')
        if (trimmed.isEmpty()) return emptyList()

        val hasScheme = trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)

        if (hasScheme) {
            val normalized = ensureCanonical(trimmed)
            val parsed = runCatching { URI(normalized) }.getOrNull()
            val list = mutableListOf(normalized)
            if (parsed != null && parsed.port == -1 && !parsed.host.isNullOrBlank()) {
                val defaultPort = if (parsed.scheme.equals("https", true)) 8920 else 8096
                list.add(withPort(parsed, defaultPort))
            }
            return list.distinct()
        }

        // No scheme supplied: try https (443, 8920) and http (8096, 80)
        val httpsBase = ensureCanonical("https://$trimmed")
        val httpBase = ensureCanonical("http://$trimmed")
        val httpsUri = runCatching { URI(httpsBase) }.getOrNull()
        val httpUri = runCatching { URI(httpBase) }.getOrNull()

        val candidates = mutableListOf<String>()
        if (httpUri != null && httpUri.port != -1) {
            // Explicit port given (e.g. 192.168.1.5:8096 or emby.example.com:8920)
            if (httpUri.port == 8920 || httpUri.port == 443) {
                candidates.add(httpsBase)
                candidates.add(httpBase)
            } else {
                candidates.add(httpBase)
                candidates.add(httpsBase)
            }
        } else {
            // Heuristic: private IP -> prefer http:8096 first; domain -> prefer https first
            val host = httpUri?.host.orEmpty()
            if (isLikelyLanHost(host)) {
                httpUri?.let { candidates.add(withPort(it, 8096)) }
                candidates.add(httpBase)
                httpsUri?.let { candidates.add(withPort(it, 8920)) }
                candidates.add(httpsBase)
            } else {
                candidates.add(httpsBase)
                httpsUri?.let { candidates.add(withPort(it, 8920)) }
                httpUri?.let { candidates.add(withPort(it, 8096)) }
                candidates.add(httpBase)
            }
        }
        return candidates.distinct()
    }

    fun isLikelyLanHost(host: String): Boolean {
        return host.startsWith("192.168.") ||
            host.startsWith("10.") ||
            host.startsWith("127.") ||
            host.equals("localhost", ignoreCase = true) ||
            Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.").containsMatchIn(host)
    }

    private fun ensureCanonical(url: String): String = url.trim().trimEnd('/')

    private fun withPort(uri: URI, port: Int): String {
        val path = uri.rawPath.orEmpty().trimEnd('/')
        return "${uri.scheme}://${uri.host}:$port$path"
    }
}
