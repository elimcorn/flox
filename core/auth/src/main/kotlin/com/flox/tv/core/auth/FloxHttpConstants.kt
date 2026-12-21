package com.flox.tv.core.auth

/**
 * Single authoritative HTTP User-Agent used across ALL Flox network stacks
 * (Emby API, Coil image loader, Media3 stream/subtitle DataSource, Danmaku,
 * external metadata, route speed-test, and update checks).
 *
 * Strictly forbids OkHttp default UA, AndroidXMedia3 default UA, or spoofed Emby UAs
 * so Cloudflare/nginx WAF rules never return HTTP 403.
 */
object FloxHttpConstants {
    const val USER_AGENT: String = "Flox/0.5.16 (Android TV)"
}
