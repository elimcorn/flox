package com.flox.tv.core.player

import com.flox.tv.core.data.MediaSourceModel
import com.flox.tv.core.data.UserSettings
import com.flox.tv.core.data.VideoStreamModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V0512AuditFixTests {

    private val nonDvProjectorCaps = DeviceCaps(
        videoCodecs = setOf("h264", "hevc", "dvhe"),
        audioCodecs = setOf("aac", "ac3", "eac3"),
        passthroughAudioCodecs = emptySet(),
        supportsHdr10 = false,
        supportsHdr10Plus = false,
        supportsHlg = false,
        supportsDolbyVision = false,
        supportsDolbyVisionDualLayer = false,
        supportsDolbyVisionSingleLayer = false,
        maxBitrate = 52_000_000L,
        maxVideoWidth = 1920,
        maxVideoHeight = 1088,
        maxVideoFramerate = 60,
        maxHevcLevel = 153,
        supportsApi31HdrToneMap = false
    )

    @Test
    fun deviceProfileNeverAdvertisesDvheOnNonDvDeviceAndRequiresResolutionLimits() {
        val profile = PlaybackDecisionEngine.buildDeviceProfile(nonDvProjectorCaps, forTranscodeFallback = false)
        assertEquals(52_000_000L, profile.maxStreamingBitrate)
        val dpCodecs = profile.directPlayProfiles.first().videoCodec.split(",")
        assertFalse("dvhe must NOT be advertised on non-DV projector", dpCodecs.contains("dvhe"))
        val hevcProfile = profile.codecProfiles.first { it.codec == "hevc" }
        val widthCond = hevcProfile.conditions.first { it.property == "Width" }
        val heightCond = hevcProfile.conditions.first { it.property == "Height" }
        assertTrue("Width condition must be isRequired=true", widthCond.isRequired)
        assertTrue("Height condition must be isRequired=true", heightCond.isRequired)
    }

    @Test
    fun forceTranscodeProfileDisablesDirectPlayAndTargetsSdrH264() {
        val profile = PlaybackDecisionEngine.buildDeviceProfile(nonDvProjectorCaps, forTranscodeFallback = true)
        assertTrue("forTranscodeFallback must clear directPlayProfiles", profile.directPlayProfiles.isEmpty())
        assertEquals("h264", profile.transcodingProfiles.first().videoCodec)
        assertEquals(52_000_000L, profile.maxStreamingBitrate)
    }

    @Test
    fun dvProfile5WithoutTranscodingUrlUsesLocalGpuIpt() {
        val dvP5Source = MediaSourceModel(
            id = "ms-dv5",
            name = "新聊斋.DV.P5.mkv",
            container = "mkv",
            bitrate = 4_500_000,
            runtimeMs = 2_700_000L,
            supportsDirectPlay = true,
            supportsDirectStream = true,
            supportsTranscoding = true,
            directStreamUrl = "/Videos/1/stream.mkv",
            transcodingUrl = null,
            videoStream = VideoStreamModel(
                index = 0,
                codec = "hevc",
                width = 3840,
                height = 1920,
                bitrate = 4_500_000,
                fps = 25f,
                videoRange = "HDR",
                videoRangeType = "DOVI",
                profile = "Main 10 · dvhe.05.06"
            )
        )
        val decision = PlaybackDecisionEngine.decide(
            caps = nonDvProjectorCaps,
            source = dvP5Source,
            settings = UserSettings(),
            forcedMaxMethod = PlayMethod.DIRECT_PLAY
        )
        // v0.5.14+: server may not transcode at all; P5 plays direct with local GPU IPT.
        assertEquals(PlayMethod.DIRECT_PLAY, decision.method)
        assertFalse(decision.needsTranscodeReRequest)
        assertEquals(DvExecutionPath.LOCAL_GPU_IPT_P5, decision.hdrPlan?.executionPath)
    }
}
