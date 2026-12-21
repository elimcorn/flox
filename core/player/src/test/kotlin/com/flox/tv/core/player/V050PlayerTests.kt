package com.flox.tv.core.player

import com.flox.tv.core.data.DvProfile7Policy
import com.flox.tv.core.data.HdrToSdrMode
import com.flox.tv.core.data.UserSettings
import com.flox.tv.core.data.VideoStreamModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Test

class V050PlayerTests {

    private fun video(rangeType: String, profile: String = "", codec: String = "hevc") = VideoStreamModel(
        index = 0,
        codec = codec,
        width = 3840,
        height = 2160,
        bitrate = 48_000_000,
        fps = 23.976f,
        videoRange = if (rangeType == "SDR") "SDR" else "HDR",
        videoRangeType = rangeType,
        profile = profile
    )

    private val dualLayerDvCaps = DeviceCaps(
        videoCodecs = setOf("h264", "hevc", "dvhe"),
        audioCodecs = setOf("aac", "ac3", "eac3"),
        passthroughAudioCodecs = setOf("ac3", "eac3"),
        supportsHdr10 = true,
        supportsHdr10Plus = true,
        supportsHlg = true,
        supportsDolbyVision = true,
        supportsDolbyVisionDualLayer = true,
        supportsDolbyVisionSingleLayer = true
    )

    private val singleLayerDvCaps = dualLayerDvCaps.copy(supportsDolbyVisionDualLayer = false)

    private val hdr10OnlyCaps = dualLayerDvCaps.copy(
        videoCodecs = setOf("h264", "hevc"),
        supportsDolbyVision = false,
        supportsDolbyVisionDualLayer = false,
        supportsDolbyVisionSingleLayer = false
    )

    private val sdrOnlyCaps = hdr10OnlyCaps.copy(
        supportsHdr10 = false,
        supportsHdr10Plus = false,
        supportsHlg = false
    )

    @Test
    fun `detects DV P7, P8, P5, HDR10, HLG, and SDR accurately`() {
        assertEquals(SourceHdrType.DV_P7, DolbyVisionTierPlanner.detectSourceHdr(video("DOVIWithEL")))
        assertEquals(SourceHdrType.DV_P8, DolbyVisionTierPlanner.detectSourceHdr(video("DOVIWithHDR10")))
        assertEquals(SourceHdrType.DV_P5, DolbyVisionTierPlanner.detectSourceHdr(video("DOVI", profile = "Profile 5")))
        assertEquals(SourceHdrType.HDR10, DolbyVisionTierPlanner.detectSourceHdr(video("HDR10")))
        assertEquals(SourceHdrType.HLG, DolbyVisionTierPlanner.detectSourceHdr(video("HLG")))
        assertEquals(SourceHdrType.SDR, DolbyVisionTierPlanner.detectSourceHdr(video("SDR")))
    }

    @Test
    fun `DV Profile 7 tiered routing across dual-layer, single-layer, HDR10-only, and SDR devices`() {
        val autoSettings = UserSettings(dvProfile7Policy = DvProfile7Policy.AUTO)

        // 1. Dual-layer DV device -> Passthrough
        val p1 = DolbyVisionTierPlanner.plan(SourceHdrType.DV_P7, dualLayerDvCaps, autoSettings)
        assertEquals(DvExecutionPath.DV_PASSTHROUGH, p1.executionPath)
        assertFalse(p1.stripEnhancementLayer)

        // 2. Single-layer DV device -> Real-time EL strip to P8.1
        val p2 = DolbyVisionTierPlanner.plan(SourceHdrType.DV_P7, singleLayerDvCaps, autoSettings)
        assertEquals(DvExecutionPath.DV_P7_TO_P81_EL_STRIP, p2.executionPath)
        assertTrue(p2.stripEnhancementLayer)

        // 3. HDR10-only device -> HDR10 base layer without server transcoding
        val p3 = DolbyVisionTierPlanner.plan(SourceHdrType.DV_P7, hdr10OnlyCaps, autoSettings)
        assertEquals(DvExecutionPath.HDR10_BASE_LAYER, p3.executionPath)
        assertFalse(p3.executionPath.requiresServerTranscode)

        // 4. SDR-only device -> Local SDR tone-mapping (or server transcode when selected)
        val p4 = DolbyVisionTierPlanner.plan(SourceHdrType.DV_P7, sdrOnlyCaps, autoSettings)
        assertEquals(DvExecutionPath.LOCAL_SDR_TONEMAP, p4.executionPath)

        val p4Server = DolbyVisionTierPlanner.plan(
            SourceHdrType.DV_P7,
            sdrOnlyCaps,
            autoSettings.copy(hdrToSdrMode = HdrToSdrMode.SERVER_TRANSCODE)
        )
        assertEquals(DvExecutionPath.SERVER_SDR_TRANSCODE, p4Server.executionPath)
        assertTrue(p4Server.executionPath.requiresServerTranscode)
    }

    @Test
    fun `DV P7 automatic step-down chain never leaves black screen`() {
        val settings = UserSettings(
            dvProfile7Policy = DvProfile7Policy.AUTO,
            allowServerTranscodeFallback = true
        )
        val start = DolbyVisionTierPlanner.plan(SourceHdrType.DV_P7, dualLayerDvCaps, settings)
        assertEquals(DvExecutionPath.DV_PASSTHROUGH, start.executionPath)

        val step1 = DolbyVisionTierPlanner.stepDown(start, dualLayerDvCaps, settings)
        assertNotNull(step1)
        assertEquals(DvExecutionPath.DV_P7_TO_P81_EL_STRIP, step1!!.executionPath)

        val step2 = DolbyVisionTierPlanner.stepDown(step1, dualLayerDvCaps, settings)
        assertNotNull(step2)
        assertEquals(DvExecutionPath.HDR10_BASE_LAYER, step2!!.executionPath)

        val step3 = DolbyVisionTierPlanner.stepDown(step2, dualLayerDvCaps, settings)
        assertNotNull(step3)
        assertEquals(DvExecutionPath.LOCAL_SDR_TONEMAP, step3!!.executionPath)

        val step4 = DolbyVisionTierPlanner.stepDown(step3, dualLayerDvCaps, settings)
        assertNotNull(step4)
        assertEquals(DvExecutionPath.SERVER_SDR_TRANSCODE, step4!!.executionPath)
    }

    @Test
    fun `HevcDolbyVisionNaluFilter strips NAL 63 EL while preserving HEVC base layer and NAL 62 RPU`() {
        // Construct Annex-B stream:
        // 1) Base IDR slice (NAL type 19 -> first header byte = 19 << 1 = 0x26)
        // 2) DV RPU (NAL type 62 -> first header byte = 62 << 1 = 0x7C)
        // 3) DV EL (NAL type 63 -> first header byte = 63 << 1 = 0x7E)
        val raw = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x26, 0x01, 0xAA.toByte(),
            0x00, 0x00, 0x00, 0x01, 0x7C, 0x01, 0xBB.toByte(),
            0x00, 0x00, 0x00, 0x01, 0x7E, 0x01, 0xCC.toByte()
        )
        // P7 -> P8.1: strip EL (63), keep IDR (19) and RPU (62)
        val p81 = HevcDolbyVisionNaluFilter.filterAnnexBAccessUnit(raw, stripEl = true, stripRpu = false)
        assertEquals(14, p81.size)
        assertEquals(0x26.toByte(), p81[4])
        assertEquals(0x7C.toByte(), p81[11])

        // HDR10 base layer: strip both EL (63) and RPU (62)
        val hdr10 = HevcDolbyVisionNaluFilter.filterAnnexBAccessUnit(raw, stripEl = true, stripRpu = true)
        assertEquals(7, hdr10.size)
        assertEquals(0x26.toByte(), hdr10[4])
    }

    @Test
    fun `DolbyVisionP7ToP8ExtractorsFactory rewrites dvhe 07 format to dvhe 08 06 or HDR10 HEVC`() {
        val srcFormat = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.07.06")
            .setWidth(3840)
            .setHeight(2160)
            .build()

        val p81Stats = DolbyVisionPipelineStats()
        val p81 = DolbyVisionP7ToP8ExtractorsFactory.rewriteVideoFormat(
            format = srcFormat,
            path = DvExecutionPath.DV_P7_TO_P81_EL_STRIP,
            stats = p81Stats
        )
        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, p81.sampleMimeType)
        assertEquals("dvhe.08.06", p81.codecs)
        assertTrue(p81Stats.formatRewrittenToP81.get())

        val hdrStats = DolbyVisionPipelineStats()
        val hdr10 = DolbyVisionP7ToP8ExtractorsFactory.rewriteVideoFormat(
            format = srcFormat,
            path = DvExecutionPath.HDR10_BASE_LAYER,
            stats = hdrStats
        )
        assertEquals(MimeTypes.VIDEO_H265, hdr10.sampleMimeType)
        assertEquals("hvc1.2.4.L153.B0", hdr10.codecs)
        assertTrue(hdrStats.formatRewrittenToHdr10.get())
    }

    @Test
    fun `DolbyVisionP7ToP8ExtractorsFactory strips HVCC length-prefixed NALU 63 EL while preserving NALU 62 RPU`() {
        // HVCC 4-byte big-endian length-prefixed access unit:
        // [len=3][IDR 0x26, 0x01, 0xAA] + [len=3][RPU 0x7C, 0x01, 0xBB] + [len=3][EL 0x7E, 0x01, 0xCC]
        val hvccAu = byteArrayOf(
            0x00, 0x00, 0x00, 0x03, 0x26, 0x01, 0xAA.toByte(),
            0x00, 0x00, 0x00, 0x03, 0x7C, 0x01, 0xBB.toByte(),
            0x00, 0x00, 0x00, 0x03, 0x7E, 0x01, 0xCC.toByte()
        )
        val (filtered, elStripped, rpuPreserved) = DolbyVisionP7ToP8ExtractorsFactory.filterVideoAccessUnit(
            data = hvccAu,
            stripEl = true,
            stripRpu = false
        )
        assertEquals(14, filtered.size)
        assertEquals(0x26.toByte(), filtered[4])
        assertEquals(0x7C.toByte(), filtered[11])
        assertEquals(1, elStripped)
        assertEquals(1, rpuPreserved)
    }

    @Test
    fun bareDoviDetectedAsProfile5AndUsesLocalGpuIptOnNonDvDevice() {
        assertEquals(SourceHdrType.DV_P5, DolbyVisionTierPlanner.detectSourceHdr(video("DOVI")))
        val plan = DolbyVisionTierPlanner.plan(
            sourceHdr = SourceHdrType.DV_P5,
            caps = hdr10OnlyCaps,
            settings = UserSettings(allowServerTranscodeFallback = false)
        )
        assertEquals(DvExecutionPath.LOCAL_GPU_IPT_P5, plan.executionPath)
    }
}
