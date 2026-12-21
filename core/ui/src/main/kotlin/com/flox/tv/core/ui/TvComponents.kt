package com.flox.tv.core.ui

import android.view.KeyEvent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Glow
import androidx.tv.material3.Surface as TvSurface
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.flox.tv.core.auth.LanQrInputServer
import com.flox.tv.core.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Adaptive Dark / Light cinema canvas background (ZERO dark border in Light Mode).
 */
@Composable
fun CinemaBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val accent = LocalAccentColor.current
    val palette = LocalFloxPalette.current
    val bgBrush = if (palette.isDark) {
        Brush.verticalGradient(
            0.0f to Color(0xFF10131C),
            0.42f to palette.background,
            1.0f to palette.backgroundDeep
        )
    } else {
        Brush.verticalGradient(
            0.0f to palette.background,
            0.55f to palette.background,
            1.0f to palette.backgroundDeep
        )
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgBrush)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = if (palette.isDark) 0.09f else 0.05f),
                            Color.Transparent
                        ),
                        center = Offset(200f, 80f),
                        radius = 900f
                    )
                )
        )
        content()
    }
}

/**
 * Safe overscan & projector calibration container (uniform scale + X/Y offset + overscan margins).
 */
@Composable
fun OverscanBox(
    overscanPercent: Int = 0,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val scale = LocalUiScale.current
    val phone = isPhoneLayout()
    val cal = LocalScreenCalibration.current
    val effectiveOverscan = maxOf(overscanPercent, cal.overscanPercent).coerceIn(0, 8)
    val extraH = (effectiveOverscan * 8).dp
    val extraV = (effectiveOverscan * 5).dp
    Box(
        modifier = modifier
            .fillMaxSize()
            .offset(x = cal.offsetXDp.dp, y = cal.offsetYDp.dp)
            .padding(horizontal = if (phone) 16.dp else (40f * scale).dp + extraH, vertical = if (phone) 8.dp else (20f * scale).dp + extraV),
        content = content
    )
}

@Composable
fun AvatarBadge(
    avatarKey: String,
    size: Dp = 56.dp,
    modifier: Modifier = Modifier
) {
    val preset = FloxColors.avatarFor(avatarKey)
    Box(
        modifier = modifier
            .size(size)
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(preset.bgColor, preset.bgColor.copy(alpha = 0.78f))
                )
            )
            .border(1.5.dp, Color.White.copy(alpha = 0.28f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = preset.icon,
            contentDescription = preset.label,
            tint = Color.White,
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

/**
 * Official Compose for TV clickable surface with Material3 LocalContentColor bridge,
 * automatically respecting Dark / Light palettes with paired high-contrast focus colors.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FloxClickableSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(FloxTokens.RadiusMedium),
    containerColor: Color = LocalFloxPalette.current.surface,
    focusedContainerColor: Color = LocalFloxPalette.current.focusedBg,
    contentColor: Color = LocalFloxPalette.current.textPrimary,
    focusedContentColor: Color = LocalFloxPalette.current.focusedText,
    borderColor: Color = LocalFloxPalette.current.borderSubtle,
    focusedBorderColor: Color = LocalFloxPalette.current.borderFocus,
    focusedBorderWidth: Dp = FloxTokens.FocusBorderWidth,
    focusedScale: Float = FloxTokens.ButtonFocusScale,
    onFocusedChanged: (Boolean) -> Unit = {},
    content: @Composable BoxScope.() -> Unit
) {
    val lowRam = LocalLowRamMode.current
    val palette = LocalFloxPalette.current
    var isFocused by remember { mutableStateOf(false) }
    val menuModifier = if (onLongClick != null) {
        Modifier.onPreviewKeyEvent { keyEvent ->
            if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_MENU
            ) {
                onLongClick()
                true
            } else {
                false
            }
        }
    } else {
        Modifier
    }

    TvSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        enabled = enabled,
        modifier = modifier
            .then(menuModifier)
            .onFocusChanged { state ->
                val focusedNow = state.isFocused || state.hasFocus
                if (focusedNow != isFocused) {
                    isFocused = focusedNow
                    onFocusedChanged(focusedNow)
                }
            },
        shape = ClickableSurfaceDefaults.shape(
            shape = shape,
            focusedShape = shape,
            pressedShape = shape
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = containerColor,
            contentColor = contentColor,
            focusedContainerColor = focusedContainerColor,
            focusedContentColor = focusedContentColor,
            pressedContainerColor = focusedContainerColor,
            pressedContentColor = focusedContentColor,
            disabledContainerColor = palette.surface.copy(alpha = 0.45f),
            disabledContentColor = palette.textMuted
        ),
        scale = ClickableSurfaceDefaults.scale(
            scale = 1f,
            focusedScale = focusedScale,
            pressedScale = 0.98f
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(border = BorderStroke(1.dp, borderColor), shape = shape),
            focusedBorder = Border(border = BorderStroke(focusedBorderWidth, focusedBorderColor), shape = shape),
            pressedBorder = Border(border = BorderStroke(focusedBorderWidth, focusedBorderColor), shape = shape)
        ),
        glow = ClickableSurfaceDefaults.glow(
            glow = Glow.None,
            focusedGlow = Glow(
                elevationColor = if (palette.isDark) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.24f),
                elevation = if (lowRam) 8.dp else 12.dp
            )
        )
    ) {
        val activeContentColor = when {
            !enabled -> palette.textMuted
            isFocused -> focusedContentColor
            else -> contentColor
        }
        CompositionLocalProvider(LocalContentColor provides activeContentColor) {
            content()
        }
    }
}

/**
 * High-contrast pill button supporting both Dark and Light Modes with paired focus colors.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FloxButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true
) {
    val accent = LocalAccentColor.current
    val lowRam = LocalLowRamMode.current
    val palette = LocalFloxPalette.current
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(FloxTokens.RadiusPill)

    // v0.5.5: Strict "only ONE dark/inverse focus block per screen".
    // Unfocused buttons always stay light-neutral (Light Mode) or dark-neutral (Dark Mode);
    // ONLY the focused button turns solid inverse highlight.
    // v0.5.15: primary is a real solid accent button (was border-only fake).
    val restBg = if (primary) accent else palette.surfaceElevated
    val restContentColor = if (primary) Color.White else palette.textPrimary
    val focusedBg = palette.focusedBg
    val focusedTextColor = palette.focusedText
    val activeTextColor = when {
        !enabled -> palette.textMuted
        isFocused -> focusedTextColor
        else -> restContentColor
    }

    TvSurface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.onFocusChanged { isFocused = it.isFocused || it.hasFocus },
        shape = ClickableSurfaceDefaults.shape(
            shape = shape,
            focusedShape = shape,
            pressedShape = shape
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = restBg,
            contentColor = restContentColor,
            focusedContainerColor = focusedBg,
            focusedContentColor = focusedTextColor,
            pressedContainerColor = focusedBg.copy(alpha = 0.88f),
            pressedContentColor = focusedTextColor,
            disabledContainerColor = palette.surfaceElevated.copy(alpha = 0.42f),
            disabledContentColor = palette.textMuted
        ),
        scale = ClickableSurfaceDefaults.scale(
            scale = 1f,
            focusedScale = if (lowRam) 1f else FloxTokens.ButtonFocusScale,
            pressedScale = 0.98f
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(if (primary) 1.5.dp else 1.dp, if (primary) palette.textSecondary.copy(alpha = 0.5f) else palette.borderSubtle),
                shape = shape
            ),
            focusedBorder = Border(
                border = BorderStroke(FloxTokens.FocusBorderWidth, palette.borderFocus),
                shape = shape
            )
        ),
        glow = ClickableSurfaceDefaults.glow(
            glow = Glow.None,
            focusedGlow = if (lowRam) Glow.None else Glow(
                elevationColor = if (palette.isDark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.16f),
                elevation = 8.dp
            )
        )
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = activeTextColor,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp)
        )
    }
}

/**
 * Navigation & filter pill chip.
 * Guaranteed WCAG AAA contrast in BOTH Dark Mode (white pill / dark text) and Light Mode (dark pill / white text).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FloxChip(
    text: String,
    selected: Boolean = false,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    largeNav: Boolean = false,
    modifier: Modifier = Modifier
) {
    val lowRam = LocalLowRamMode.current
    val palette = LocalFloxPalette.current
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(FloxTokens.RadiusPill)

    // v0.5.5: Strict "only ONE dark/inverse focus block per screen".
    // - Unselected: subtle neutral surface + dark/light text
    // - Selected (unfocused): neutral tinted surface + subtle border + dot/checkmark indicator (NEVER solid black!)
    // - Focused: the ONLY solid inverse highlight pill on screen
    val restContainerColor = if (selected) {
        if (palette.isDark) Color(0xFF282E3C) else Color(0xFFDDE2EB)
    } else {
        if (palette.isDark) Color(0xFF181B24) else Color(0xFFECEFF5)
    }
    val restContentColor = if (selected) {
        palette.textPrimary
    } else {
        if (palette.isDark) Color(0xFFB4BCCB) else Color(0xFF374151)
    }
    val restBorderColor = if (selected) {
        if (palette.isDark) Color(0x88FFFFFF) else Color(0x66111318)
    } else {
        if (palette.isDark) Color(0x26FFFFFF) else Color(0x1F000000)
    }
    val activeTextColor = if (isFocused) palette.focusedText else restContentColor

    TvSurface(
        onClick = onClick,
        modifier = modifier.onFocusChanged { st ->
            val focusedNow = st.isFocused || st.hasFocus
            val wasFocused = isFocused
            isFocused = focusedNow
            if (focusedNow && !wasFocused) {
                onFocused?.invoke()
            }
        },
        shape = ClickableSurfaceDefaults.shape(
            shape = shape,
            focusedShape = shape,
            pressedShape = shape
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = restContainerColor,
            contentColor = restContentColor,
            focusedContainerColor = palette.focusedBg,
            focusedContentColor = palette.focusedText,
            pressedContainerColor = palette.focusedBg.copy(alpha = 0.85f),
            pressedContentColor = palette.focusedText
        ),
        scale = ClickableSurfaceDefaults.scale(
            scale = 1f,
            focusedScale = if (lowRam) 1f else 1.05f,
            pressedScale = 0.98f
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(
                    width = if (selected) 2.dp else 1.dp,
                    color = restBorderColor
                ),
                shape = shape
            ),
            focusedBorder = Border(
                border = BorderStroke(2.5.dp, palette.borderFocus),
                shape = shape
            )
        )
    ) {
        val displayChipText = if (selected && !largeNav && !text.startsWith("✓") && !text.startsWith("●")) "✓ $text" else text
        Text(
            text = displayChipText,
            style = if (largeNav) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge,
            fontWeight = if (largeNav || selected || isFocused) FontWeight.Bold else FontWeight.Medium,
            color = activeTextColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(
                horizontal = if (largeNav) 22.dp else 16.dp,
                vertical = if (largeNav) 10.dp else 8.dp
            )
        )
    }
}

/**
 * Unified TV Text Field + Phone QR Scan Input button.
 * Wrapped in StableBringIntoViewSpec so focusing the input NEVER causes screen jitter.
 */
@Composable
fun FloxTextFieldWithQr(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onQrValueSubmitted: ((String) -> Unit)? = null
) {
    val accent = LocalAccentColor.current
    val palette = LocalFloxPalette.current
    var showQrModal by remember { mutableStateOf(false) }

    ProvideStableFormScroll {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(label, color = palette.textSecondary) },
                placeholder = if (placeholder.isNotBlank()) {
                    { Text(placeholder, color = palette.textMuted) }
                } else null,
                singleLine = singleLine,
                visualTransformation = visualTransformation,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.borderFocus,
                    unfocusedBorderColor = palette.borderSubtle,
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary,
                    focusedContainerColor = palette.surface,
                    unfocusedContainerColor = palette.surface,
                    cursorColor = accent
                ),
                modifier = Modifier.weight(1f)
            )
            FloxClickableSurface(
                onClick = { showQrModal = true },
                shape = RoundedCornerShape(FloxTokens.RadiusMedium),
                containerColor = palette.surfaceElevated,
                focusedContainerColor = palette.focusedBg,
                contentColor = palette.textPrimary,
                focusedContentColor = palette.focusedText,
                modifier = Modifier.height(54.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.QrCode2, contentDescription = "扫码输入", modifier = Modifier.size(20.dp))
                    Text("扫码输入", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }

    if (showQrModal) {
        QrInputDialog(
            fieldLabel = label,
            initialValue = value,
            onDismiss = { showQrModal = false },
            onTextSubmitted = { submitted ->
                onValueChange(submitted)
                onQrValueSubmitted?.invoke(submitted)
                showQrModal = false
            }
        )
    }
}

@Composable
fun QrInputDialog(
    fieldLabel: String,
    initialValue: String,
    onDismiss: () -> Unit,
    onTextSubmitted: (String) -> Unit
) {
    val palette = LocalFloxPalette.current
    var qrUrl by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val closeFocus = remember { FocusRequester() }

    val server = remember(fieldLabel) {
        LanQrInputServer(
            fieldTitle = fieldLabel,
            initialValue = initialValue,
            onTextSubmitted = { text -> onTextSubmitted(text) }
        )
    }

    val disposedFlag = remember(server) { java.util.concurrent.atomic.AtomicBoolean(false) }

    LaunchedEffect(server) {
        val ips = withContext(Dispatchers.IO) { server.start() }
        if (disposedFlag.get()) {
            withContext(Dispatchers.IO) { server.stop() }
            return@LaunchedEffect
        }
        val firstIp = ips.firstOrNull()
        if (firstIp != null) {
            qrUrl = server.buildInputUrl(firstIp)
        } else {
            errorMsg = "无法启动局域网扫码输入服务，请检查电视 Wi-Fi / 有线网络连接"
        }
    }

    DisposableEffect(server) {
        onDispose {
            disposedFlag.set(true)
            server.stop()
        }
    }

    LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
                .background(palette.surface)
                .border(1.dp, palette.borderSubtle, RoundedCornerShape(FloxTokens.RadiusLarge))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("手机扫码输入 · $fieldLabel", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
            val bitmap = remember(qrUrl) { qrUrl?.let { generateQrCodeBitmap(it, 360) } }
            if (bitmap != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White)
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "扫码输入二维码",
                        modifier = Modifier.size(196.dp)
                    )
                }
                Text(qrUrl.orEmpty(), style = MaterialTheme.typography.labelLarge, color = LocalFloxPalette.current.textPrimary)
                Text(
                    "手机连接同一局域网后扫码，提交即自动回填到电视输入框",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary
                )
            } else {
                Text(
                    errorMsg ?: "正在启动局域网输入服务...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (errorMsg != null) FloxColors.ErrorRed else palette.textSecondary
                )
            }
            FloxButton(
                text = "关闭",
                onClick = onDismiss,
                modifier = Modifier.focusRequester(closeFocus)
            )
        }
    }
}

@Composable
fun LiveClockText(modifier: Modifier = Modifier) {
    val palette = LocalFloxPalette.current
    var timeText by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            timeText = fmt.format(Date())
            delay(15_000L)
        }
    }
    Text(
        text = timeText,
        style = MaterialTheme.typography.titleMedium,
        color = palette.textPrimary,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
    )
}

/**
 * Adaptive Dark / Light Backdrop Layer.
 * In Light Mode, uses palette.background (#F2F2F7) for the outer canvas and soft light scrims,
 * completely eliminating the dark outer border seen in v0.5.1.
 */
@Composable
fun BackdropLayer(
    backdropUrl: String?,
    modifier: Modifier = Modifier
) {
    val lowRam = LocalLowRamMode.current
    val palette = LocalFloxPalette.current
    var debouncedUrl by remember { mutableStateOf(backdropUrl) }
    LaunchedEffect(backdropUrl) {
        delay(if (lowRam) 180L else 120L)
        debouncedUrl = backdropUrl
    }

    Box(modifier = modifier.fillMaxSize().background(palette.background)) {
        if (palette.isDark) {
            if (lowRam) {
                if (!debouncedUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = debouncedUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                Crossfade(
                    targetState = debouncedUrl,
                    animationSpec = tween(durationMillis = FloxTokens.MotionBackdropMs),
                    label = "backdrop_fade"
                ) { url ->
                    if (!url.isNullOrBlank()) {
                        SubcomposeAsyncImage(
                            model = url,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to palette.background.copy(alpha = 0.96f),
                            0.36f to palette.background.copy(alpha = 0.74f),
                            0.68f to palette.background.copy(alpha = 0.28f),
                            1.0f to palette.background.copy(alpha = 0.14f)
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to palette.background.copy(alpha = 0.42f),
                            0.42f to palette.background.copy(alpha = 0.36f),
                            0.78f to palette.background.copy(alpha = 0.92f),
                            1.0f to palette.background
                        )
                    )
            )
        } else {
            // v0.5.15: light mode also shows backdrop art under a strong light scrim
            // (previously backdropUrl was ignored entirely in light mode).
            if (!debouncedUrl.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = debouncedUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to palette.background.copy(alpha = 0.88f),
                            0.6f to palette.background.copy(alpha = 0.94f),
                            1.0f to palette.backgroundDeep.copy(alpha = 0.98f)
                        )
                    )
            )
        }
    }
}

/**
 * Cinematic Hero Carousel Banner with automatic advance & focus-pause.
 * Always displays full item.displayTitle (e.g. "海贼王 · 第1224集", never bare "第1224集").
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun HeroCarouselBanner(
    items: List<MediaItem>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onPlayClick: (MediaItem) -> Unit,
    onDetailClick: (MediaItem) -> Unit,
    autoAdvanceSec: Int = 7,
    primaryButtonFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val accent = LocalAccentColor.current
    val palette = LocalFloxPalette.current
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val item = items[safeIndex]
    val bannerShape = RoundedCornerShape(FloxTokens.RadiusLarge)
    var heroHasFocus by remember { mutableStateOf(false) }

    LaunchedEffect(items.size, safeIndex, heroHasFocus, autoAdvanceSec) {
        if (items.size > 1 && autoAdvanceSec > 0 && !heroHasFocus) {
            delay(autoAdvanceSec * 1000L)
            onSelectIndex((safeIndex + 1) % items.size)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(if (isPhoneLayout()) 208.dp else 332.dp)
            .clip(bannerShape)
            .background(if (palette.isDark) palette.surface else Color(0xFF1A1F2B))
            .border(if (heroHasFocus) 3.dp else 1.dp, if (heroHasFocus) Color.White else palette.borderSubtle, bannerShape)
            .onFocusChanged { heroHasFocus = it.hasFocus }
            .focusable()
            .clickable { onDetailClick(item) }
    ) {
        val context = LocalContext.current
        val lowRam = LocalLowRamMode.current
        val artUrl = item.backdropUrl ?: item.posterUrl
        val imgModel = remember(artUrl, lowRam) {
            artUrl?.takeIf { it.isNotBlank() }?.let { u ->
                ImageRequest.Builder(context)
                    .data(u)
                    .size(1920, 1080)
                    .crossfade(if (lowRam) 0 else 220)
                    .build()
            }
        }
        if (imgModel != null) {
            SubcomposeAsyncImage(
                model = imgModel,
                contentDescription = item.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        // Gentle bottom-only scrim so HD Backdrop art shines clearly while white title stays crisp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.52f to Color(0x28000000),
                        0.82f to Color(0xB8000000),
                        1.0f to Color(0xDE000000)
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (isPhoneLayout()) 16.dp else 36.dp, vertical = if (isPhoneLayout()) 14.dp else 24.dp),
            verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = item.displayTitle,
                style = MaterialTheme.typography.displaySmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun extractTechTags(item: MediaItem): List<String> {
    val vs = item.mediaSources.firstOrNull()?.videoStream ?: return emptyList()
    val tags = mutableListOf<String>()
    if (vs.width >= 3800) tags.add("4K")
    else if (vs.width >= 1900) tags.add("1080P")
    when (vs.hdrLabel) {
        "Dolby Vision" -> tags.add("DV")
        "HDR10+" -> tags.add("HDR10+")
        "HDR10" -> tags.add("HDR")
        "HLG" -> tags.add("HLG")
    }
    return tags
}

/**
 * 2:3 Poster Card with adaptive Dark/Light caption colors and crisp focus ring.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    onLongClick: ((MediaItem) -> Unit)? = null,
    onFocused: (MediaItem) -> Unit = {},
    cardWidth: Dp = 156.dp,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    val accent = LocalAccentColor.current
    val lowRam = LocalLowRamMode.current
    val uiScale = LocalUiScale.current
    val palette = LocalFloxPalette.current
    val context = LocalContext.current
    val scaledWidth = if (isPhoneLayout()) 104.dp else cardWidth * uiScale
    var focused by remember { mutableStateOf(false) }
    val techTags = remember(item.id, item.mediaSources) { extractTechTags(item) }
    val cardShape = RoundedCornerShape(FloxTokens.RadiusMedium)
    val posterReq = remember(item.posterUrl, lowRam) {
        item.posterUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(320, 480)
                .crossfade(if (lowRam) 0 else 120)
                .build()
        }
    }

    Column(modifier = modifier.width(scaledWidth).zIndex(if (focused) 4f else 0f)) {
        FloxClickableSurface(
            onClick = onClick,
            onLongClick = onLongClick?.let { cb -> { cb(item) } },
            shape = cardShape,
            containerColor = palette.surfaceElevated,
            focusedContainerColor = palette.surfaceElevated,
            borderColor = palette.borderSubtle,
            focusedBorderColor = if (palette.isDark) Color.White else Color(0xFF111318),
            focusedBorderWidth = 3.5.dp,
            focusedScale = 1.06f,
            onFocusedChanged = { isFocused ->
                focused = isFocused
                if (isFocused) onFocused(item)
            },
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3.21f)
                .let { m -> if (focusRequester != null) m.focusRequester(focusRequester) else m }
        ) {
            if (posterReq != null) {
                SubcomposeAsyncImage(
                    model = posterReq,
                    contentDescription = item.displayTitle,
                    contentScale = ContentScale.Crop,
                    loading = { PosterPlaceholder(item.displayTitle) },
                    error = { PosterPlaceholder(item.displayTitle) },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                PosterPlaceholder(item.displayTitle)
            }

            if (item.progressFraction > 0.01f && !item.played) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                            )
                        )
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item.rating?.takeIf { it > 0f }?.let { score ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.Black.copy(alpha = 0.74f))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "★ %.1f".format(score),
                            color = FloxColors.RatingGold,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                if (techTags.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        techTags.take(2).forEach { tag ->
                            val tagColor = when (tag) {
                                "4K" -> FloxColors.Badge4K
                                "DV" -> FloxColors.BadgeDv
                                else -> FloxColors.BadgeHdr
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.Black.copy(alpha = 0.76f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(tag, color = tagColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (item.isFavorite) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFE11D48)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Favorite,
                            contentDescription = "已收藏",
                            tint = Color.White,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
                if (item.played) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(FloxColors.WatchedGreen),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "已看",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }

            if (item.progressFraction > 0.01f && !item.played) {
                LinearProgressIndicator(
                    progress = { item.progressFraction },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp),
                    color = palette.textPrimary,
                    trackColor = Color.Black.copy(alpha = 0.55f)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = item.displayTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (focused) palette.textPrimary else palette.textPrimary.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val sub = when {
            item.remainingMinutes > 0 && item.progressFraction > 0.01f && !item.played ->
                "剩余 ${item.remainingMinutes} 分钟"
            !item.subtitle.isNullOrBlank() -> item.subtitle
            item.year != null -> "${item.year}"
            else -> null
        }
        if (!sub.isNullOrBlank()) {
            Text(
                text = sub,
                style = MaterialTheme.typography.labelMedium,
                color = if (focused) palette.textSecondary else palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MediaActionDialog(
    item: MediaItem,
    onDismiss: () -> Unit,
    onOpenDetails: () -> Unit,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayed: () -> Unit
) {
    val palette = LocalFloxPalette.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(400.dp)
                .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
                .background(palette.surface)
                .border(1.dp, palette.borderSubtle, RoundedCornerShape(FloxTokens.RadiusLarge))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = item.displayTitle,
                style = MaterialTheme.typography.titleLarge,
                color = palette.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            FloxButton(
                text = "查看详情",
                primary = true,
                onClick = { onDismiss(); onOpenDetails() },
                modifier = Modifier.fillMaxWidth().focusRequester(firstFocus)
            )
            FloxButton(
                text = if (item.progressFraction > 0.01f && !item.played) "继续播放" else "立即播放",
                onClick = { onDismiss(); onPlay() },
                modifier = Modifier.fillMaxWidth()
            )
            FloxButton(
                text = if (item.isFavorite) "取消收藏" else "加入收藏",
                onClick = { onDismiss(); onToggleFavorite() },
                modifier = Modifier.fillMaxWidth()
            )
            FloxButton(
                text = if (item.played) "标记为未看" else "标记为已看",
                onClick = { onDismiss(); onTogglePlayed() },
                modifier = Modifier.fillMaxWidth()
            )
            FloxButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun PosterPlaceholder(title: String) {
    val accent = LocalAccentColor.current
    val palette = LocalFloxPalette.current
    val initial = title.firstOrNull()?.uppercaseChar()?.toString() ?: "F"
    val bgColors = if (palette.isDark) {
        listOf(Color(0xFF1F2533), Color(0xFF121620), accent.copy(alpha = 0.18f))
    } else {
        listOf(Color(0xFFE4E7F0), Color(0xFFD9DEE9), accent.copy(alpha = 0.14f))
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(bgColors)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Theaters,
                contentDescription = null,
                tint = palette.textMuted,
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = initial,
                color = palette.textPrimary.copy(alpha = 0.85f),
                fontFamily = FloxFontFamily,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = title,
                color = palette.textMuted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterRow(
    title: String,
    items: List<MediaItem>,
    onItemClick: (MediaItem) -> Unit,
    onItemLongClick: ((MediaItem) -> Unit)? = null,
    onItemFocused: (MediaItem) -> Unit = {},
    restoreFocusItemId: String? = null,
    onFocusRestored: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalFloxPalette.current
    var lastFocusedIndex by rememberSaveable(title) { mutableIntStateOf(0) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = lastFocusedIndex)
    val restoreReq = remember(title, restoreFocusItemId) { FocusRequester() }
    val restoreIdx = remember(items, restoreFocusItemId) {
        if (restoreFocusItemId.isNullOrBlank()) -1 else items.indexOfFirst { it.id == restoreFocusItemId }
    }

    var restoreLanded by remember(title, restoreFocusItemId) { mutableStateOf(false) }
    LaunchedEffect(restoreFocusItemId, restoreIdx) {
        if (restoreIdx >= 0) {
            runCatching { listState.scrollToItem(restoreIdx) }
            for (attempt in 0 until 8) {
                delay(if (attempt == 0) 35L else 45L)
                runCatching { restoreReq.requestFocus() }
                delay(20L)
                if (restoreLanded) break
            }
            onFocusRestored()
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = palette.textPrimary
            )
        }
        ProvideHorizontalTvScroll {
            LazyRow(
                state = listState,
                // MITNC-1.0 v0.5.16: Flow 量测横向间距约 12dp
                horizontalArrangement = Arrangement.spacedBy(if (isPhoneLayout()) 10.dp else 12.dp),
                contentPadding = PaddingValues(vertical = if (isPhoneLayout()) 6.dp else 18.dp, horizontal = if (isPhoneLayout()) 2.dp else 14.dp)
            ) {
                itemsIndexed(items, key = { _, it -> "${title}_${it.id}" }) { index, item ->
                    PosterCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongClick = onItemLongClick,
                        focusRequester = if (index == restoreIdx) restoreReq else null,
                        onFocused = {
                            lastFocusedIndex = index
                            onItemFocused(it)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun SkeletonRow(title: String, count: Int = 6) {
    val lowRam = LocalLowRamMode.current
    val palette = LocalFloxPalette.current
    val alpha = if (lowRam) {
        0.55f
    } else {
        val inf = rememberInfiniteTransition(label = "skeleton")
        val anim by inf.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.70f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "skeleton_alpha"
        )
        anim
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = palette.textPrimary,
            modifier = Modifier.padding(bottom = 10.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            repeat(count) {
                Column(modifier = Modifier.width(if (isPhoneLayout()) 104.dp else 156.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3.21f)
                            .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
                            .background(palette.surfaceElevated.copy(alpha = alpha))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(palette.surfaceElevated.copy(alpha = alpha * 0.8f))
                    )
                }
            }
        }
    }
}

@Composable
fun ErrorRetryView(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalFloxPalette.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
            .background(palette.surface.copy(alpha = 0.94f))
            .border(1.dp, FloxColors.ErrorRed.copy(alpha = 0.35f), RoundedCornerShape(FloxTokens.RadiusLarge))
            .padding(vertical = 26.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = FloxColors.ErrorRed,
            modifier = Modifier.size(32.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(text = message, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
        Spacer(Modifier.height(16.dp))
        FloxButton(
            text = "重新加载",
            primary = true,
            onClick = onRetry,
            modifier = Modifier.focusRequester(requester)
        )
    }
}

@Composable
fun EmptyStateView(message: String, modifier: Modifier = Modifier) {
    val palette = LocalFloxPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
            .background(palette.surface.copy(alpha = 0.85f))
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(FloxTokens.RadiusLarge))
            .padding(vertical = 32.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Movie,
            contentDescription = null,
            tint = palette.textMuted,
            modifier = Modifier.size(30.dp)
        )
        Text(text = message, style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
    }
}

/**
 * SenPlayer-style 16:9 landscape Continue Watching card with progress bar, watched/total time,
 * and full displayTitle (seriesName · episodeTitle).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ContinueWatchingLandscapeCard(
    item: MediaItem,
    onClick: () -> Unit,
    onLongClick: ((MediaItem) -> Unit)? = null,
    onFocused: ((MediaItem) -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    val accent = LocalAccentColor.current
    val lowRam = LocalLowRamMode.current
    val palette = LocalFloxPalette.current
    val context = LocalContext.current
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val stillUrl = item.backdropUrl ?: item.posterUrl
    val imgReq = remember(stillUrl, lowRam) {
        stillUrl?.takeIf { it.isNotBlank() }?.let { u ->
            ImageRequest.Builder(context)
                .data(u)
                .size(440, 248)
                .crossfade(if (lowRam) 0 else 160)
                .build()
        }
    }
    val progress = if (item.runtimeMs > 0L) {
        (item.playbackPositionMs.toFloat() / item.runtimeMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    fun fmtMinSec(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val sec = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    Column(
        modifier = modifier.width(if (isPhoneLayout()) 224.dp else 276.dp).zIndex(if (isFocused) 2f else 0f),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        TvSurface(
            onClick = onClick,
            onLongClick = onLongClick?.let { cb -> { cb(item) } },
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isPhoneLayout()) 126.dp else 154.dp)
                .let { m -> if (focusRequester != null) m.focusRequester(focusRequester) else m }
                .onFocusChanged { st ->
                    isFocused = st.isFocused
                    if (st.isFocused) onFocused?.invoke(item)
                },
            shape = ClickableSurfaceDefaults.shape(shape = shape, focusedShape = shape, pressedShape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = palette.surface,
                contentColor = palette.textPrimary,
                focusedContainerColor = palette.surfaceElevated,
                focusedContentColor = palette.textPrimary
            ),
            scale = ClickableSurfaceDefaults.scale(
                scale = 1f,
                focusedScale = 1.06f,
                pressedScale = 0.98f
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, palette.borderSubtle), shape = shape),
                focusedBorder = Border(
                    BorderStroke(4.dp, if (palette.isDark) Color.White else Color(0xFF111318)),
                    shape = shape
                )
            )
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (imgReq != null) {
                    SubcomposeAsyncImage(
                        model = imgReq,
                        contentDescription = item.displayTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    PosterPlaceholder(title = item.displayTitle)
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.45f to Color.Transparent,
                                1.0f to Color(0xCC000000)
                            )
                        )
                )
                if (item.runtimeMs > 0L) {
                    Text(
                        text = "${fmtMinSec(item.playbackPositionMs)} / ${fmtMinSec(item.runtimeMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 10.dp, bottom = 10.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xB3000000))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.White.copy(alpha = 0.22f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(4.dp)
                            .background(accent)
                    )
                }
            }
        }
        Text(
            text = item.displayTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (isFocused) palette.textPrimary else palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
