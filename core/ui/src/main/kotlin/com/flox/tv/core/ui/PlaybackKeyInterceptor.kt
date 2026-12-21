package com.flox.tv.core.ui

import android.view.KeyEvent
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Activity-level remote key interceptor registry for PlaybackScreen.
 * Ensures bare-screen playback remote controls (Left/Right seek, Up/Down OSD summon,
 * Center play/pause, Back layered close) NEVER go dead even if Android TV temporarily
 * drops Compose focus (e.g. after OSD auto-hide or system volume toast).
 */
class PlaybackKeyInterceptorRegistry {
    @Volatile
    var handler: ((KeyEvent) -> Boolean)? = null

    fun dispatch(event: KeyEvent): Boolean {
        return handler?.invoke(event) ?: false
    }
}

val LocalPlaybackKeyInterceptor = staticCompositionLocalOf<PlaybackKeyInterceptorRegistry?> { null }
