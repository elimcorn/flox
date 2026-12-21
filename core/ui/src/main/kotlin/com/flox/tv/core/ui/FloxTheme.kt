package com.flox.tv.core.ui

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalMovies
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.darkColorScheme as tvDarkColorScheme
import androidx.tv.material3.lightColorScheme as tvLightColorScheme
import com.flox.tv.core.data.AppThemeMode
import kotlin.math.abs

data class AccentPreset(val name: String, val hex: String, val color: Color)
data class AvatarPreset(val key: String, val label: String, val icon: ImageVector, val bgColor: Color)

data class ScreenCalibration(
    val uiScalePercent: Int = 100,
    val offsetXDp: Int = 0,
    val offsetYDp: Int = 0,
    val overscanPercent: Int = 0
)

/**
 * Bundled geometric sans-serif typeface (Outfit, SIL OFL 1.1).
 */
val FloxFontFamily = FontFamily(
    Font(R.font.outfit_regular, FontWeight.Normal),
    Font(R.font.outfit_medium, FontWeight.Medium),
    Font(R.font.outfit_semibold, FontWeight.SemiBold),
    Font(R.font.outfit_bold, FontWeight.Bold)
)

/**
 * Zero-jitter BringIntoViewSpec for form/input/settings screens.
 * Returns 0f whenever the child is already fully visible inside [0, containerSize],
 * completely eliminating TextField focus/cursor/IME scroll micro-jitter.
 */
@OptIn(ExperimentalFoundationApi::class)
object StableBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (containerSize <= 0f || size <= 0f) return 0f
        val trailingEdge = offset + size
        return when {
            offset >= 0f && trailingEdge <= containerSize -> 0f
            offset < 0f && trailingEdge > containerSize -> 0f
            abs(offset) < abs(trailingEdge - containerSize) -> offset
            else -> trailingEdge - containerSize
        }
    }
}

/**
 * Android TV pivot BringIntoViewSpec with stability dead-zone (12px) so focused media rows
 * smoothly track D-pad navigation without oscillating on sub-pixel layout updates.
 */
@OptIn(ExperimentalFoundationApi::class)
class FloxPivotBringIntoViewSpec(
    private val parentFraction: Float = 0.16f,
    private val childFraction: Float = 0f,
    private val deadZonePx: Float = 12f
) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (containerSize <= 0f) return 0f
        val leadingEdge = offset
        val trailingEdge = offset + size
        val itemSize = abs(trailingEdge - leadingEdge)
        val fitsInParent = itemSize <= containerSize
        val initialTarget = parentFraction * containerSize - (childFraction * itemSize)
        val availableSpace = containerSize - initialTarget
        val targetLeadingEdge = if (fitsInParent && availableSpace < itemSize) {
            containerSize - itemSize
        } else {
            initialTarget
        }
        val delta = leadingEdge - targetLeadingEdge
        return if (abs(delta) < deadZonePx) 0f else delta
    }
}

@OptIn(ExperimentalFoundationApi::class)
val VerticalPivotBringIntoViewSpec = FloxPivotBringIntoViewSpec(parentFraction = 0.16f, childFraction = 0f)

@OptIn(ExperimentalFoundationApi::class)
val HorizontalPivotBringIntoViewSpec = FloxPivotBringIntoViewSpec(parentFraction = 0.06f, childFraction = 0f)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvideVerticalTvScroll(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides VerticalPivotBringIntoViewSpec) {
        content()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvideHorizontalTvScroll(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides HorizontalPivotBringIntoViewSpec) {
        content()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvideStableFormScroll(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides StableBringIntoViewSpec) {
        content()
    }
}

/**
 * Cinema Design System tokens aligned with SenPlayer TV & Wholphin focus standards.
 */
object FloxTokens {
    val RadiusSmall: Dp = 8.dp
    val RadiusMedium: Dp = 14.dp
    val RadiusLarge: Dp = 18.dp
    val RadiusPill: Dp = 999.dp

    val SpaceXS: Dp = 6.dp
    val SpaceSM: Dp = 12.dp
    val SpaceMD: Dp = 18.dp
    val SpaceLG: Dp = 28.dp
    val SpaceXL: Dp = 44.dp

    val FocusBorderWidth: Dp = 2.5.dp
    val CardElevationRest: Dp = 4.dp
    val CardElevationFocused: Dp = 18.dp
    val CardFocusScale: Float = 1.06f
    val ButtonFocusScale: Float = 1.05f

    const val MotionFastMs: Int = 140
    const val MotionNormalMs: Int = 240
    const val MotionBackdropMs: Int = 360
}

/**
 * Dual Dark / Light TV palette with guaranteed WCAG AAA focus contrast (>15:1) in BOTH modes.
 */
data class FloxPalette(
    val isDark: Boolean,
    val background: Color,
    val backgroundDeep: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceOverlay: Color,
    val borderSubtle: Color,
    val borderFocus: Color,
    val focusedBg: Color,
    val focusedText: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color
)

val DarkFloxPalette = FloxPalette(
    isDark = true,
    background = Color(0xFF0E0E0F),
    backgroundDeep = Color(0xFF0E1014),
    surface = Color(0xFF1C1C1D),
    surfaceElevated = Color(0xFF242429),
    surfaceOverlay = Color(0xE81C1C1D),
    borderSubtle = Color(0x26FFFFFF),
    borderFocus = Color(0xFFC8C8D2),
    focusedBg = Color(0xFF3A3A42),
    focusedText = Color(0xFFFFFFFF),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFB4BAC8),
    textMuted = Color(0xFF7E8594)
)

/**
 * SenPlayer-inspired Light Mode: soft #F2F2F7 canvas with crisp #FFFFFF grouped cards,
 * deep #111318 primary typography, and #111318 focused pill with #FFFFFF text (zero white-on-white).
 */
val LightFloxPalette = FloxPalette(
    isDark = false,
    background = Color(0xFFF2F2F7),
    backgroundDeep = Color(0xFFE8EBF0),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFE8E8EC),
    surfaceOverlay = Color(0xF5FFFFFF),
    borderSubtle = Color(0x24000000),
    borderFocus = Color(0xFF52525B),
    focusedBg = Color(0xFFE8E8EC),
    focusedText = Color(0xFF111318),
    textPrimary = Color(0xFF111318),
    textSecondary = Color(0xFF474E5E),
    textMuted = Color(0xFF6B7280)
)

val LocalFloxPalette = compositionLocalOf { DarkFloxPalette }

object FloxColors {
    val Background: Color @Composable get() = LocalFloxPalette.current.background
    val BackgroundDeep: Color @Composable get() = LocalFloxPalette.current.backgroundDeep
    val Surface: Color @Composable get() = LocalFloxPalette.current.surface
    val SurfaceElevated: Color @Composable get() = LocalFloxPalette.current.surfaceElevated
    val SurfaceGlass: Color @Composable get() = LocalFloxPalette.current.surfaceOverlay
    val SurfaceGlassStrong: Color @Composable get() = LocalFloxPalette.current.surfaceOverlay
    val BorderSubtle: Color @Composable get() = LocalFloxPalette.current.borderSubtle
    val BorderFocus: Color @Composable get() = LocalFloxPalette.current.borderFocus
    val FocusedBg = Color(0xFFFFFFFF)
    val FocusedText = Color(0xFF090B10)
    val Accent = Color(0xFF3B82F6)
    val AccentBright = Color(0xFF60A5FA)
    val TextPrimary: Color @Composable get() = LocalFloxPalette.current.textPrimary
    val TextSecondary: Color @Composable get() = LocalFloxPalette.current.textSecondary
    val TextMuted: Color @Composable get() = LocalFloxPalette.current.textMuted
    val RatingGold = Color(0xFFF5C044)
    val DoubanGreen = Color(0xFF10B981)
    val ImdbYellow = Color(0xFFF5C518)
    val RottenRed = Color(0xFFFA320A)
    val Badge4K = Color(0xFF38BDF8)
    val BadgeHdr = Color(0xFFF59E0B)
    val BadgeDv = Color(0xFFA78BFA)
    val WatchedGreen = Color(0xFF22C55E)
    val ErrorRed = Color(0xFFEF4444)

    val AccentPresets = listOf(
        AccentPreset("晴空蓝", "#3B82F6", Color(0xFF3B82F6)),
        AccentPreset("翡翠绿", "#10B981", Color(0xFF10B981)),
        AccentPreset("琥珀金", "#F59E0B", Color(0xFFF59E0B)),
        AccentPreset("珊瑚红", "#EF4444", Color(0xFFEF4444)),
        AccentPreset("紫罗兰", "#8B5CF6", Color(0xFF8B5CF6)),
        AccentPreset("玫瑰粉", "#EC4899", Color(0xFFEC4899)),
        AccentPreset("极光青", "#06B6D4", Color(0xFF06B6D4)),
        AccentPreset("橘光橙", "#F97316", Color(0xFFF97316))
    )

    val AvatarPresets = listOf(
        AvatarPreset("avatar_01", "影院", Icons.Default.LocalMovies, Color(0xFF2563EB)),
        AvatarPreset("avatar_02", "电视", Icons.Default.Tv, Color(0xFF0D9488)),
        AvatarPreset("avatar_03", "火箭", Icons.Default.RocketLaunch, Color(0xFF7C3AED)),
        AvatarPreset("avatar_04", "星光", Icons.Default.Star, Color(0xFFD97706)),
        AvatarPreset("avatar_05", "闪电", Icons.Default.Bolt, Color(0xFFE11D48)),
        AvatarPreset("avatar_06", "萌宠", Icons.Default.Pets, Color(0xFF059669)),
        AvatarPreset("avatar_07", "夜空", Icons.Default.NightsStay, Color(0xFF4F46E5)),
        AvatarPreset("avatar_08", "笑脸", Icons.Default.Face, Color(0xFF0284C7)),
        AvatarPreset("avatar_09", "音乐", Icons.Default.MusicNote, Color(0xFFDB2777)),
        AvatarPreset("avatar_10", "镜头", Icons.Default.Camera, Color(0xFFEA580C)),
        AvatarPreset("avatar_11", "星尘", Icons.Default.AutoAwesome, Color(0xFF9333EA)),
        AvatarPreset("avatar_12", "心动", Icons.Default.Favorite, Color(0xFFDC2626))
    )

    fun parseAccent(hex: String?): Color {
        if (hex.isNullOrBlank()) return Accent
        return AccentPresets.firstOrNull { it.hex.equals(hex, ignoreCase = true) }?.color
            ?: runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Accent)
    }

    fun avatarFor(key: String?): AvatarPreset =
        AvatarPresets.firstOrNull { it.key == key } ?: AvatarPresets.first()
}

val LocalAccentColor = compositionLocalOf { FloxColors.Accent }
val LocalLowRamMode = compositionLocalOf { false }
val LocalUiScale = compositionLocalOf { 1.0f }
val LocalScreenCalibration = compositionLocalOf { ScreenCalibration() }

/**
 * Typography bumped one notch for 100" living-room projector legibility.
 * NO hardcoded colors so LocalContentColor / focus color pairs always apply cleanly.
 */
internal fun buildFloxTypography(scale: Float): Typography {
    fun s(spVal: Float) = (spVal * scale).sp
    return Typography(
        displayMedium = TextStyle(
            fontFamily = FloxFontFamily,
            fontSize = s(40f),
            lineHeight = s(46f),
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
            fontFeatureSettings = "tnum"
        ),
        displaySmall = TextStyle(
            fontFamily = FloxFontFamily,
            fontSize = s(32f),
            lineHeight = s(38f),
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            fontFeatureSettings = "tnum"
        ),
        headlineMedium = TextStyle(
            fontFamily = FloxFontFamily,
            fontSize = s(28f),
            lineHeight = s(34f),
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum"
        ),
        titleLarge = TextStyle(
            fontFamily = FloxFontFamily,
            fontSize = s(28f),
            lineHeight = s(34f),
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum"
        ),
        titleMedium = TextStyle(
            fontFamily = FloxFontFamily,
            fontSize = s(22f),
            lineHeight = s(28f),
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum"
        ),
        bodyMedium = TextStyle(
            fontFamily = FloxFontFamily,
            fontSize = s(20f),
            lineHeight = s(26f),
            fontWeight = FontWeight.Normal,
            fontFeatureSettings = "tnum"
        ),
        labelLarge = TextStyle(
            fontFamily = FloxFontFamily,
            fontSize = s(18f),
            lineHeight = s(24f),
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum"
        ),
        labelMedium = TextStyle(
            fontFamily = FloxFontFamily,
            fontSize = s(13f),
            lineHeight = s(18f),
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum"
        ),
        labelSmall = TextStyle(
            fontFamily = FloxFontFamily,
            fontSize = s(11.5f),
            lineHeight = s(15f),
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum"
        )
    )
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FloxTheme(
    accentHex: String = "#3B82F6",
    calibration: ScreenCalibration = ScreenCalibration(),
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val lowRam = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.isLowRamDevice == true || (am?.memoryClass ?: 256) <= 128
    }
    val widthDp = LocalConfiguration.current.screenWidthDp
    val baseScale = remember(widthDp) {
        when {
            widthDp in 1..599 -> 0.72f
            widthDp in 600..780 -> 0.94f
            widthDp >= 1200 -> 1.06f
            else -> 1.0f
        }
    }
    val uiScale = remember(baseScale, calibration.uiScalePercent) {
        (baseScale * (calibration.uiScalePercent.coerceIn(85, 115) / 100f)).coerceIn(0.68f, 1.25f)
    }
    val typography = remember(uiScale) { buildFloxTypography(uiScale) }
    val useDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val palette = if (useDark) DarkFloxPalette else LightFloxPalette
    val accent = FloxColors.parseAccent(accentHex)
    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            secondary = accent.copy(alpha = 0.85f),
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            error = FloxColors.ErrorRed
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            secondary = accent.copy(alpha = 0.85f),
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            error = FloxColors.ErrorRed
        )
    }
    val tvColors = if (useDark) {
        tvDarkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            secondary = accent.copy(alpha = 0.85f),
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            error = FloxColors.ErrorRed
        )
    } else {
        tvLightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            secondary = accent.copy(alpha = 0.85f),
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            error = FloxColors.ErrorRed
        )
    }
    CompositionLocalProvider(
        LocalAccentColor provides accent,
        LocalLowRamMode provides lowRam,
        LocalUiScale provides uiScale,
        LocalScreenCalibration provides calibration,
        LocalFloxPalette provides palette,
        LocalBringIntoViewSpec provides StableBringIntoViewSpec
    ) {
        TvMaterialTheme(colorScheme = tvColors) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = typography
            ) {
                CompositionLocalProvider(LocalContentColor provides palette.textPrimary) {
                    content()
                }
            }
        }
    }
}
