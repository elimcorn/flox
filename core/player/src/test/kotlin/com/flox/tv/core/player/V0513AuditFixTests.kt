package com.flox.tv.core.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import com.flox.tv.core.data.VideoStreamModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V0513AuditFixTests {

    @Test
    fun h16_rewriteDvcCToP81_updatesProfileElPresentAndBlCompat() {
        val dvcC = ByteArray(24)
        dvcC[0] = 1 // dv_version_major
        dvcC[1] = 0 // dv_version_minor
        dvcC[2] = (7 shl 1).toByte() // profile = 7
        dvcC[3] = 0x07 // rpu=1, el=1, bl=1
        dvcC[4] = 0x00 // bl_compat = 0

        val rewritten = DolbyVisionP7ToP8ExtractorsFactory.rewriteDvcCRecordToP81(dvcC)
        val profile = (rewritten[2].toInt() and 0xFE) ushr 1
        val elPresent = (rewritten[3].toInt() and 0x02) != 0
        val rpuPresent = (rewritten[3].toInt() and 0x04) != 0
        val blCompat = (rewritten[4].toInt() and 0xF0) ushr 4

        assertEquals(8, profile)
        assertEquals(false, elPresent)
        assertEquals(true, rpuPresent)
        assertEquals(1, blCompat)
    }

    @Test
    fun h16_hdr10BaseLayerRewrite_stripsDvcCAndSetsHdr10ColorInfo() {
        val dvcC = ByteArray(24).apply {
            this[0] = 1
            this[1] = 0
            this[2] = (7 shl 1).toByte()
            this[3] = 0x07
        }
        val hvcC = byteArrayOf(1, 2, 3, 4, 5)
        val input = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.07.06")
            .setInitializationData(listOf(hvcC, dvcC))
            .build()

        val out = DolbyVisionP7ToP8ExtractorsFactory.rewriteVideoFormat(input, DvExecutionPath.HDR10_BASE_LAYER)
        assertEquals(MimeTypes.VIDEO_H265, out.sampleMimeType)
        assertEquals(1, out.initializationData.size)
        assertNotNull(out.colorInfo)
        assertEquals(C.COLOR_SPACE_BT2020, out.colorInfo!!.colorSpace)
        assertEquals(C.COLOR_TRANSFER_ST2084, out.colorInfo!!.colorTransfer)
    }

    @Test
    fun m51_detectSourceHdr_doesNotMisclassifyElSubstringAsProfile7() {
        val p8Stream = VideoStreamModel(
            index = 0,
            codec = "dvhe.08.06",
            profile = "Main 10 Level 5.1",
            videoRange = "DOVI",
            videoRangeType = "DOVIWithHDR10",
            width = 3840,
            height = 2160,
            bitrate = 20_000_000,
            fps = 23.976f
        )
        assertEquals(SourceHdrType.DV_P8, DolbyVisionTierPlanner.detectSourceHdr(p8Stream))
        assertTrue(DolbyVisionTierPlanner.detectSourceHdr(
            p8Stream.copy(codec = "dvhe.07.06", videoRangeType = "DOVIWithEL")
        ) == SourceHdrType.DV_P7)
    }
}
