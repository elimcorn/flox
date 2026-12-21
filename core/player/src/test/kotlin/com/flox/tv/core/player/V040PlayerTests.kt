package com.flox.tv.core.player

import com.flox.tv.core.data.MediaSourceModel
import com.flox.tv.core.data.UserSettings
import com.flox.tv.core.data.VideoStreamModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V040PlayerTests {

    @Test
    fun refreshRateMatching_selectsExactAndIntegerMultiple() {
        val modes = listOf(
            "m60" to 60.0f,
            "m5994" to 59.94f,
            "m50" to 50.0f,
            "m24" to 24.0f,
            "m23976" to 23.976f
        )
        assertEquals("m23976", RefreshRateController.pickBestRateCandidate(modes, 23.976f)?.first)
        assertEquals("m24", RefreshRateController.pickBestRateCandidate(modes, 24.0f)?.first)
        assertEquals("m50", RefreshRateController.pickBestRateCandidate(modes, 25.0f)?.first) // 2x integer multiple
        assertEquals("m5994", RefreshRateController.pickBestRateCandidate(modes, 59.94f)?.first)
        assertEquals("m60", RefreshRateController.pickBestRateCandidate(modes, 60.0f)?.first)

        // Fallback to 24Hz when 23.976Hz is absent on panel
        val limitedModes = listOf("m60" to 60.0f, "m24" to 24.0f)
        val picked = RefreshRateController.pickBestRateCandidate(limitedModes, 23.976f)
        assertNotNull(picked)
        assertEquals("m24", picked!!.first)
    }

    @Test
    fun isoAndBdmvDiscSources_routeToMainFeatureDirectStreamOrTranscode() {
        val caps = DeviceCaps(
            videoCodecs = setOf("h264", "hevc"),
            audioCodecs = setOf("aac", "ac3", "dts"),
            passthroughAudioCodecs = emptySet(),
            maxBitrate = 80_000_000,
            supportsHdr10 = true,
            supportsHdr10Plus = false,
            supportsDolbyVision = false,
            supportsHlg = true
        )
        val isoSource = MediaSourceModel(
            id = "ms_iso",
            name = "Avatar.2009.Bluray.ISO",
            container = "iso",
            bitrate = 35_000_000,
            runtimeMs = 9_720_000L,
            supportsDirectPlay = true,
            supportsDirectStream = true,
            supportsTranscoding = true,
            directStreamUrl = "/Videos/1/stream.ts?MediaSourceId=ms_iso",
            videoStream = VideoStreamModel(0, "h264", 1920, 1080, 30_000_000, 23.976f, "SDR", "SDR", "High")
        )
        assertTrue(PlaybackDecisionEngine.isDiscSource(isoSource, "Iso"))
        val decision = PlaybackDecisionEngine.decide(caps, isoSource, UserSettings(), videoType = "Iso")
        assertEquals(PlayMethod.DIRECT_STREAM, decision.method)
        assertTrue(decision.isDiscMainFeature)
    }
}
