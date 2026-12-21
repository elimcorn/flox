package com.flox.tv.core.player

import android.app.Activity
import android.os.Build
import android.view.Display
import android.view.Surface
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Automatic Display Refresh Rate Matcher (23.976 / 24 / 25 / 50 / 59.94 / 60 Hz).
 * - Selects the best exact or integer-multiple Display.Mode on API 23+ (plus Surface.setFrameRate on API 30+).
 * - Restores the original preferredDisplayModeId cleanly on playback exit.
 * - Silently no-ops on unsupported devices or when disabled in Settings.
 */
class RefreshRateController {
    private var originalModeId: Int? = null
    private var activeSwitchedModeId: Int? = null
    private var lastSurfaceRef: java.lang.ref.WeakReference<Surface>? = null

    fun applyForVideoFrameRate(
        activity: Activity?,
        surface: Surface?,
        videoFps: Float,
        enabled: Boolean
    ): Float? {
        if (!enabled || activity == null || videoFps <= 1f) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && surface != null && surface.isValid) {
            lastSurfaceRef = java.lang.ref.WeakReference(surface)
            runCatching {
                surface.setFrameRate(videoFps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
            }
        }
        val window = activity.window ?: return null
        val display: Display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay
        } ?: return null

        val currentMode = display.mode ?: return null
        if (originalModeId == null) {
            originalModeId = window.attributes.preferredDisplayModeId.takeIf { it != 0 } ?: currentMode.modeId
        }

        val supported = display.supportedModes.orEmpty()
        val bestMode = pickBestDisplayMode(supported, currentMode, videoFps) ?: return null
        if (bestMode.modeId != currentMode.modeId && bestMode.modeId != activeSwitchedModeId) {
            runCatching {
                val lp = window.attributes
                lp.preferredDisplayModeId = bestMode.modeId
                window.attributes = lp
                activeSwitchedModeId = bestMode.modeId
            }
        }
        return bestMode.refreshRate
    }

    fun restore(activity: Activity?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val s = lastSurfaceRef?.get()
            if (s != null && s.isValid) {
                runCatching {
                    s.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                }
            }
        }
        lastSurfaceRef = null
        if (originalModeId != null || activeSwitchedModeId != null) {
            val window = activity?.window
            if (window != null) {
                runCatching {
                    val lp = window.attributes
                    // Reset to 0 (system preferred mode) so display refresh rate is never locked
                    lp.preferredDisplayModeId = 0
                    window.attributes = lp
                }
            }
        }
        originalModeId = null
        activeSwitchedModeId = null
    }

    companion object {
        fun pickBestDisplayMode(
            supportedModes: Array<out Display.Mode>,
            currentMode: Display.Mode,
            videoFps: Float
        ): Display.Mode? {
            if (supportedModes.isEmpty() || videoFps <= 1f) return null
            // Strictly keep current physical resolution so 4K displays never drop to 1080p24
            val sameRes = supportedModes.filter {
                it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight
            }
            if (sameRes.isEmpty()) return null

            return pickBestRateCandidate(sameRes.map { it to it.refreshRate }, videoFps)?.first
        }

        /**
         * Pure rate-matching algorithm (unit-testable without Android Display):
         * 1. Exact match within 0.08 Hz (e.g. 23.976 -> 23.976, 59.94 -> 59.94)
         * 2. Integer multiple (e.g. 23.976 -> 47.952 or 119.88, 25 -> 50, 30 -> 60)
         * 3. Closest match within 0.5 Hz (e.g. 23.976 -> 24.0 if 23.976 unavailable)
         */
        fun <T> pickBestRateCandidate(candidates: List<Pair<T, Float>>, videoFps: Float): Pair<T, Float>? {
            if (candidates.isEmpty() || videoFps <= 1f) return null
            // 1. Exact match
            candidates.minByOrNull { abs(it.second - videoFps) }
                ?.takeIf { abs(it.second - videoFps) <= 0.08f }
                ?.let { return it }

            // 2. Integer multiple (2x, 3x, 4x, 5x)
            val multiples = candidates.filter { (_, rate) ->
                val ratio = rate / videoFps
                val nearestInt = ratio.roundToInt()
                nearestInt in 2..5 && abs(ratio - nearestInt) <= 0.015f
            }
            if (multiples.isNotEmpty()) {
                return multiples.minByOrNull { it.second }
            }

            // 3. Near match within 0.5 Hz
            return candidates.minByOrNull { abs(it.second - videoFps) }
                ?.takeIf { abs(it.second - videoFps) <= 0.5f }
        }
    }
}
