package com.flox.tv.core.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V0513AuditAuthTests {

    @Test
    fun h44_cleartextAllowlist_enforcesHostPortAndDropsPlaceholderHost() {
        assertFalse(CleartextAllowlist.isEndpointAllowed("emby.flox.local", 80))
        CleartextAllowlist.allowUrl("http://192.168.10.55:8096/emby")
        assertTrue(CleartextAllowlist.isEndpointAllowed("192.168.10.55", 8096))
        assertFalse(CleartextAllowlist.isEndpointAllowed("192.168.10.55", 8097))
        CleartextAllowlist.revokeUrl("http://192.168.10.55:8096/emby")
        assertFalse(CleartextAllowlist.isEndpointAllowed("192.168.10.55", 8096))
    }
}
