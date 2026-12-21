package com.flox.tv.core.player

/**
 * JNI bridge to the native 32-bit armeabi-v7a Dolby Vision bitstream library (`libflox_dovi.so`).
 *
 * On Android ARM devices, loads `libflox_dovi.so` compiled via Android NDK CMake and processes
 * HEVC video access units (HVCC length-prefixed & Annex-B) in native C++ inside Media3's
 * extractor pipeline:
 * - Mode 1 (P7 -> P8.1): Strips NALU type 63 (EL) and preserves NALU type 62 (RPU).
 * - Mode 2 (HDR10 Base Layer): Strips both NALU 63 (EL) and NALU 62 (RPU).
 *
 * On non-Android JVM unit-test hosts (x86_64), gracefully detects that the ARM `.so` is unavailable
 * and reports `isNativeLoaded = false` so unit tests can run while honestly reflecting native status.
 */
object NativeDoviBridge {
    const val MODE_PASSTHROUGH = 0
    const val MODE_P7_TO_P81 = 1
    const val MODE_HDR10_BASE_LAYER = 2

    @Volatile
    var isNativeLoaded: Boolean = false
        private set

    @Volatile
    var nativeVersion: String = "JVM fallback (non-ARM host)"
        private set

    init {
        try {
            System.loadLibrary("flox_dovi")
            isNativeLoaded = true
            nativeVersion = runCatching { nativeGetVersion() }.getOrDefault("libflox_dovi 1.0.0")
        } catch (_: UnsatisfiedLinkError) {
            isNativeLoaded = false
        } catch (_: SecurityException) {
            isNativeLoaded = false
        }
    }

    external fun nativeGetVersion(): String

    external fun nativeProcessHevcSample(
        input: ByteArray,
        length: Int,
        mode: Int,
        statsOut: LongArray
    ): ByteArray

    external fun nativeRewriteDoviCodecString(
        codecs: String?,
        mode: Int
    ): String

    data class NativeSampleResult(
        val bytes: ByteArray,
        val elStripped: Int,
        val rpuPreserved: Int,
        val usedNativeSo: Boolean
    )

    fun processSample(
        data: ByteArray,
        stripEl: Boolean,
        stripRpu: Boolean
    ): NativeSampleResult {
        val mode = when {
            stripEl && stripRpu -> MODE_HDR10_BASE_LAYER
            stripEl -> MODE_P7_TO_P81
            else -> MODE_PASSTHROUGH
        }
        if (mode == MODE_PASSTHROUGH || data.size < 6) {
            return NativeSampleResult(data, 0, 0, isNativeLoaded)
        }
        if (isNativeLoaded) {
            val nativeRes = runCatching {
                val stats = LongArray(3)
                val out = nativeProcessHevcSample(data, data.size, mode, stats)
                NativeSampleResult(
                    bytes = out,
                    elStripped = stats[0].toInt(),
                    rpuPreserved = stats[1].toInt(),
                    usedNativeSo = true
                )
            }.getOrNull()
            if (nativeRes != null) return nativeRes
        }
        // Host-JVM fallback for x86_64 unit testing only
        val (bytes, el, rpu) = DolbyVisionP7ToP8ExtractorsFactory.filterVideoAccessUnitJvmFallback(
            data = data,
            stripEl = stripEl,
            stripRpu = stripRpu
        )
        return NativeSampleResult(bytes, el, rpu, usedNativeSo = false)
    }

    fun rewriteCodecString(codecs: String?, mode: Int): String {
        if (isNativeLoaded) {
            return runCatching { nativeRewriteDoviCodecString(codecs, mode) }
                .getOrElse { fallbackRewriteCodec(codecs, mode) }
        }
        return fallbackRewriteCodec(codecs, mode)
    }

    private fun fallbackRewriteCodec(codecs: String?, mode: Int): String {
        if (mode == MODE_HDR10_BASE_LAYER) return "hvc1.2.4.L153.B0"
        val raw = codecs.orEmpty()
        if (mode == MODE_P7_TO_P81) {
            if (raw.startsWith("dvhe.07", ignoreCase = true) || raw.startsWith("dvh1.07", ignoreCase = true)) {
                val suffix = raw.substringAfter("07", ".06").ifBlank { ".06" }
                return "dvhe.08$suffix"
            }
            if (raw.isBlank()) return ""
        }
        return raw
    }
}
