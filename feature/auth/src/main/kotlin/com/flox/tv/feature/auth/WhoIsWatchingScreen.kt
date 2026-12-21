package com.flox.tv.feature.auth

import androidx.activity.compose.BackHandler

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flox.tv.core.auth.AccountEntity
import com.flox.tv.core.auth.AuthRepository
import com.flox.tv.core.ui.AvatarBadge
import com.flox.tv.core.ui.CinemaBackground
import com.flox.tv.core.ui.FloxButton
import com.flox.tv.core.ui.FloxChip
import com.flox.tv.core.ui.FloxClickableSurface
import com.flox.tv.core.ui.FloxColors
import com.flox.tv.core.ui.FloxTokens
import com.flox.tv.core.ui.LocalAccentColor
import com.flox.tv.core.ui.LocalFloxPalette
import com.flox.tv.core.ui.OverscanBox
import com.flox.tv.core.ui.ProvideVerticalTvScroll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun WhoIsWatchingScreen(
    authRepository: AuthRepository,
    overscanPercent: Int,
    onAccountSelected: () -> Unit,
    onAddAccount: () -> Unit,
    onEditAppearance: (AccountEntity) -> Unit,
    onBack: (() -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val accounts by authRepository.accounts.collectAsState(initial = emptyList())
    var pendingDelete by remember { mutableStateOf<AccountEntity?>(null) }
    val initialFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(60L)
        runCatching { initialFocus.requestFocus() }
    }

    CinemaBackground {
        OverscanBox(overscanPercent = overscanPercent) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (onBack != null) {
                            FloxButton(text = "返回", onClick = onBack)
                        }
                        Text("谁在看？", style = MaterialTheme.typography.displaySmall)
                    }
                    FloxButton(
                        text = "+ 添加服务器/账号",
                        primary = true,
                        onClick = onAddAccount,
                        modifier = Modifier.focusRequester(initialFocus)
                    )
                }

                Spacer(Modifier.height(24.dp))

                if (accounts.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text("尚未添加任何 Emby 账号", style = MaterialTheme.typography.titleLarge)
                            FloxButton(text = "立即添加", primary = true, onClick = onAddAccount)
                        }
                    }
                } else {
                    ProvideVerticalTvScroll {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                            contentPadding = PaddingValues(8.dp)
                        ) {
                            items(accounts, key = { it.id }) { account ->
                                AccountCard(
                                    account = account,
                                    onSelect = {
                                        scope.launch {
                                            authRepository.switchAccount(account.id)
                                            onAccountSelected()
                                        }
                                    },
                                    onEdit = { onEditAppearance(account) },
                                    onDelete = { pendingDelete = account }
                                )
                            }
                        }
                    }
                }
            }
        }

        BackHandler(enabled = pendingDelete != null) {
            pendingDelete = null
        }
        pendingDelete?.let { target ->
            val cancelFocus = remember { FocusRequester() }
            LaunchedEffect(target.id) { runCatching { cancelFocus.requestFocus() } }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .width(420.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(FloxColors.Surface)
                        .border(1.dp, FloxColors.BorderSubtle, RoundedCornerShape(16.dp))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("确认删除账号？", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "将删除「${target.displayName}」（${target.serverName}）及其关联线路与本地登录凭据。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FloxButton(
                            text = "确认删除",
                            primary = true,
                            onClick = {
                                scope.launch {
                                    authRepository.deleteAccount(target.id)
                                    pendingDelete = null
                                }
                            },
                        )
                        FloxButton(
                            text = "取消",
                            onClick = { pendingDelete = null },
                            modifier = Modifier.focusRequester(cancelFocus)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountCard(
    account: AccountEntity,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val accent = FloxColors.parseAccent(account.accentHex)

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
            .background(FloxColors.Surface)
            .border(
                width = if (focused) 2.5.dp else if (account.isActive) 2.dp else 1.dp,
                color = when {
                    focused -> Color.White
                    account.isActive -> accent
                    else -> FloxColors.BorderSubtle
                },
                shape = RoundedCornerShape(FloxTokens.RadiusLarge)
            )
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FloxClickableSurface(
            onClick = onSelect,
            shape = CircleShape,
            containerColor = Color.Transparent,
            focusedContainerColor = Color.White.copy(alpha = 0.14f),
            borderColor = Color.Transparent,
            focusedBorderColor = Color.White,
            focusedScale = 1.06f,
            onFocusedChanged = { focused = it }
        ) {
            Box(modifier = Modifier.padding(4.dp)) {
                AvatarBadge(avatarKey = account.avatarKey, size = 76.dp)
            }
        }
        Text(
            text = account.displayName,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = account.serverName,
            style = MaterialTheme.typography.labelMedium,
            color = LocalFloxPalette.current.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FloxChip(text = "进入", selected = account.isActive, onClick = onSelect)
            FloxChip(text = "外观", onClick = onEdit)
            FloxChip(text = "删除", onClick = onDelete)
        }
    }
}

@Composable
fun AccountAppearanceScreen(
    authRepository: AuthRepository,
    accountId: String,
    overscanPercent: Int,
    onSaved: () -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val accounts by authRepository.accounts.collectAsState(initial = emptyList())
    val account = accounts.firstOrNull { it.id == accountId }

    var displayName by remember(account?.id) { mutableStateOf(account?.displayName.orEmpty()) }
    var avatarKey by remember(account?.id) { mutableStateOf(account?.avatarKey ?: "avatar_01") }
    var accentHex by remember(account?.id) { mutableStateOf(account?.accentHex ?: "#3B82F6") }

    CinemaBackground {
        OverscanBox(overscanPercent = overscanPercent) {
            ProvideVerticalTvScroll {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        FloxButton(text = "返回", onClick = onBack)
                        Text("账号外观与主题色", style = MaterialTheme.typography.headlineMedium)
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(FloxColors.Surface)
                            .padding(20.dp)
                    ) {
                        AvatarBadge(avatarKey = avatarKey, size = 72.dp)
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it },
                            label = { Text("本机显示名称（不影响 Emby 服务器）") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = FloxColors.parseAccent(accentHex),
                                unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                                focusedTextColor = FloxColors.TextPrimary,
                                unfocusedTextColor = FloxColors.TextPrimary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("选择头像", style = MaterialTheme.typography.titleLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            FloxColors.AvatarPresets.take(6).forEach { preset ->
                                AvatarOptionTile(
                                    key = preset.key,
                                    label = preset.label,
                                    selected = avatarKey == preset.key,
                                    onClick = { avatarKey = preset.key }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            FloxColors.AvatarPresets.drop(6).forEach { preset ->
                                AvatarOptionTile(
                                    key = preset.key,
                                    label = preset.label,
                                    selected = avatarKey == preset.key,
                                    onClick = { avatarKey = preset.key }
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("选择主题强调色", style = MaterialTheme.typography.titleLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FloxColors.AccentPresets.forEach { preset ->
                                val selected = accentHex.equals(preset.hex, ignoreCase = true)
                                FloxClickableSurface(
                                    onClick = { accentHex = preset.hex },
                                    shape = RoundedCornerShape(FloxTokens.RadiusPill),
                                    containerColor = if (selected) preset.color.copy(alpha = 0.35f) else FloxColors.SurfaceElevated,
                                    focusedContainerColor = Color.White,
                                    contentColor = Color.White,
                                    focusedContentColor = FloxColors.Background,
                                    borderColor = if (selected) preset.color else FloxColors.BorderSubtle,
                                    focusedBorderColor = preset.color
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(14.dp)
                                                .clip(CircleShape)
                                                .background(preset.color)
                                        )
                                        Text(preset.name, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        FloxButton(
                            text = if (account == null) "账号不存在" else "保存外观",
                            primary = true,
                            enabled = account != null,
                            onClick = {
                                scope.launch {
                                    val ok = authRepository.updateAccountAppearance(accountId, displayName, avatarKey, accentHex)
                                    if (ok) onSaved()
                                }
                            }
                        )
                        FloxButton(text = "取消", onClick = onBack)
                    }
                }
            }
        }
    }
}

@Composable
private fun AvatarOptionTile(
    key: String,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val accent = LocalAccentColor.current
    FloxClickableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(FloxTokens.RadiusMedium),
        containerColor = if (selected) accent.copy(alpha = 0.25f) else FloxColors.Surface,
        focusedContainerColor = FloxColors.SurfaceElevated,
        borderColor = if (selected) accent else FloxColors.BorderSubtle,
        focusedBorderColor = Color.White,
        focusedScale = 1.05f
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(104.dp)
                .padding(10.dp)
        ) {
            AvatarBadge(avatarKey = key, size = 48.dp)
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
}
