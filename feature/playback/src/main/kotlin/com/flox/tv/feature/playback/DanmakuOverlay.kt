package com.flox.tv.feature.playback

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import com.flox.tv.core.data.DanmakuComment
import com.flox.tv.core.data.DanmakuMode

private class ActiveDanmaku(
    val comment: DanmakuComment,
    val lane: Int,
    val widthPx: Float,
    val startTimeMs: Long,
    val durationMs: Long
)

/**
 * High-performance VSync-driven Canvas Danmaku renderer for Android TV.
 * - Uses native Android Paint on hardware-accelerated Canvas to avoid per-frame Compose recomposition.
 * - Strictly confines rendering to the top [areaPercent]% of the screen so it never obscures bottom subtitles.
 * - Resyncs immediately whenever [seekVersion] increments or [comments] changes.
 */
@Composable
fun DanmakuOverlay(
    comments: List<DanmakuComment>,
    enabled: Boolean,
    isPlaying: Boolean,
    positionMs: Long,
    seekVersion: Int,
    densityLevel: Int,
    speedMultiplier: Float,
    alpha: Float,
    fontSizeSp: Int,
    areaPercent: Int,
    modifier: Modifier = Modifier
) {
    if (!enabled || comments.isEmpty()) return

    val density = LocalDensity.current
    val fontSizePx = with(density) { fontSizeSp.toFloat() * fontScale * this.density }
    val strokeWidthPx = (fontSizePx * 0.11f).coerceIn(2f, 5f)

    val fillPaint = remember(fontSizePx, alpha) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSizePx
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            style = Paint.Style.FILL
        }
    }
    val strokePaint = remember(fontSizePx, alpha, strokeWidthPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSizePx
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = strokeWidthPx
            strokeJoin = Paint.Join.ROUND
            color = android.graphics.Color.argb((alpha * 220).toInt().coerceIn(40, 255), 0, 0, 0)
        }
    }

    val activeItems = remember { mutableListOf<ActiveDanmaku>() }
    val nextCursor = remember { intArrayOf(0) }
    var syncedClockMs by remember { mutableLongStateOf(positionMs) }
    var frameTick by remember { mutableLongStateOf(0L) }

    // Resync cursor cleanly whenever comments list or seekVersion changes
    LaunchedEffect(comments, seekVersion) {
        activeItems.clear()
        syncedClockMs = positionMs
        nextCursor[0] = lowerBound(comments, (positionMs - 300L).coerceAtLeast(0L))
    }

    // M12: Smoothly reconcile clock with player position only when drift exceeds threshold
    LaunchedEffect(positionMs) {
        val drift = kotlin.math.abs(positionMs - syncedClockMs)
        if (drift > 1200L) {
            activeItems.clear()
            nextCursor[0] = lowerBound(comments, (positionMs - 300L).coerceAtLeast(0L))
            syncedClockMs = positionMs
        } else if (drift > 280L) {
            syncedClockMs = positionMs
        }
    }

    // 60fps Choreographer loop while playing
    LaunchedEffect(isPlaying, enabled, comments, seekVersion) {
        var lastNanos = 0L
        while (enabled && isPlaying) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dtMs = ((now - lastNanos) / 1_000_000L).coerceIn(0L, 100L)
                    syncedClockMs += dtMs
                }
                lastNanos = now
                frameTick = now
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        // Touch frameTick to invalidate draw pass at VSync without recomposing parent tree
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick

        val canvasWidth = size.width
        val canvasHeight = size.height
        if (canvasWidth <= 0f || canvasHeight <= 0f) return@Canvas

        val lineHeight = fontSizePx * 1.32f
        val maxRegionHeight = canvasHeight * (areaPercent.coerceIn(20, 75) / 100f)
        val maxLanesByHeight = (maxRegionHeight / lineHeight).toInt().coerceAtLeast(2)
        val maxLanes = minOf(maxLanesByHeight, densityLevel.coerceIn(2, 12))
        val scrollDurationMs = (8500f / speedMultiplier.coerceIn(0.6f, 1.8f)).toLong()
        val fixedDurationMs = (4200f / speedMultiplier.coerceIn(0.6f, 1.8f)).toLong()
        val nowMs = syncedClockMs

        // 1. Prune expired active comments
        val iter = activeItems.iterator()
        while (iter.hasNext()) {
            val item = iter.next()
            if (nowMs - item.startTimeMs > item.durationMs || nowMs < item.startTimeMs - 1000L) {
                iter.remove()
            }
        }

        // 2. Spawn newly due comments up to a per-frame cap to guarantee zero jank
        var cursor = nextCursor[0]
        var spawned = 0
        val maxActive = maxLanes * 3
        while (cursor < comments.size && comments[cursor].timeMs <= nowMs && spawned < 6) {
            val c = comments[cursor]
            if (nowMs - c.timeMs > 1200L) {
                cursor++
                continue
            }
            if (activeItems.size >= maxActive) break

            val textWidth = fillPaint.measureText(c.text)
            val duration = if (c.mode == DanmakuMode.SCROLL) scrollDurationMs else fixedDurationMs
            val lane = pickAvailableLane(
                activeItems = activeItems,
                mode = c.mode,
                maxLanes = maxLanes,
                nowMs = nowMs,
                canvasWidth = canvasWidth
            )
            if (lane >= 0) {
                cursor++
                activeItems.add(
                    ActiveDanmaku(
                        comment = c,
                        lane = lane,
                        widthPx = textWidth,
                        startTimeMs = nowMs,
                        durationMs = duration
                    )
                )
                spawned++
            } else {
                // M13: Keep cursor on still-fresh comment so it spawns on the next frame when a lane opens
                break
            }
        }
        nextCursor[0] = cursor

        // 3. Draw active comments using nativeCanvas
        val native = drawContext.canvas.nativeCanvas
        val alphaInt = (alpha.coerceIn(0.25f, 1f) * 255).toInt()
        for (i in activeItems.indices) {
            val item = activeItems[i]
            val elapsed = (nowMs - item.startTimeMs).coerceAtLeast(0L)
            val progress = (elapsed.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)

            val x = when (item.comment.mode) {
                DanmakuMode.SCROLL -> canvasWidth - progress * (canvasWidth + item.widthPx)
                DanmakuMode.TOP, DanmakuMode.BOTTOM -> (canvasWidth - item.widthPx) / 2f
            }
            val y = when (item.comment.mode) {
                DanmakuMode.BOTTOM -> maxRegionHeight - (item.lane * lineHeight) - fontSizePx * 0.25f
                else -> (item.lane + 1) * lineHeight
            }
            if (y < fontSizePx || y > maxRegionHeight) continue

            val rgb = item.comment.colorArgb and 0x00FFFFFF
            fillPaint.color = (alphaInt shl 24) or rgb
            native.drawText(item.comment.text, x, y, strokePaint)
            native.drawText(item.comment.text, x, y, fillPaint)
        }
    }
}

private fun pickAvailableLane(
    activeItems: List<ActiveDanmaku>,
    mode: DanmakuMode,
    maxLanes: Int,
    nowMs: Long,
    canvasWidth: Float
): Int {
    for (lane in 0 until maxLanes) {
        var blocked = false
        for (i in activeItems.indices) {
            val other = activeItems[i]
            if (other.lane != lane || other.comment.mode != mode) continue
            if (mode != DanmakuMode.SCROLL) {
                blocked = true
                break
            }
            val elapsed = (nowMs - other.startTimeMs).coerceAtLeast(0L)
            val progress = (elapsed.toFloat() / other.durationMs.toFloat()).coerceIn(0f, 1f)
            val otherRightEdge = canvasWidth - progress * (canvasWidth + other.widthPx) + other.widthPx
            if (otherRightEdge > canvasWidth * 0.88f) {
                blocked = true
                break
            }
        }
        if (!blocked) return lane
    }
    return -1
}

private fun lowerBound(comments: List<DanmakuComment>, targetMs: Long): Int {
    var lo = 0
    var hi = comments.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (comments[mid].timeMs < targetMs) lo = mid + 1 else hi = mid
    }
    return lo
}
