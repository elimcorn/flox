package com.flox.tv.core.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Live telemetry reported by [DolbyVisionP7ToP8ExtractorsFactory] into Player Diagnostics.
 */
class DolbyVisionPipelineStats {
    val framesProcessed = AtomicLong(0L)
    val elNalusStripped = AtomicLong(0L)
    val rpuNalusPreserved = AtomicLong(0L)
    val formatRewrittenToP81 = AtomicBoolean(false)
    val formatRewrittenToHdr10 = AtomicBoolean(false)
    val usedNativeSo = AtomicBoolean(NativeDoviBridge.isNativeLoaded)

    fun reset() {
        framesProcessed.set(0L)
        elNalusStripped.set(0L)
        rpuNalusPreserved.set(0L)
        formatRewrittenToP81.set(false)
        formatRewrittenToHdr10.set(false)
    }

    fun diagnosticSummary(): String {
        val frames = framesProcessed.get()
        val el = elNalusStripped.get()
        val rpu = rpuNalusPreserved.get()
        return when {
            formatRewrittenToP81.get() ->
                "${if (usedNativeSo.get()) "原生 libflox_dovi.so" else "JVM"} P7→P8.1（${frames}帧 · EL剥离=${el} · RPU保留=${rpu}）"
            formatRewrittenToHdr10.get() ->
                "${if (usedNativeSo.get()) "原生 libflox_dovi.so" else "JVM"} HDR10基础层（${frames}帧 · 已剥离DV扩展）"
            else -> ""
        }
    }
}

/**
 * Real-time in-pipeline Media3 [ExtractorsFactory] wrapper for Dolby Vision Profile 7 -> Profile 8.1
 * conversion and HDR10 base-layer stripping.
 *
 * Wired directly into [androidx.media3.exoplayer.source.DefaultMediaSourceFactory] in [PlaybackSessionManager]:
 * - Intercepts video [TrackOutput.format]:
 *   - For [DvExecutionPath.DV_P7_TO_P81_EL_STRIP]: rewrites `dvhe.07.*` / `dvh1.07.*` to `dvhe.08.06`
 *     (`video/dolby-vision`) so single-layer Android TV DV decoders light up the TV's Dolby Vision badge.
 *   - For [DvExecutionPath.HDR10_BASE_LAYER]: rewrites `video/dolby-vision` to `video/hevc` (`hvc1.2.4.L153.B0`).
 * - Intercepts video [TrackOutput.sampleData] + [TrackOutput.sampleMetadata]:
 *   - Handles BOTH HVCC length-prefixed (MKV/MP4) and Annex-B start-code HEVC access units.
 *   - Strips HEVC NALU Type 63 (UNSPEC63 = Dolby Vision Enhancement Layer EL) while preserving
 *     HEVC NALU Type 62 (UNSPEC62 = Dolby Vision RPU) for P8.1, or strips both for HDR10 base layer.
 */
@OptIn(UnstableApi::class)
class DolbyVisionP7ToP8ExtractorsFactory(
    private val delegate: ExtractorsFactory,
    private val executionPathProvider: () -> DvExecutionPath,
    val stats: DolbyVisionPipelineStats = DolbyVisionPipelineStats(),
    private val onRuntimeDvProfile5Detected: (() -> Unit)? = null
) : ExtractorsFactory {

    override fun createExtractors(): Array<Extractor> {
        return delegate.createExtractors().map { wrapExtractor(it) }.toTypedArray()
    }

    override fun createExtractors(uri: Uri, responseHeaders: MutableMap<String, MutableList<String>>): Array<Extractor> {
        return delegate.createExtractors(uri, responseHeaders).map { wrapExtractor(it) }.toTypedArray()
    }

    private fun wrapExtractor(extractor: Extractor): Extractor {
        return DolbyVisionConvertingExtractor(extractor, executionPathProvider, stats, onRuntimeDvProfile5Detected)
    }

    companion object {
        /**
         * Rewrites a Media3 [Format] for Profile 7 -> 8.1 or HDR10 base-layer decoding.
         */
        /**
         * Rewrites a 24-byte Dolby Vision configuration record (`dvcC`/`dvvC`) from Profile 7 (dual-layer)
         * to Profile 8.1 (single-layer, HDR10 base layer compatible: dv_profile=8, el_present_flag=0, bl_compat=1).
         */
        internal fun rewriteDvcCRecordToP81(record: ByteArray): ByteArray {
            if (record.size != 24) return record
            val copy = record.copyOf()
            // Byte 2: [dv_profile (7 bits) | dv_level_high (1 bit)]
            // Byte 3: [dv_level_low (5 bits) | rpu_present (1) | el_present (1) | bl_present (1)]
            // Byte 4: [dv_bl_signal_compatibility_id (4 bits) | reserved (4 bits)]
            val profile = (copy[2].toInt() and 0xFE) ushr 1
            if (profile == 7) {
                copy[2] = ((8 shl 1) or (copy[2].toInt() and 0x01)).toByte()
                // rpu_present=1 (0x04), el_present=0 (~0x02), bl_present=1 (0x01)
                copy[3] = (((copy[3].toInt() and 0xF8) or 0x05) and 0xFD).toByte()
                // bl_signal_compatibility_id = 1 (HDR10) in top 4 bits
                copy[4] = ((1 shl 4) or (copy[4].toInt() and 0x0F)).toByte()
            }
            return copy
        }

        private fun isDvcCBox(buf: ByteArray): Boolean {
            // Standalone 24-byte DOVIDecoderConfigurationRecord: major=1, minor=0, profile in 4..10
            if (buf.size == 24 && buf[0] == 1.toByte() && buf[1] == 0.toByte()) {
                val profile = (buf[2].toInt() and 0xFE) ushr 1
                return profile in 4..10
            }
            return false
        }

        fun rewriteVideoFormat(
            format: Format,
            path: DvExecutionPath,
            stats: DolbyVisionPipelineStats? = null
        ): Format {
            val isDvMime = format.sampleMimeType.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true)
            val isHevcMime = format.sampleMimeType.equals(MimeTypes.VIDEO_H265, ignoreCase = true)
            val codecs = format.codecs.orEmpty()
            val isDvP7Codec = codecs.startsWith("dvhe.07", ignoreCase = true) ||
                codecs.startsWith("dvh1.07", ignoreCase = true)
            val hasDvcC = format.initializationData.any { isDvcCBox(it) }
            if (!isDvMime && !isDvP7Codec && !(isHevcMime && hasDvcC)) return format

            return when (path) {
                DvExecutionPath.DV_P7_TO_P81_EL_STRIP -> {
                    val rewrittenCodecs = NativeDoviBridge.rewriteCodecString(
                        codecs = codecs,
                        mode = NativeDoviBridge.MODE_P7_TO_P81
                    ).ifBlank { "dvhe.08.06" }
                    val updatedInitData = format.initializationData.map { buf ->
                        if (isDvcCBox(buf)) rewriteDvcCRecordToP81(buf) else buf
                    }
                    stats?.formatRewrittenToP81?.set(true)
                    format.buildUpon()
                        .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
                        .setCodecs(rewrittenCodecs)
                        .setInitializationData(updatedInitData)
                        .build()
                }
                DvExecutionPath.HDR10_BASE_LAYER, DvExecutionPath.LOCAL_SDR_TONEMAP, DvExecutionPath.LOCAL_GPU_IPT_P5 -> {
                    val strippedInitData = format.initializationData.filterNot { isDvcCBox(it) }
                    val hdrColorInfo = format.colorInfo?.takeIf {
                        it.colorTransfer == C.COLOR_TRANSFER_ST2084 || it.colorTransfer == C.COLOR_TRANSFER_HLG
                    } ?: ColorInfo.Builder()
                        .setColorSpace(C.COLOR_SPACE_BT2020)
                        .setColorRange(C.COLOR_RANGE_LIMITED)
                        .setColorTransfer(C.COLOR_TRANSFER_ST2084)
                        .build()
                    stats?.formatRewrittenToHdr10?.set(true)
                    format.buildUpon()
                        .setSampleMimeType(MimeTypes.VIDEO_H265)
                        .setCodecs("hvc1.2.4.L153.B0")
                        .setInitializationData(strippedInitData)
                        .setColorInfo(hdrColorInfo)
                        .build()
                }
                else -> format
            }
        }

        /**
         * Filters an HVCC/MP4/MKV 4-byte length-prefixed HEVC access unit (or falls back to Annex-B).
         * Returns Pair(filteredBytes, Pair(elStrippedCount, rpuPreservedCount)).
         */
        fun filterVideoAccessUnit(
            data: ByteArray,
            stripEl: Boolean,
            stripRpu: Boolean
        ): Triple<ByteArray, Int, Int> {
            val res = NativeDoviBridge.processSample(data, stripEl, stripRpu)
            return Triple(res.bytes, res.elStripped, res.rpuPreserved)
        }

        internal fun filterVideoAccessUnitJvmFallback(
            data: ByteArray,
            stripEl: Boolean,
            stripRpu: Boolean
        ): Triple<ByteArray, Int, Int> {
            if ((!stripEl && !stripRpu) || data.size < 6) {
                return Triple(data, 0, 0)
            }
            // Check Annex-B start code first (00 00 01 or 00 00 00 01)
            val isAnnexB = data[0] == 0.toByte() && data[1] == 0.toByte() &&
                (data[2] == 1.toByte() || (data[2] == 0.toByte() && data[3] == 1.toByte()))
            if (isAnnexB) {
                var elCount = 0
                var rpuCount = 0
                val filtered = filterAnnexBWithStats(data, stripEl, stripRpu) { el, rpu ->
                    elCount = el
                    rpuCount = rpu
                }
                return Triple(filtered, elCount, rpuCount)
            }

            // Otherwise parse 4-byte big-endian HVCC length-prefixed NALUs (standard in MKV/MP4 Media3)
            var pos = 0
            var validHvcc = true
            var naluCount = 0
            while (pos + 4 <= data.size) {
                val len = ((data[pos].toInt() and 0xFF) shl 24) or
                    ((data[pos + 1].toInt() and 0xFF) shl 16) or
                    ((data[pos + 2].toInt() and 0xFF) shl 8) or
                    (data[pos + 3].toInt() and 0xFF)
                if (len <= 0 || pos + 4 + len > data.size) {
                    validHvcc = false
                    break
                }
                pos += 4 + len
                naluCount++
            }
            if (!validHvcc || pos != data.size || naluCount == 0) {
                return Triple(data, 0, 0)
            }

            val out = ByteArrayOutputStream(data.size)
            pos = 0
            var elStripped = 0
            var rpuPreserved = 0
            while (pos + 4 <= data.size) {
                val len = ((data[pos].toInt() and 0xFF) shl 24) or
                    ((data[pos + 1].toInt() and 0xFF) shl 16) or
                    ((data[pos + 2].toInt() and 0xFF) shl 8) or
                    (data[pos + 3].toInt() and 0xFF)
                val nalType = HevcDolbyVisionNaluFilter.extractHevcNalUnitType(data[pos + 4])
                val drop = (stripEl && nalType == HevcDolbyVisionNaluFilter.NAL_UNIT_DV_EL) ||
                    (stripRpu && nalType == HevcDolbyVisionNaluFilter.NAL_UNIT_DV_RPU)
                if (drop) {
                    if (nalType == HevcDolbyVisionNaluFilter.NAL_UNIT_DV_EL) elStripped++
                } else {
                    if (nalType == HevcDolbyVisionNaluFilter.NAL_UNIT_DV_RPU) rpuPreserved++
                    out.write(data, pos, 4 + len)
                }
                pos += 4 + len
            }
            val result = if (elStripped == 0 && !stripRpu) data else out.toByteArray()
            return Triple(result, elStripped, rpuPreserved)
        }

        private fun filterAnnexBWithStats(
            data: ByteArray,
            stripEl: Boolean,
            stripRpu: Boolean,
            onStats: (Int, Int) -> Unit
        ): ByteArray {
            val startIndices = mutableListOf<Pair<Int, Int>>()
            var i = 0
            while (i < data.size - 3) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                    if (data[i + 2] == 1.toByte()) {
                        startIndices.add(i to (i + 3))
                        i += 3
                        continue
                    } else if (i + 3 < data.size && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte()) {
                        startIndices.add(i to (i + 4))
                        i += 4
                        continue
                    }
                }
                i++
            }
            if (startIndices.isEmpty()) {
                onStats(0, 0)
                return data
            }
            val out = ByteArrayOutputStream(data.size)
            var elStripped = 0
            var rpuPreserved = 0
            for (idx in startIndices.indices) {
                val (scStart, payloadStart) = startIndices[idx]
                val end = if (idx + 1 < startIndices.size) startIndices[idx + 1].first else data.size
                if (payloadStart >= end) continue
                val nalType = HevcDolbyVisionNaluFilter.extractHevcNalUnitType(data[payloadStart])
                val drop = (stripEl && nalType == HevcDolbyVisionNaluFilter.NAL_UNIT_DV_EL) ||
                    (stripRpu && nalType == HevcDolbyVisionNaluFilter.NAL_UNIT_DV_RPU)
                if (drop) {
                    if (nalType == HevcDolbyVisionNaluFilter.NAL_UNIT_DV_EL) elStripped++
                } else {
                    if (nalType == HevcDolbyVisionNaluFilter.NAL_UNIT_DV_RPU) rpuPreserved++
                    out.write(data, scStart, end - scStart)
                }
            }
            onStats(elStripped, rpuPreserved)
            return out.toByteArray()
        }
    }
}

@OptIn(UnstableApi::class)
private class DolbyVisionConvertingExtractor(
    private val delegate: Extractor,
    private val executionPathProvider: () -> DvExecutionPath,
    private val stats: DolbyVisionPipelineStats,
    private val onRuntimeDvProfile5Detected: (() -> Unit)? = null
) : Extractor {
    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    private var wrappedOutput: DolbyVisionExtractorOutput? = null

    override fun init(output: ExtractorOutput) {
        val wrapped = DolbyVisionExtractorOutput(output, executionPathProvider, stats, onRuntimeDvProfile5Detected)
        wrappedOutput = wrapped
        delegate.init(wrapped)
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int =
        delegate.read(input, seekPosition)

    override fun seek(position: Long, timeUs: Long) {
        wrappedOutput?.resetBuffersOnSeek()
        delegate.seek(position, timeUs)
    }

    override fun release() = delegate.release()
}

@OptIn(UnstableApi::class)
private class DolbyVisionExtractorOutput(
    private val delegate: ExtractorOutput,
    private val executionPathProvider: () -> DvExecutionPath,
    private val stats: DolbyVisionPipelineStats,
    private val onRuntimeDvProfile5Detected: (() -> Unit)? = null
) : ExtractorOutput {
    private val videoTracks = mutableListOf<DolbyVisionVideoTrackOutput>()

    fun resetBuffersOnSeek() {
        videoTracks.forEach { it.resetBuffer() }
    }

    override fun track(id: Int, type: Int): TrackOutput {
        val raw = delegate.track(id, type)
        return if (type == C.TRACK_TYPE_VIDEO) {
            DolbyVisionVideoTrackOutput(raw, executionPathProvider, stats, onRuntimeDvProfile5Detected).also {
                videoTracks.add(it)
            }
        } else {
            raw
        }
    }

    override fun endTracks() = delegate.endTracks()

    override fun seekMap(seekMap: SeekMap) = delegate.seekMap(seekMap)
}

@OptIn(UnstableApi::class)
private class DolbyVisionVideoTrackOutput(
    private val delegate: TrackOutput,
    private val executionPathProvider: () -> DvExecutionPath,
    private val stats: DolbyVisionPipelineStats,
    private val onRuntimeDvProfile5Detected: (() -> Unit)? = null
) : TrackOutput {
    private var shouldFilterSamples = false
    private var stripEl = false
    private var stripRpu = false
    private val sampleBuffer = ByteArrayOutputStream(64 * 1024)
    private val scratch = ByteArray(16 * 1024)

    fun resetBuffer() {
        sampleBuffer.reset()
    }

    override fun format(format: Format) {
        val codecs = format.codecs.orEmpty()
        if (codecs.startsWith("dvhe.05", ignoreCase = true) || codecs.startsWith("dvh1.05", ignoreCase = true)) {
            onRuntimeDvProfile5Detected?.invoke()
        }
        val path = executionPathProvider()
        val rewritten = DolbyVisionP7ToP8ExtractorsFactory.rewriteVideoFormat(format, path, stats)
        // H18: MKV containers often label DV tracks as video/hevc (hvc1) while carrying inline NAL 62/63
        val isDvOrHevcTrack = format.sampleMimeType.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true) ||
            format.sampleMimeType.equals(MimeTypes.VIDEO_H265, ignoreCase = true) ||
            codecs.startsWith("dvhe.", ignoreCase = true) ||
            codecs.startsWith("dvh1.", ignoreCase = true)
        val stripPathActive = path == DvExecutionPath.DV_P7_TO_P81_EL_STRIP ||
            path == DvExecutionPath.HDR10_BASE_LAYER ||
            path == DvExecutionPath.LOCAL_SDR_TONEMAP ||
            path == DvExecutionPath.LOCAL_GPU_IPT_P5
        shouldFilterSamples = isDvOrHevcTrack && stripPathActive
        stripEl = shouldFilterSamples
        stripRpu = isDvOrHevcTrack && (path == DvExecutionPath.HDR10_BASE_LAYER || path == DvExecutionPath.LOCAL_SDR_TONEMAP || path == DvExecutionPath.LOCAL_GPU_IPT_P5)
        delegate.format(rewritten)
    }

    override fun sampleData(
        input: DataReader,
        length: Int,
        allowEndOfInput: Boolean,
        sampleDataPart: Int
    ): Int {
        if (!shouldFilterSamples) {
            return delegate.sampleData(input, length, allowEndOfInput, sampleDataPart)
        }
        val toRead = length.coerceAtMost(scratch.size)
        val read = input.read(scratch, 0, toRead)
        if (read == C.RESULT_END_OF_INPUT) {
            if (allowEndOfInput) return C.RESULT_END_OF_INPUT
            throw java.io.EOFException()
        }
        if (read > 0) {
            sampleBuffer.write(scratch, 0, read)
        }
        return read
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        if (!shouldFilterSamples) {
            delegate.sampleData(data, length, sampleDataPart)
            return
        }
        if (length > 0) {
            val bytes = ByteArray(length)
            data.readBytes(bytes, 0, length)
            sampleBuffer.write(bytes, 0, length)
        }
    }

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?
    ) {
        if (!shouldFilterSamples) {
            delegate.sampleMetadata(timeUs, flags, size, offset, cryptoData)
            return
        }
        val raw = sampleBuffer.toByteArray()
        sampleBuffer.reset()
        if (raw.isEmpty()) {
            delegate.sampleMetadata(timeUs, flags, 0, 0, cryptoData)
            return
        }
        // M62: Never mutate encrypted sample buffers without recalculating subsample offsets
        if (cryptoData != null) {
            delegate.sampleData(ParsableByteArray(raw), raw.size)
            delegate.sampleMetadata(timeUs, flags, raw.size, 0, cryptoData)
            return
        }
        val (cleaned, elStripped, rpuPreserved) = DolbyVisionP7ToP8ExtractorsFactory.filterVideoAccessUnit(
            data = raw,
            stripEl = stripEl,
            stripRpu = stripRpu
        )
        stats.framesProcessed.incrementAndGet()
        if (elStripped > 0) stats.elNalusStripped.addAndGet(elStripped.toLong())
        if (rpuPreserved > 0) stats.rpuNalusPreserved.addAndGet(rpuPreserved.toLong())
        delegate.sampleData(ParsableByteArray(cleaned), cleaned.size)
        delegate.sampleMetadata(timeUs, flags, cleaned.size, 0, cryptoData)
    }
}
