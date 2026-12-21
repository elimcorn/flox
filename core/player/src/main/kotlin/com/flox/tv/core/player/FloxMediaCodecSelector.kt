package com.flox.tv.core.player

import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.flox.tv.core.data.DecodeMode

/**
 * Real MediaCodecSelector for Flox Android TV:
 * - Fixes "fake SW switch" where EXTENSION_RENDERER_MODE_PREFER alone still picked
 *   hardware OMX.hisi.video.decoder.hevc because jellyfin-ffmpeg only decodes audio.
 * - Strictly excludes previously failed video decoders (e.g. OMX.hisi.video.decoder.hevc).
 * - In [DecodeMode.FORCE_SW_FFMPEG], selects genuine software video decoders
 *   (c2.android.*, OMX.google.*, softwareOnly=true) instead of vendor HW decoders.
 */
@OptIn(UnstableApi::class)
class FloxMediaCodecSelector(
    private val decodeModeProvider: () -> DecodeMode,
    private val excludedVideoDecodersProvider: () -> Set<String>,
    private val delegate: MediaCodecSelector = MediaCodecSelector.DEFAULT
) : MediaCodecSelector {

    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean
    ): MutableList<MediaCodecInfo> {
        val all = delegate.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        if (!mimeType.startsWith("video/", ignoreCase = true) || all.isEmpty()) {
            return all.toMutableList()
        }

        val mode = decodeModeProvider()
        val excluded = excludedVideoDecodersProvider()
        val filtered = filterDecoderInfos(
            codecs = all,
            decodeMode = mode,
            excludedNames = excluded
        )
        return filtered.toMutableList()
    }

    companion object {
        fun isSoftwareDecoderName(name: String): Boolean {
            if (name.isBlank() || name == "-") return false
            val lower = name.lowercase()
            return lower.startsWith("omx.google.") ||
                lower.startsWith("c2.android.") ||
                lower.contains("ffmpeg") ||
                lower.contains(".sw.") ||
                lower.endsWith(".sw") ||
                lower.contains("software")
        }

        fun isSoftwareCodec(info: MediaCodecInfo): Boolean {
            return info.softwareOnly || isSoftwareDecoderName(info.name)
        }

        fun filterDecoderInfos(
            codecs: List<MediaCodecInfo>,
            decodeMode: DecodeMode,
            excludedNames: Set<String>
        ): List<MediaCodecInfo> {
            val excludedLower = excludedNames.map { it.lowercase() }.toSet()
            val pool = codecs.filter { it.name.lowercase() !in excludedLower }
            if (pool.isEmpty()) return emptyList()

            return when (decodeMode) {
                DecodeMode.FORCE_SW_FFMPEG -> {
                    // v0.5.12 H20: Never silently return HW decoders when SW was explicitly requested
                    pool.filter { isSoftwareCodec(it) }
                }
                DecodeMode.AUTO_HW_FIRST -> {
                    val hw = pool.filter { !isSoftwareCodec(it) }
                    val sw = pool.filter { isSoftwareCodec(it) }
                    hw + sw
                }
            }
        }

        /**
         * Pure string-based helper for unit testing decoder selection without Android MediaCodecInfo.
         */
        fun selectDecoderNames(
            availableNames: List<String>,
            decodeMode: DecodeMode,
            excludedNames: Set<String>
        ): List<String> {
            val excludedLower = excludedNames.map { it.lowercase() }.toSet()
            val nonExcluded = availableNames.filter { it.lowercase() !in excludedLower }
            // v0.5.15: match production filterDecoderInfos exactly — no fake fallback.
            val pool = nonExcluded
            return when (decodeMode) {
                DecodeMode.FORCE_SW_FFMPEG -> pool.filter { isSoftwareDecoderName(it) }
                DecodeMode.AUTO_HW_FIRST -> {
                    val hw = pool.filter { !isSoftwareDecoderName(it) }
                    val sw = pool.filter { isSoftwareDecoderName(it) }
                    hw + sw
                }
            }
        }
    }
}
