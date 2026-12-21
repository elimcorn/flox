package com.flox.tv.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V040CoreDataTests {

    @Test
    fun parseChartPayload_handlesDoubanAndTmdbShapes() {
        val doubanJson = """
            {
              "subjects": [
                {"id": "1292052", "title": "肖申克的救赎", "rate": "9.7", "cover": "https://img.example/1.jpg", "year": 1994},
                {"id": "1291546", "title": "霸王别姬", "rate": "9.6", "cover": "https://img.example/2.jpg"}
              ]
            }
        """.trimIndent()
        val parsed = ExternalMetadataRepository.parseChartPayload(doubanJson)
        assertEquals(2, parsed.size)
        assertEquals("肖申克的救赎", parsed[0].title)
        assertEquals("9.7", parsed[0].rating)
        assertEquals(1994, parsed[0].year)

        val tmdbJson = """
            {
              "results": [
                {"id": 550, "title": "Fight Club", "vote_average": 8.43, "poster_path": "/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg", "release_date": "1999-10-15", "overview": "Test"}
              ]
            }
        """.trimIndent()
        val tmdbParsed = ExternalMetadataRepository.parseChartPayload(tmdbJson)
        assertEquals(1, tmdbParsed.size)
        assertEquals("Fight Club", tmdbParsed[0].title)
        assertEquals(1999, tmdbParsed[0].year)
        assertTrue(tmdbParsed[0].posterUrl.orEmpty().contains("/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg"))
    }

    @Test
    fun parseUpdateManifest_handlesCustomJsonAndGithubRelease() {
        val customJson = """
            {
              "versionCode": 410,
              "versionName": "0.4.1",
              "releaseNotes": "Bug fixes",
              "arm64Url": "https://example.com/Flox-0.4.1-arm64-v8a.apk",
              "armv7Url": "https://example.com/Flox-0.4.1-armeabi-v7a.apk"
            }
        """.trimIndent()
        val arm64 = AppUpdateManager.parseUpdateManifest(customJson, isArm64 = true)
        assertNotNull(arm64)
        assertEquals(410, arm64!!.versionCode)
        assertEquals("https://example.com/Flox-0.4.1-arm64-v8a.apk", arm64.downloadUrl)

        val armv7 = AppUpdateManager.parseUpdateManifest(customJson, isArm64 = false)
        assertEquals("https://example.com/Flox-0.4.1-armeabi-v7a.apk", armv7!!.downloadUrl)

        val ghJson = """
            {
              "tag_name": "v0.5.0",
              "body": "Major update",
              "assets": [
                {"name": "Flox-0.5.0-arm64-v8a.apk", "browser_download_url": "https://github.com/org/flox/Flox-0.5.0-arm64-v8a.apk"}
              ]
            }
        """.trimIndent()
        val gh = AppUpdateManager.parseUpdateManifest(ghJson, isArm64 = true)
        assertNotNull(gh)
        assertEquals("0.5.0", gh!!.versionName)
        assertTrue(gh.versionCode > 400)

        assertNull(AppUpdateManager.parseUpdateManifest("{invalid", isArm64 = true))
    }
}
