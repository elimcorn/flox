package com.flox.tv.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V0513AuditDataTests {

    @Test
    fun h31_imageUrlBuilder_encodesSpecialCharactersSafely() {
        val url = ImageUrlBuilder.primary(
            baseUrl = "https://emby.example.com/emby",
            itemId = "item 123/abc",
            tag = "tag+with&special=chars",
            maxWidth = 400,
            accessToken = "tok&en=1"
        )
        assertNotNull(url)
        assertTrue(url!!.contains("item%20123%2Fabc"))
        assertTrue(url.contains("tag=tag%2Bwith%26special%3Dchars"))
        assertTrue(url.contains("api_key=tok%26en%3D1"))
    }

    @Test
    fun h38_resolveIncludeItemTypes_supportsHomeVideosAndMixed() {
        assertEquals("Video,Movie", resolveIncludeItemTypes("homevideos"))
        assertEquals("Movie,Series,Video", resolveIncludeItemTypes("mixed"))
        assertEquals("MusicVideo", resolveIncludeItemTypes("musicvideos"))
        assertEquals("Movie", resolveIncludeItemTypes("movies"))
        assertEquals("Series", resolveIncludeItemTypes("tvshows"))
    }
}
