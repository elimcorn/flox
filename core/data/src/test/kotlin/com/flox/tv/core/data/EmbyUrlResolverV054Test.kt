package com.flox.tv.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.5.5 URL resolver tests:
 * Verifies strict non-mutating path handling across all 4 server deployment shapes:
 * 1. Root server (`https://emby.example.com`) + relative path (`/Videos/...`) -> NEVER injects `/emby`
 * 2. Root server (`https://emby.example.com`) + relative path (`/emby/Videos/...`) -> keeps `/emby` verbatim
 * 3. Subpath server (`https://proxy.host/myemby` or `https://host/emby`) -> preserves subpath without duplication
 * 4. Absolute URL (same host vs 3rd-party CDN) -> keeps path verbatim; isolates Emby api_key from 3rd-party hosts
 */
class EmbyUrlResolverV054Test {

    @Test
    fun `root server with relative Videos path NEVER injects emby`() {
        val url = EmbyUrlResolver.joinEmbyEndpoint(
            baseUrl = "https://emby.example.com",
            rawPathOrUrl = "/Videos/29123/stream?Static=true&MediaSourceId=ms1",
            accessToken = "tok_example",
            playSessionId = "ps_1"
        )
        assertTrue(url.startsWith("https://emby.example.com/Videos/29123/stream?"))
        assertFalse("Must NEVER guess/inject /emby on root server", url.contains("/emby/"))
        assertTrue(url.contains("api_key=tok_example"))
        assertTrue(url.contains("PlaySessionId=ps_1"))
    }

    @Test
    fun `root server with server-returned emby path preserves emby verbatim`() {
        val url = EmbyUrlResolver.joinEmbyEndpoint(
            baseUrl = "https://emby.example.com",
            rawPathOrUrl = "/emby/Videos/29123/stream.mkv?Static=true",
            accessToken = "tok_example",
            playSessionId = "ps_2"
        )
        assertTrue(url.startsWith("https://emby.example.com/emby/Videos/29123/stream.mkv?"))
        assertFalse(url.contains("/emby/emby"))
        assertTrue(url.contains("api_key=tok_example"))
    }

    @Test
    fun `subpath server preserves custom prefix without injecting emby`() {
        val url1 = EmbyUrlResolver.joinEmbyEndpoint(
            baseUrl = "https://proxy.example.com/myemby",
            rawPathOrUrl = "/Videos/100/stream?Static=true",
            accessToken = "tok_sub"
        )
        assertTrue(url1.startsWith("https://proxy.example.com/myemby/Videos/100/stream?"))
        assertFalse(url1.contains("/myemby/emby/"))

        val url2 = EmbyUrlResolver.joinEmbyEndpoint(
            baseUrl = "https://proxy.example.com/myemby",
            rawPathOrUrl = "/myemby/Videos/100/stream?Static=true",
            accessToken = "tok_sub"
        )
        assertTrue(url2.startsWith("https://proxy.example.com/myemby/Videos/100/stream?"))
        assertFalse(url2.contains("/myemby/myemby/"))
    }

    @Test
    fun `emby-suffixed server preserves emby without duplication`() {
        val url1 = EmbyUrlResolver.joinEmbyEndpoint(
            baseUrl = "https://nas.local:8920/emby/",
            rawPathOrUrl = "/Videos/88/stream?Static=true",
            accessToken = "tok_nas"
        )
        assertTrue(url1.startsWith("https://nas.local:8920/emby/Videos/88/stream?"))
        assertFalse(url1.contains("/emby/emby"))

        val url2 = EmbyUrlResolver.joinEmbyEndpoint(
            baseUrl = "https://nas.local:8920/emby",
            rawPathOrUrl = "/emby/Videos/88/stream?Static=true",
            accessToken = "tok_nas"
        )
        assertTrue(url2.startsWith("https://nas.local:8920/emby/Videos/88/stream?"))
        assertFalse(url2.contains("/emby/emby"))
    }

    @Test
    fun `absolute URL preserves exact path and isolates token from third-party CDN`() {
        val sameHost = EmbyUrlResolver.joinEmbyEndpoint(
            baseUrl = "https://emby.example.com",
            rawPathOrUrl = "https://emby.example.com/custom/path/video.mkv?foo=1",
            accessToken = "tok_same",
            playSessionId = "ps_same"
        )
        assertTrue(sameHost.startsWith("https://emby.example.com/custom/path/video.mkv?"))
        assertTrue(sameHost.contains("api_key=tok_same"))
        assertTrue(sameHost.contains("PlaySessionId=ps_same"))

        val cdn = EmbyUrlResolver.joinEmbyEndpoint(
            baseUrl = "https://emby.example.com",
            rawPathOrUrl = "https://cdn.aliyundrive.example/file/movie.mkv?sign=xyz",
            accessToken = "tok_same",
            playSessionId = "ps_same"
        )
        assertEquals("https://cdn.aliyundrive.example/file/movie.mkv?sign=xyz", cdn)
        assertFalse(cdn.contains("tok_same"))
    }

    @Test
    fun `ImageUrlBuilder uses baseUrl directly with tag and api_key without guessing emby`() {
        val rootImg = ImageUrlBuilder.primary("https://emby.example.com", "99", "tag_abc", 400, "tok_img")!!
        assertTrue(rootImg.startsWith("https://emby.example.com/Items/99/Images/Primary?"))
        assertFalse(rootImg.contains("/emby/"))
        assertTrue(rootImg.contains("tag=tag_abc"))
        assertTrue(rootImg.contains("api_key=tok_img"))

        val subImg = ImageUrlBuilder.backdrop("https://nas.local:8096/emby", "99", "bg_1", 1920, "tok_img")!!
        assertTrue(subImg.startsWith("https://nas.local:8096/emby/Items/99/Images/Backdrop?"))
        assertTrue(subImg.contains("tag=bg_1"))
        assertTrue(subImg.contains("api_key=tok_img"))
    }

    @Test
    fun `sanitizeForDiagnostics masks secrets while keeping exact path`() {
        val masked = EmbyUrlResolver.sanitizeForDiagnostics(
            "https://emby.example.com/Videos/29123/stream?Static=true&api_key=my_secret&PlaySessionId=ps9"
        )
        assertFalse(masked.contains("my_secret"))
        assertTrue(masked.contains("https://emby.example.com/Videos/29123/stream?"))
        assertTrue(masked.contains("PlaySessionId=ps9"))
    }
}
