package com.flox.tv.feature.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.flox.tv.core.auth.AuthRepository
import com.flox.tv.core.auth.AuthResult
import com.flox.tv.core.auth.LanQrSetupServer
import com.flox.tv.core.ui.CinemaBackground
import com.flox.tv.core.ui.FloxButton
import com.flox.tv.core.ui.FloxChip
import com.flox.tv.core.ui.FloxColors
import com.flox.tv.core.ui.FloxTextFieldWithQr
import com.flox.tv.core.ui.FloxTokens
import com.flox.tv.core.ui.LocalAccentColor
import com.flox.tv.core.ui.LocalFloxPalette
import com.flox.tv.core.ui.OverscanBox
import com.flox.tv.core.ui.ProvideStableFormScroll
import com.flox.tv.core.ui.generateQrCodeBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LoginScreen(
    authRepository: AuthRepository,
    overscanPercent: Int,
    canGoBack: Boolean = false,
    onBack: () -> Unit = {},
    onLoginSuccess: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("qr") } // "qr" or "manual"

    // Manual mode state
    var serverAddress by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // QR mode state
    var lanIps by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedIpIndex by remember { mutableIntStateOf(0) }
    var setupUrl by remember { mutableStateOf<String?>(null) }
    var qrStatusMessage by remember { mutableStateOf<String?>(null) }

    val qrServer = remember {
        LanQrSetupServer(
            authRepository = authRepository,
            onStatusChanged = { msg -> qrStatusMessage = msg },
            onLoginSucceeded = { onLoginSuccess() }
        )
    }

    LaunchedEffect(mode) {
        if (mode == "qr") {
            qrStatusMessage = null
            val ips = withContext(Dispatchers.IO) { qrServer.start() }
            lanIps = ips
            selectedIpIndex = 0
            setupUrl = ips.firstOrNull()?.let { qrServer.buildSetupUrl(it) }
        } else {
            withContext(Dispatchers.IO) { qrServer.stop() }
        }
    }

    DisposableEffect(Unit) {
        onDispose { qrServer.stop() }
    }

    val shortcuts = listOf("http://", "https://", "192.168.", ":8096", ":8920")

    CinemaBackground {
        OverscanBox(overscanPercent = overscanPercent) {
            ProvideStableFormScroll {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 800.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
                        .background(FloxColors.SurfaceGlassStrong)
                        .border(1.dp, FloxColors.BorderSubtle, RoundedCornerShape(FloxTokens.RadiusLarge))
                        .padding(32.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Flox · 添加 Emby 服务器",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        if (canGoBack) {
                            FloxChip(text = "返回", onClick = onBack)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FloxChip(
                            text = "扫码添加（推荐）",
                            selected = mode == "qr",
                            onClick = { mode = "qr" }
                        )
                        FloxChip(
                            text = "手动添加（支持单项扫码输入）",
                            selected = mode == "manual",
                            onClick = { mode = "manual" }
                        )
                    }

                    if (mode == "qr") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val qrBitmap = remember(setupUrl) {
                                setupUrl?.let { generateQrCodeBitmap(it, 360) }
                            }
                            Box(
                                modifier = Modifier
                                    .size(220.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White)
                                    .padding(12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (qrBitmap != null) {
                                    Image(
                                        bitmap = qrBitmap.asImageBitmap(),
                                        contentDescription = "扫码配置二维码",
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text(
                                        text = "未检测到局域网 IP\n请切换手动添加",
                                        color = Color.Black,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "手机扫码一键登录",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = LocalFloxPalette.current.textPrimary
                                )
                                Text(
                                    text = "1. 确保手机与电视在同一局域网 Wi-Fi 下。\n2. 用手机浏览器或微信扫一扫左侧二维码。\n3. 填入 Emby 地址、用户名和密码并提交，电视将自动登录进入首页。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = FloxColors.TextSecondary
                                )
                                setupUrl?.let { url ->
                                    Text(
                                        text = "配置地址：$url",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = FloxColors.TextPrimary
                                    )
                                }
                                if (!qrStatusMessage.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(FloxColors.SurfaceElevated)
                                            .border(1.dp, LocalAccentColor.current.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = qrStatusMessage!!,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (qrStatusMessage!!.contains("失败") || qrStatusMessage!!.contains("异常")) {
                                                FloxColors.ErrorRed
                                            } else {
                                                FloxColors.RatingGold
                                            }
                                        )
                                    }
                                }
                                if (lanIps.size > 1) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        lanIps.forEachIndexed { idx, ip ->
                                            FloxChip(
                                                text = "网卡 $ip",
                                                selected = idx == selectedIpIndex,
                                                onClick = {
                                                    selectedIpIndex = idx
                                                    setupUrl = qrServer.buildSetupUrl(ip)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        FloxTextFieldWithQr(
                            value = serverAddress,
                            onValueChange = { serverAddress = it; errorMessage = null },
                            label = "服务器地址",
                            placeholder = "如 192.168.1.10:8096 或 https://emby.example.com"
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            shortcuts.forEach { chip ->
                                FloxChip(
                                    text = chip,
                                    onClick = {
                                        serverAddress = when {
                                            chip.startsWith("http") -> chip + serverAddress.removePrefix("http://").removePrefix("https://")
                                            chip.startsWith(":") -> serverAddress.trimEnd('/') + chip
                                            else -> serverAddress + chip
                                        }
                                    }
                                )
                            }
                        }

                        FloxTextFieldWithQr(
                            value = username,
                            onValueChange = { username = it; errorMessage = null },
                            label = "用户名"
                        )

                        FloxTextFieldWithQr(
                            value = password,
                            onValueChange = { password = it; errorMessage = null },
                            label = "密码（无密码可留空）",
                            visualTransformation = PasswordVisualTransformation()
                        )

                        if (!errorMessage.isNullOrBlank()) {
                            Text(
                                text = errorMessage!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = FloxColors.ErrorRed
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            FloxButton(
                                text = if (isLoading) "正在探测并登录…" else "连接并登录",
                                primary = true,
                                enabled = !isLoading && serverAddress.isNotBlank() && username.isNotBlank(),
                                onClick = {
                                    isLoading = true
                                    errorMessage = null
                                    scope.launch {
                                        when (val res = authRepository.loginManual(serverAddress, username, password)) {
                                            is AuthResult.Success -> {
                                                isLoading = false
                                                onLoginSuccess()
                                            }
                                            is AuthResult.Failure -> {
                                                isLoading = false
                                                errorMessage = res.message
                                            }
                                        }
                                    }
                                }
                            )
                            if (isLoading) {
                                CircularProgressIndicator(
                                    color = LocalFloxPalette.current.textPrimary,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.height(26.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
