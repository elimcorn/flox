package com.flox.tv.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class V0512AuditDataTests {

    @Test
    fun embyItemDtoToDomainMapsProviderIdsVideoTypeAndRemoteTrailers() {
        val dto = BaseItemDto(
            id = "item-123",
            name = "Test Movie",
            type = "Movie",
            videoType = "Iso",
            providerIds = mapOf("Tmdb" to " 550 ", "Imdb" to "tt0137523", "Empty" to "   "),
            remoteTrailers = listOf(
                RemoteTrailerDto(url = "https://www.youtube.com/watch?v=abc"),
                RemoteTrailerDto(url = "")
            )
        )
        val domain = dto.toDomain(baseUrl = "https://emby.example.com", accessToken = "tok")
        assertEquals("550", domain.providerIds["Tmdb"])
        assertEquals("tt0137523", domain.providerIds["Imdb"])
        assertEquals(2, domain.providerIds.size)
        assertEquals("Iso", domain.videoType)
        assertEquals(listOf("https://www.youtube.com/watch?v=abc"), domain.remoteTrailerUrls)
    }
}
