package com.flox.tv.core.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerUrlNormalizerTest {

    @Test
    fun `lan ip without scheme prioritizes http 8096`() {
        val candidates = ServerUrlNormalizer.buildProbeCandidates("192.168.1.100")
        assertTrue(candidates.isNotEmpty())
        assertEquals("http://192.168.1.100:8096", candidates.first())
        assertTrue(candidates.contains("https://192.168.1.100:8920"))
    }

    @Test
    fun `domain without scheme prioritizes https`() {
        val candidates = ServerUrlNormalizer.buildProbeCandidates("emby.example.com")
        assertEquals("https://emby.example.com", candidates.first())
        assertTrue(candidates.contains("https://emby.example.com:8920"))
        assertTrue(candidates.contains("http://emby.example.com:8096"))
    }

    @Test
    fun `explicit scheme and port preserves subpath`() {
        val candidates = ServerUrlNormalizer.buildProbeCandidates("https://emby.example.com:8443/emby/")
        assertEquals(listOf("https://emby.example.com:8443/emby"), candidates)
    }
}
