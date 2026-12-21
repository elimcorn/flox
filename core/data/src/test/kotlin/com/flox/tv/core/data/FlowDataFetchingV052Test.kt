package com.flox.tv.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowDataFetchingV052Test {

    @Test
    fun resolveIncludeItemTypes_neverReturnsNullOrPerson() {
        assertEquals("Movie", resolveIncludeItemTypes("movies"))
        assertEquals("Series", resolveIncludeItemTypes("tvshows"))
        assertEquals("BoxSet", resolveIncludeItemTypes("boxsets"))
        // Mixed / custom / blank libraries MUST still strictly filter to Movie,Series (never null, never Person)
        assertEquals("Movie,Series", resolveIncludeItemTypes(""))
        assertEquals("Movie,Series,Video", resolveIncludeItemTypes("mixed"))
        assertEquals("Movie,Series", resolveIncludeItemTypes("anime_custom"))
        assertFalse(resolveIncludeItemTypes("mixed").contains("Person", ignoreCase = true))
    }

    @Test
    fun personDtoMapsToPersonTypeAndIsExcludedFromPlayableMedia() {
        val personDto = BaseItemDto(id = "p1", name = "某演员", type = "Person")
        val personItem = personDto.toDomain("http://emby.local:8096")
        assertEquals(MediaType.PERSON, personItem.type)

        val playableTypes = setOf(MediaType.MOVIE, MediaType.SERIES, MediaType.EPISODE, MediaType.BOXSET)
        assertFalse(personItem.type in playableTypes)
        assertTrue(MediaType.MOVIE in playableTypes)
        assertTrue(MediaType.SERIES in playableTypes)
        assertTrue(MediaType.EPISODE in playableTypes)
        assertTrue(MediaType.BOXSET in playableTypes)
        assertFalse(MediaType.UNKNOWN in playableTypes)
    }

    @Test
    fun imageUrlBuilder_matchesFlowSpec_withQuality90AndTag() {
        val base = "http://192.168.1.10:8096/"
        val primary = ImageUrlBuilder.primary(base, "item123", "tagP", 480)
        val backdrop = ImageUrlBuilder.backdrop(base, "item123", "tagB", 1280)
        val thumb = ImageUrlBuilder.thumb(base, "item123", "tagT", 640)

        assertEquals(
            "http://192.168.1.10:8096/Items/item123/Images/Primary?maxWidth=480&quality=90&tag=tagP",
            primary
        )
        assertEquals(
            "http://192.168.1.10:8096/Items/item123/Images/Backdrop?maxWidth=1280&quality=90&tag=tagB",
            backdrop
        )
        assertEquals(
            "http://192.168.1.10:8096/Items/item123/Images/Thumb?maxWidth=640&quality=90&tag=tagT",
            thumb
        )
    }

    @Test
    fun mediaItem_displayTitle_includesSeriesNameForEpisodes() {
        val ep = MediaItem(
            id = "ep1",
            title = "第1224集",
            seriesName = "海贼王",
            type = MediaType.EPISODE
        )
        assertEquals("海贼王 · 第1224集", ep.displayTitle)

        val epAlreadyPrefixed = MediaItem(
            id = "ep2",
            title = "海贼王 第1224集",
            seriesName = "海贼王",
            type = MediaType.EPISODE
        )
        assertEquals("海贼王 第1224集", epAlreadyPrefixed.displayTitle)

        val movie = MediaItem(
            id = "mv1",
            title = "星际穿越",
            type = MediaType.MOVIE
        )
        assertEquals("星际穿越", movie.displayTitle)
    }

    @Test
    fun toDomain_usesCorrectImageTypesWithoutMixingTags() {
        val dto = BaseItemDto(
            id = "ep100",
            name = "第1224集",
            type = "Episode",
            seriesId = "ser10",
            seriesName = "海贼王",
            imageTags = mapOf("Primary" to "pTag", "Thumb" to "tTag"),
            backdropImageTags = listOf("bTag")
        )
        val domain = dto.toDomain("http://emby.local:8096")
        assertNotNull(domain.posterUrl)
        assertNotNull(domain.backdropUrl)
        assertTrue(domain.posterUrl!!.contains("/Images/Primary?"))
        assertTrue(domain.posterUrl!!.contains("tag=pTag"))
        assertTrue(domain.backdropUrl!!.contains("/Images/Backdrop?"))
        assertTrue(domain.backdropUrl!!.contains("tag=bTag"))
        assertEquals("海贼王 · 第1224集", domain.displayTitle)
    }

    @Test
    fun paginationLoop_terminatesWhenTotalRecordCountReached() {
        val total = 135
        val limit = 50
        var startIndex = 0
        val collected = mutableListOf<Int>()
        while (true) {
            val pageSize = minOf(limit, total - startIndex)
            if (pageSize <= 0) break
            repeat(pageSize) { collected.add(startIndex + it) }
            startIndex += pageSize
            if (startIndex >= total) break
        }
        assertEquals(135, collected.size)
        assertEquals(0, collected.first())
        assertEquals(134, collected.last())
    }
}
