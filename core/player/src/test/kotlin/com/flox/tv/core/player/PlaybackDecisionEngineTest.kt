package com.flox.tv.core.player

import com.flox.tv.core.data.AudioStreamModel
import com.flox.tv.core.data.DvProfile7Policy
import com.flox.tv.core.data.MediaSourceModel
import com.flox.tv.core.data.UserSettings
import com.flox.tv.core.data.VideoStreamModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDecisionEngineTest {

    private val modernTvCaps = DeviceCaps(
        videoCodecs = setOf("h264", "hevc", "av1", "vp9"),
        audioCodecs = setOf("aac", "mp3", "flac", "ac3", "eac3", "dts"),
        passthroughAudioCodecs = setOf("ac3", "eac3", "dts"),
        supportsHdr10 = true,
        supportsHdr10Plus = false,
        supportsHlg = true,
        supportsDolbyVision = true
    )

    private val legacyBoxCaps = DeviceCaps(
        videoCodecs = setOf("h264"),
        audioCodecs = setOf("aac", "mp3"),
        passthroughAudioCodecs = emptySet(),
        supportsHdr10 = false,
        supportsHdr10Plus = false,
        supportsHlg = false,
        supportsDolbyVision = false
    )

    private fun makeSource(
        container: String = "mkv",
        videoCodec: String = "hevc",
        audioCodec: String = "eac3",
        videoRange: String = "HDR10",
        supportsDirectPlay: Boolean = true,
        supportsDirectStream: Boolean = true
    ) = MediaSourceModel(
        id = "src1",
        name = "4K Remux",
        container = container,
        bitrate = 35_000_000,
        runtimeMs = 7_200_000,
        supportsDirectPlay = supportsDirectPlay,
        supportsDirectStream = supportsDirectStream,
        supportsTranscoding = true,
        directStreamUrl = "/Videos/1/stream.mkv",
        transcodingUrl = "/Videos/1/master.m3u8",
        videoStream = VideoStreamModel(0, videoCodec, 3840, 2160, 32_000_000, 23.976f, videoRange, videoRange, "Main 10"),
        audioStreams = listOf(AudioStreamModel(1, audioCodec, "chi", "中文 EAC3 5.1", 6, 48000, true)),
        subtitleStreams = emptyList()
    )

    @Test
    fun `modern tv direct plays 4k hevc eac3 mkv`() {
        val decision = PlaybackDecisionEngine.decide(modernTvCaps, makeSource(), UserSettings())
        assertEquals(PlayMethod.DIRECT_PLAY, decision.method)
        assertTrue(decision.hdrNote.contains("HDR10"))
    }

    @Test
    fun `legacy box falls back to transcode for hevc`() {
        val decision = PlaybackDecisionEngine.decide(legacyBoxCaps, makeSource(videoCodec = "hevc"), UserSettings())
        assertEquals(PlayMethod.TRANSCODE, decision.method)
    }

    @Test
    fun `unsupported container uses direct stream when video codec supported`() {
        val decision = PlaybackDecisionEngine.decide(
            modernTvCaps,
            makeSource(container = "avi", videoCodec = "h264", audioCodec = "aac"),
            UserSettings()
        )
        assertEquals(PlayMethod.DIRECT_STREAM, decision.method)
    }

    @Test
    fun `dolby vision policy reflected in hdr note`() {
        val settings = UserSettings(dvProfile7Policy = DvProfile7Policy.FALLBACK_HDR10)
        val decision = PlaybackDecisionEngine.decide(
            modernTvCaps,
            makeSource(videoRange = "DOVI Profile 7"),
            settings
        )
        assertEquals(PlayMethod.DIRECT_PLAY, decision.method)
        assertTrue(decision.hdrNote.contains("HDR10"))
    }

    @Test
    fun `fallback ladder degrades cleanly`() {
        assertEquals(PlayMethod.DIRECT_STREAM, PlaybackDecisionEngine.nextFallback(PlayMethod.DIRECT_PLAY))
        assertEquals(PlayMethod.TRANSCODE, PlaybackDecisionEngine.nextFallback(PlayMethod.DIRECT_STREAM))
        assertNull(PlaybackDecisionEngine.nextFallback(PlayMethod.TRANSCODE))
    }
}
