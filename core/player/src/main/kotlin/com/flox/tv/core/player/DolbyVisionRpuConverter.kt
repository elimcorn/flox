package com.flox.tv.core.player

import com.flox.tv.core.data.DvProfile7Policy
import com.flox.tv.core.data.HdrToSdrMode
import com.flox.tv.core.data.UserSettings
import com.flox.tv.core.data.VideoStreamModel

enum class SourceHdrType(val shortBadge: String, val displayLabel: String) {
    DV_P7("杜比 P7", "Dolby Vision Profile 7 (双层 MEL/FEL)"),
    DV_P8("杜比 P8", "Dolby Vision Profile 8 (单层 HDR10 兼容)"),
    DV_P5("杜比 P5", "Dolby Vision Profile 5 (无 HDR10 基础层)"),
    HDR10_PLUS("HDR10+", "HDR10+ 动态元数据"),
    HDR10("HDR10", "HDR10 (PQ / BT.2020)"),
    HLG("HLG", "HLG (Hybrid Log-Gamma)"),
    SDR("SDR", "SDR (BT.709)")
}

enum class DvExecutionPath(val displayLabel: String, val requiresServerTranscode: Boolean = false) {
    DV_PASSTHROUGH("杜比视界硬件直通"),
    DV_P7_TO_P81_EL_STRIP("P7 剥离 EL → Profile 8.1 兼容模式"),
    HDR10_BASE_LAYER("HDR10 基础层直出（不转码）"),
    HDR10_PASSTHROUGH("HDR10 / HLG 硬件直出"),
    LOCAL_SDR_TONEMAP("本地色调映射 → SDR"),
    LOCAL_GPU_IPT_P5("杜比 P5 本地 GPU IPT 转换 → SDR（近似，无 RPU reshape）"),
    SERVER_SDR_TRANSCODE("服务端转码映射 → SDR", requiresServerTranscode = true),
    SDR_DIRECT("SDR 直出")
}

data class HdrPlan(
    val sourceHdr: SourceHdrType,
    val executionPath: DvExecutionPath,
    val stripEnhancementLayer: Boolean,
    val forceHevcBaseLayerMime: Boolean,
    val reason: String
) {
    val diagnosticsSummary: String
        get() = "片源 ${sourceHdr.shortBadge} → ${executionPath.displayLabel}"
}

/**
 * Tiered Dolby Vision Profile 7 / Profile 8 / Profile 5 / HDR10 / SDR playback planner
 * and HEVC NAL unit EL-strip filter.
 *
 * Design reference:
 * - Jellyfin Android TV (GPLv2, design reference only) Media3 Dolby Vision Profile 7 -> 8.1
 *   and HDR10 base-layer fallback pipeline.
 * - HEVC NAL unit type 63 (UNSPEC63 / Dolby Vision Enhancement Layer) stripping while preserving
 *   base-layer HEVC frames + NAL unit type 62 (UNSPEC62 / Dolby Vision RPU).
 */
object DolbyVisionTierPlanner {

    fun detectSourceHdr(video: VideoStreamModel?): SourceHdrType {
        if (video == null) return SourceHdrType.SDR
        val vrt = video.videoRangeType.lowercase()
        val vr = video.videoRange.lowercase()
        val prof = video.profile.lowercase()
        val codec = video.codec.lowercase()

        val isDv = vrt.contains("dovi") || vrt.contains("dolby") ||
            vr.contains("dovi") || vr.contains("dolby") ||
            codec.startsWith("dvhe") || codec.startsWith("dvh1") ||
            prof.contains("dolby") || prof.contains("dvhe")

        if (isDv) {
            // Exact dvhe.0x / dvh1.0x codec & profile parsing first (avoids false-positive substring matches like "el")
            val isExplicitP7 = prof.contains("dvhe.07") || prof.contains("dvh1.07") ||
                codec.startsWith("dvhe.07") || codec.startsWith("dvh1.07") ||
                prof.contains("profile 7") || vr.contains("profile 7") || vrt.contains("doviwithel") ||
                vrt.contains("doviwithhdr10plus") || vrt.contains("profile7") || vrt.contains("p7")
            val isExplicitP8 = prof.contains("dvhe.08") || prof.contains("dvh1.08") ||
                codec.startsWith("dvhe.08") || codec.startsWith("dvh1.08") ||
                prof.contains("profile 8") || vr.contains("profile 8") || vrt.contains("doviwithhdr10") ||
                vrt.contains("doviwithhlg") || vrt.contains("doviwithsdr") || vrt.contains("profile8") || vrt.contains("p8")
            val isExplicitP5 = prof.contains("dvhe.05") || prof.contains("dvh1.05") ||
                codec.startsWith("dvhe.05") || codec.startsWith("dvh1.05") ||
                prof.contains("profile 5") || vr.contains("profile 5") || vrt.contains("profile5") || vrt.contains("p5")
            return when {
                isExplicitP7 -> SourceHdrType.DV_P7
                isExplicitP8 -> SourceHdrType.DV_P8
                isExplicitP5 -> SourceHdrType.DV_P5
                // Generic "DOVI" without explicit HDR10/HLG/SDR compatibility tag: treat conservatively as P5
                // so non-DV displays don't decode IPTPQc2 directly into purple/green output.
                else -> SourceHdrType.DV_P5
            }
        }

        return when {
            vrt.contains("hdr10plus") || vrt.contains("hdr10+") -> SourceHdrType.HDR10_PLUS
            vrt.contains("hlg") || vr.contains("hlg") -> SourceHdrType.HLG
            vrt.contains("hdr") || vr.contains("hdr") -> SourceHdrType.HDR10
            else -> SourceHdrType.SDR
        }
    }

    fun plan(
        sourceHdr: SourceHdrType,
        caps: DeviceCaps,
        settings: UserSettings
    ): HdrPlan {
        // MITNC-1.0 v0.5.16: Flow 四档杜比/HDR 优先序
        when (settings.hdrPreference) {
            "SDR" -> if (sourceHdr != SourceHdrType.SDR) {
                return planSdrTonemap(sourceHdr, caps, settings, "按优先序设置：SDR 优先，本地色调映射输出")
            }
            "HDR10_BASE" -> if (sourceHdr == SourceHdrType.DV_P7 || sourceHdr == SourceHdrType.DV_P8) {
                return HdrPlan(
                    sourceHdr = sourceHdr,
                    executionPath = DvExecutionPath.HDR10_BASE_LAYER,
                    stripEnhancementLayer = sourceHdr == SourceHdrType.DV_P7,
                    forceHevcBaseLayerMime = true,
                    reason = "按优先序设置：HDR10 基础层直出"
                )
            }
            "HDR" -> if (sourceHdr == SourceHdrType.DV_P7 || sourceHdr == SourceHdrType.DV_P8) {
                return HdrPlan(
                    sourceHdr = sourceHdr,
                    executionPath = DvExecutionPath.HDR10_BASE_LAYER,
                    stripEnhancementLayer = sourceHdr == SourceHdrType.DV_P7,
                    forceHevcBaseLayerMime = true,
                    reason = "按优先序设置：HDR 优先，取 HDR10 基础层"
                )
            }
            else -> Unit // DOLBY_VISION 优先：走下方完整规划
        }
        return when (sourceHdr) {
        SourceHdrType.SDR -> HdrPlan(
            sourceHdr = sourceHdr,
            executionPath = DvExecutionPath.SDR_DIRECT,
            stripEnhancementLayer = false,
            forceHevcBaseLayerMime = false,
            reason = "SDR 片源直接硬件解码输出"
        )

        SourceHdrType.DV_P8 -> when {
            settings.hdrToSdrMode == HdrToSdrMode.SERVER_TRANSCODE ||
                settings.hdrToSdrMode == HdrToSdrMode.LOCAL_TONEMAP ->
                planSdrTonemap(sourceHdr, caps, settings, "按设置对 DV P8 启用 SDR 色调映射")
            caps.supportsDolbyVision -> HdrPlan(
                sourceHdr = sourceHdr,
                executionPath = DvExecutionPath.DV_PASSTHROUGH,
                stripEnhancementLayer = false,
                forceHevcBaseLayerMime = false,
                reason = "设备支持杜比视界，Profile 8 单层直通输出"
            )
            caps.supportsHdr10 || settings.hdrToSdrMode == HdrToSdrMode.OFF -> HdrPlan(
                sourceHdr = sourceHdr,
                executionPath = DvExecutionPath.HDR10_BASE_LAYER,
                stripEnhancementLayer = false,
                forceHevcBaseLayerMime = true,
                reason = "跳过 DV 元数据直出 HDR10 基础层（无服务端转码）"
            )
            else -> planSdrTonemap(sourceHdr, caps, settings, "SDR 设备自动色调映射播放 DV P8")
        }

        SourceHdrType.DV_P5 -> when {
            settings.hdrToSdrMode == HdrToSdrMode.SERVER_TRANSCODE ->
                planSdrTonemap(sourceHdr, caps, settings, "按设置对 DV P5 强制服务端转码映射")
            caps.supportsDolbyVision -> HdrPlan(
                sourceHdr = sourceHdr,
                executionPath = DvExecutionPath.DV_PASSTHROUGH,
                stripEnhancementLayer = false,
                forceHevcBaseLayerMime = false,
                reason = "设备支持杜比视界，Profile 5 直通输出"
            )
            else -> planSdrTonemap(sourceHdr, caps, settings, "DV P5 无 HDR10 基础层，非 DV 设备走色调映射/转码兜底")
        }

        SourceHdrType.DV_P7 -> planProfile7(caps, settings)

        SourceHdrType.HDR10_PLUS, SourceHdrType.HDR10, SourceHdrType.HLG -> {
            if (settings.hdrToSdrMode == HdrToSdrMode.LOCAL_TONEMAP ||
                settings.hdrToSdrMode == HdrToSdrMode.SERVER_TRANSCODE
            ) {
                planSdrTonemap(sourceHdr, caps, settings, "按设置对 ${sourceHdr.shortBadge} 强制启用 SDR 色调映射")
            } else {
                val supported = when (sourceHdr) {
                    SourceHdrType.HDR10_PLUS -> caps.supportsHdr10Plus || caps.supportsHdr10
                    SourceHdrType.HDR10 -> caps.supportsHdr10
                    SourceHdrType.HLG -> caps.supportsHlg || caps.supportsHdr10
                    else -> false
                }
                if (supported) {
                    HdrPlan(
                        sourceHdr = sourceHdr,
                        executionPath = DvExecutionPath.HDR10_PASSTHROUGH,
                        stripEnhancementLayer = false,
                        forceHevcBaseLayerMime = false,
                        reason = "设备支持 ${sourceHdr.shortBadge} 硬件输出"
                    )
                } else {
                    planSdrTonemap(sourceHdr, caps, settings, "SDR 设备对 ${sourceHdr.shortBadge} 启用色调映射")
                }
            }
        }
    }
    }

    private fun planProfile7(caps: DeviceCaps, settings: UserSettings): HdrPlan {
        // Respect explicit user override first
        if (settings.dvProfile7Policy == DvProfile7Policy.FALLBACK_HDR10) {
            return if (caps.supportsHdr10) {
                HdrPlan(
                    sourceHdr = SourceHdrType.DV_P7,
                    executionPath = DvExecutionPath.HDR10_BASE_LAYER,
                    stripEnhancementLayer = true,
                    forceHevcBaseLayerMime = true,
                    reason = "按设置强制降级为 HDR10 基础层播放（无转码）"
                )
            } else {
                planSdrTonemap(SourceHdrType.DV_P7, caps, settings, "按设置降级且为 SDR 设备，走色调映射")
            }
        }

        if (caps.supportsDolbyVision) {
            val forceConvert = settings.dvProfile7Policy == DvProfile7Policy.CONVERT_PROFILE_8_1
            val preferPassthrough = !forceConvert && (
                settings.dvProfile7Policy == DvProfile7Policy.PASSTHROUGH ||
                    (settings.dvProfile7Policy == DvProfile7Policy.AUTO && caps.supportsDolbyVisionDualLayer)
                )

            return if (preferPassthrough && caps.supportsDolbyVisionDualLayer) {
                HdrPlan(
                    sourceHdr = SourceHdrType.DV_P7,
                    executionPath = DvExecutionPath.DV_PASSTHROUGH,
                    stripEnhancementLayer = false,
                    forceHevcBaseLayerMime = false,
                    reason = "检测到设备支持杜比视界双层硬解，Profile 7 直通播放"
                )
            } else if (forceConvert) {
                HdrPlan(
                    sourceHdr = SourceHdrType.DV_P7,
                    executionPath = DvExecutionPath.DV_P7_TO_P81_EL_STRIP,
                    stripEnhancementLayer = true,
                    forceHevcBaseLayerMime = false,
                    reason = "按设置剥离 P7 EL 并重写 dvcC 为 P8.1 兼容输出（适用 MEL，FEL 建议降级 HDR10）"
                )
            } else {
                HdrPlan(
                    sourceHdr = SourceHdrType.DV_P7,
                    executionPath = DvExecutionPath.DV_P7_TO_P81_EL_STRIP,
                    stripEnhancementLayer = true,
                    forceHevcBaseLayerMime = false,
                    reason = "单层 DV 设备：实时剥离 P7 EL 并重写 dvcC 为 P8.1 兼容输出"
                )
            }
        }

        if (caps.supportsHdr10) {
            return HdrPlan(
                sourceHdr = SourceHdrType.DV_P7,
                executionPath = DvExecutionPath.HDR10_BASE_LAYER,
                stripEnhancementLayer = true,
                forceHevcBaseLayerMime = true,
                reason = "设备仅支持 HDR10，剥离增强层并直出 HDR10 基础层（无转码）"
            )
        }

        return planSdrTonemap(SourceHdrType.DV_P7, caps, settings, "SDR 设备对 DV P7 走色调映射输出")
    }
    }

    private fun planSdrTonemap(
        sourceHdr: SourceHdrType,
        caps: DeviceCaps,
        settings: UserSettings,
        reasonPrefix: String
    ): HdrPlan {
        val lowApiNeedsServerTonemap = !caps.supportsApi31HdrToneMap &&
            settings.hdrToSdrMode == HdrToSdrMode.AUTO &&
            settings.allowServerTranscodeFallback
        // DV Profile 5 (IPTPQc2, no HDR10 base layer): non-DV devices convert locally on
        // the GPU (DvGpuColorEffect MODE_IPT_P5). Server transcode is only used when the
        // user explicitly selected it; many Emby servers refuse transcoding entirely.
        if (sourceHdr == SourceHdrType.DV_P5 && settings.hdrToSdrMode != HdrToSdrMode.SERVER_TRANSCODE) {
            return HdrPlan(
                sourceHdr = sourceHdr,
                executionPath = DvExecutionPath.LOCAL_GPU_IPT_P5,
                stripEnhancementLayer = true,
                forceHevcBaseLayerMime = true,
                reason = "$reasonPrefix（DV P5 本地 GPU IPT 转换，不依赖服务端转码）"
            )
        }
        val dvP5MustTranscode = false
        val sdrDvNeedsServerTonemap = (sourceHdr == SourceHdrType.DV_P8 || sourceHdr == SourceHdrType.DV_P7) &&
            !caps.supportsDolbyVision && !caps.supportsHdr10 && !caps.supportsApi31HdrToneMap &&
            settings.hdrToSdrMode != HdrToSdrMode.LOCAL_TONEMAP
        val useServer = settings.hdrToSdrMode == HdrToSdrMode.SERVER_TRANSCODE ||
            lowApiNeedsServerTonemap ||
            dvP5MustTranscode ||
            sdrDvNeedsServerTonemap
        return if (useServer) {
            val suffix = when {
                dvP5MustTranscode -> "（DV P5 为 IPTPQc2 色彩，非杜比设备直解会发绿/发紫，已自动走服务端色调映射）"
                lowApiNeedsServerTonemap -> "（Android < 12 无系统色调映射 API，优先请求服务端转码映射）"
                else -> "（服务端转码映射）"
            }
            HdrPlan(
                sourceHdr = sourceHdr,
                executionPath = DvExecutionPath.SERVER_SDR_TRANSCODE,
                stripEnhancementLayer = true,
                forceHevcBaseLayerMime = true,
                reason = "$reasonPrefix$suffix"
            )
        } else {
            val suffix = if (!caps.supportsApi31HdrToneMap) {
                "（Android < 12 本地基础层输出，若画面偏灰请开启服务端转码映射）"
            } else {
                "（本地基础层色调映射）"
            }
            HdrPlan(
                sourceHdr = sourceHdr,
                executionPath = DvExecutionPath.LOCAL_SDR_TONEMAP,
                stripEnhancementLayer = true,
                forceHevcBaseLayerMime = true,
                reason = "$reasonPrefix$suffix"
            )
        }
    }

    /**
     * Automatic step-down fallback when decoder fails on current DV/HDR path, preventing black screens.
     */
    fun stepDown(
        current: HdrPlan,
        caps: DeviceCaps,
        settings: UserSettings
    ): HdrPlan? = when (current.executionPath) {
        DvExecutionPath.DV_PASSTHROUGH -> {
            if (current.sourceHdr == SourceHdrType.DV_P7) {
                HdrPlan(
                    sourceHdr = current.sourceHdr,
                    executionPath = DvExecutionPath.DV_P7_TO_P81_EL_STRIP,
                    stripEnhancementLayer = true,
                    forceHevcBaseLayerMime = false,
                    reason = "DV 直通失败，自动降级为 P7 剥离 EL → Profile 8.1"
                )
            } else if (caps.supportsHdr10 && current.sourceHdr != SourceHdrType.DV_P5) {
                HdrPlan(
                    sourceHdr = current.sourceHdr,
                    executionPath = DvExecutionPath.HDR10_BASE_LAYER,
                    stripEnhancementLayer = true,
                    forceHevcBaseLayerMime = true,
                    reason = "DV 直通失败，自动降级为 HDR10 基础层直出"
                )
            } else {
                planSdrTonemap(current.sourceHdr, caps, settings, "DV 直通失败，自动降级为 SDR 映射")
            }
        }
        DvExecutionPath.DV_P7_TO_P81_EL_STRIP -> {
            if (caps.supportsHdr10) {
                HdrPlan(
                    sourceHdr = current.sourceHdr,
                    executionPath = DvExecutionPath.HDR10_BASE_LAYER,
                    stripEnhancementLayer = true,
                    forceHevcBaseLayerMime = true,
                    reason = "P8.1 兼容模式失败，自动降级为 HDR10 基础层"
                )
            } else {
                planSdrTonemap(current.sourceHdr, caps, settings, "P8.1 兼容模式失败，自动降级为 SDR 映射")
            }
        }
        DvExecutionPath.HDR10_BASE_LAYER, DvExecutionPath.HDR10_PASSTHROUGH -> {
            HdrPlan(
                sourceHdr = current.sourceHdr,
                executionPath = DvExecutionPath.LOCAL_SDR_TONEMAP,
                stripEnhancementLayer = true,
                forceHevcBaseLayerMime = true,
                reason = "HDR 输出异常，自动降级为本地 SDR 色调映射"
            )
        }
        DvExecutionPath.LOCAL_SDR_TONEMAP -> {
            if (settings.allowServerTranscodeFallback) {
                HdrPlan(
                    sourceHdr = current.sourceHdr,
                    executionPath = DvExecutionPath.SERVER_SDR_TRANSCODE,
                    stripEnhancementLayer = true,
                    forceHevcBaseLayerMime = true,
                    reason = "本地映射失败，按设置启用服务端转码兜底"
                )
            } else null
        }
        DvExecutionPath.LOCAL_GPU_IPT_P5 -> {
            if (settings.allowServerTranscodeFallback) {
                HdrPlan(
                    sourceHdr = current.sourceHdr,
                    executionPath = DvExecutionPath.SERVER_SDR_TRANSCODE,
                    stripEnhancementLayer = true,
                    forceHevcBaseLayerMime = true,
                    reason = "本地 GPU IPT 转换失败，按设置启用服务端转码兜底"
                )
            } else null
        }
        DvExecutionPath.SERVER_SDR_TRANSCODE, DvExecutionPath.SDR_DIRECT -> null
    }
}

/**
 * Pure Kotlin HEVC Annex-B NAL unit filter for Dolby Vision Profile 7 -> Profile 8.1 EL stripping.
 * - Drops NAL unit type 63 (UNSPEC63 / Dolby Vision Enhancement Layer)
 * - Preserves HEVC base-layer NALUs and NAL unit type 62 (UNSPEC62 / Dolby Vision RPU)
 *   or drops both 62 & 63 when forcing pure HDR10 base-layer playback.
 */
object HevcDolbyVisionNaluFilter {
    const val NAL_UNIT_DV_RPU = 62
    const val NAL_UNIT_DV_EL = 63

    fun extractHevcNalUnitType(nalHeaderFirstByte: Byte): Int {
        return (nalHeaderFirstByte.toInt() ushr 1) and 0x3F
    }

    /**
     * Filters an Annex-B HEVC access unit byte array.
     * @param stripEl removes NAL unit type 63 (Enhancement Layer)
     * @param stripRpu removes NAL unit type 62 (RPU) for pure HDR10 base-layer fallback
     */
    fun filterAnnexBAccessUnit(data: ByteArray, stripEl: Boolean = true, stripRpu: Boolean = false): ByteArray {
        if (!stripEl && !stripRpu) return data
        if (data.size < 5) return data

        val startIndices = mutableListOf<Pair<Int, Int>>() // (startCodeOffset, nalPayloadOffset)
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
        if (startIndices.isEmpty()) return data

        val out = java.io.ByteArrayOutputStream(data.size)
        for (idx in startIndices.indices) {
            val (scStart, payloadStart) = startIndices[idx]
            val end = if (idx + 1 < startIndices.size) startIndices[idx + 1].first else data.size
            if (payloadStart >= end) continue
            val nalType = extractHevcNalUnitType(data[payloadStart])
            val drop = (stripEl && nalType == NAL_UNIT_DV_EL) || (stripRpu && nalType == NAL_UNIT_DV_RPU)
            if (!drop) {
                out.write(data, scStart, end - scStart)
            }
        }
        return out.toByteArray()
    }
}
