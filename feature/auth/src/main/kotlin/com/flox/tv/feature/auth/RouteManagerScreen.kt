package com.flox.tv.feature.auth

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.flox.tv.core.auth.AuthRepository
import com.flox.tv.core.ui.FloxButton
import com.flox.tv.core.ui.FloxChip
import com.flox.tv.core.ui.CinemaBackground
import com.flox.tv.core.ui.FloxColors
import com.flox.tv.core.ui.LocalFloxPalette
import com.flox.tv.core.ui.LocalAccentColor
import com.flox.tv.core.ui.OverscanBox
import kotlinx.coroutines.launch

@Composable
fun RouteManagerScreen(
    authRepository: AuthRepository,
    overscanPercent: Int,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val session by authRepository.session.collectAsState()
    val accountId = session?.accountId.orEmpty()
    val routes by remember(accountId) {
        authRepository.observeRoutes(accountId)
    }.collectAsState(initial = emptyList())

    var isTesting by remember { mutableStateOf(false) }
    var newLabel by remember { mutableStateOf("") }
    var newAddress by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    CinemaBackground {
        OverscanBox(overscanPercent = overscanPercent) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        FloxButton(text = "返回", onClick = onBack)
                        Text("多线路管理与测速", style = MaterialTheme.typography.headlineMedium)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (isTesting) {
                            CircularProgressIndicator(color = LocalAccentColor.current, strokeWidth = 3.dp, modifier = Modifier.height(24.dp))
                        }
                        FloxButton(
                            text = "全部测速",
                            enabled = !isTesting && accountId.isNotBlank(),
                            onClick = {
                                isTesting = true
                                statusMessage = "正在并发测速全部线路…"
                                scope.launch {
                                    try {
                                        val results = authRepository.testAllRoutes(accountId, autoSelectFastest = false)
                                        val okCount = results.count { it.lastAvailable }
                                        statusMessage = if (okCount > 0) "测速完成：$okCount/${results.size} 条可用，已按延迟排序"
                                        else "测速完成：全部线路不可达"
                                    } catch (e: Exception) {
                                        statusMessage = "测速失败：${e.message}"
                                    } finally {
                                        isTesting = false
                                    }
                                }
                            }
                        )
                        FloxButton(
                            text = "自动选最快",
                            primary = true,
                            enabled = !isTesting && accountId.isNotBlank(),
                            onClick = {
                                isTesting = true
                                statusMessage = "正在测速并切换至最快线路…"
                                scope.launch {
                                    try {
                                        val results = authRepository.testAllRoutes(accountId, autoSelectFastest = true)
                                        val fastest = results.filter { it.lastAvailable && it.lastLatencyMs > 0 }
                                            .minByOrNull { it.lastLatencyMs }
                                        statusMessage = if (fastest != null) "已切换至最快线路「${fastest.label}」（${fastest.lastLatencyMs}ms）"
                                        else "全部线路不可达，未切换"
                                    } catch (e: Exception) {
                                        statusMessage = "测速失败：${e.message}"
                                    } finally {
                                        isTesting = false
                                    }
                                }
                            }
                        )
                    }
                }

                Text(
                    text = "同一账号可配置多条访问线路（如局域网直连、公网域名、中转反代）。当前线路不可达时将自动故障切换，且不丢失登录状态。",
                    style = MaterialTheme.typography.bodyMedium
                )

                statusMessage?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.labelMedium, color = LocalFloxPalette.current.textPrimary)
                }

                // Route list
                routes.forEach { route ->
                    val latencyText = when {
                        !route.lastAvailable -> "不可达"
                        route.lastLatencyMs > 0 -> "${route.lastLatencyMs} ms"
                        else -> "未测速"
                    }
                    val latencyColor = when {
                        !route.lastAvailable -> FloxColors.ErrorRed
                        route.lastLatencyMs in 1..150 -> FloxColors.WatchedGreen
                        route.lastLatencyMs > 150 -> FloxColors.RatingGold
                        else -> LocalFloxPalette.current.textMuted
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(FloxColors.Surface)
                            .border(
                                width = if (route.isSelected) 2.dp else 1.dp,
                                color = if (route.isSelected) LocalAccentColor.current else Color.White.copy(alpha = 0.1f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .padding(18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(route.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                if (route.isSelected) {
                                    Text("当前使用", style = MaterialTheme.typography.labelMedium, color = LocalFloxPalette.current.textPrimary)
                                }
                                Text(latencyText, style = MaterialTheme.typography.labelMedium, color = latencyColor)
                            }
                            Text(route.baseUrl, style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (!route.isSelected) {
                                FloxChip(
                                    text = "切换此线路",
                                    onClick = {
                                        scope.launch {
                                            val switched = runCatching {
                                                authRepository.selectRoute(accountId, route.id)
                                            }.getOrNull()
                                            statusMessage = if (switched != null) "已切换至「${route.label}」"
                                            else "切换被拒：线路不可达或服务器身份不符，未切换"
                                        }
                                    }
                                )
                            }
                            if (routes.size > 1) {
                                FloxChip(
                                    text = "删除",
                                    onClick = {
                                        scope.launch {
                                            authRepository.deleteRoute(accountId, route.id)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                // Add new route form
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(FloxColors.Surface)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("添加备用线路", style = MaterialTheme.typography.titleLarge)
                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LocalAccentColor.current,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                        focusedTextColor = LocalFloxPalette.current.textPrimary,
                        unfocusedTextColor = LocalFloxPalette.current.textPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = newLabel,
                            onValueChange = { newLabel = it },
                            label = { Text("线路名称（例：公网反代）") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.weight(0.35f)
                        )
                        OutlinedTextField(
                            value = newAddress,
                            onValueChange = { newAddress = it },
                            label = { Text("线路地址（例：https://emby2.example.com:8920）") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.weight(0.65f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("http://", "https://", ":8096", ":8920").forEach { chip ->
                            FloxChip(
                                text = chip,
                                onClick = {
                                    newAddress = if (chip.startsWith(":")) newAddress.trimEnd('/') + chip else chip + newAddress.removePrefix("http://").removePrefix("https://")
                                }
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        FloxButton(
                            text = "添加并探测",
                            primary = true,
                            enabled = newAddress.isNotBlank() && accountId.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    statusMessage = "正在探测新线路…"
                                    authRepository.addRoute(accountId, newLabel, newAddress).fold(
                                        onSuccess = { added ->
                                            newLabel = ""
                                            newAddress = ""
                                            statusMessage = if (added.lastAvailable) {
                                                "已添加「${added.label}」（延迟 ${added.lastLatencyMs}ms）"
                                            } else {
                                                "已添加「${added.label}」（当前暂不可达，已保存为备用）"
                                            }
                                        },
                                        onFailure = { statusMessage = "添加失败：${it.message}" }
                                    )
                                }
                            }
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
