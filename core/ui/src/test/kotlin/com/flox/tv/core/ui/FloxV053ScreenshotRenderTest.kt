package com.flox.tv.core.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Comment
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flox.tv.core.data.AppThemeMode
import com.flox.tv.core.data.MediaItem
import com.flox.tv.core.data.MediaType
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w1280dp-h720dp-land-xhdpi")
class FloxV053ScreenshotRenderTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val outDir = File("/working_dir/c_39636e6d5015a25a/artifacts/file_generation/ttl=63d/intermediate/v053_screenshots")

    private fun saveRootPng(filename: String) {
        outDir.mkdirs()
        composeRule.waitForIdle()
        var savedBytes = 0L
        composeRule.runOnUiThread {
            val view = composeRule.activity.window.decorView
            val w = view.width.coerceAtLeast(1280)
            val h = view.height.coerceAtLeast(720)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            view.draw(canvas)
            val file = File(outDir, filename)
            FileOutputStream(file).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            bmp.recycle()
            savedBytes = file.length()
        }
        assertTrue("Screenshot must be non-empty: $filename", savedBytes > 2000L)
    }

    @Composable
    private fun TopNavBar(active: String) {
        val palette = LocalFloxPalette.current
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(FloxTokens.RadiusPill))
                    .background(palette.surfaceOverlay)
                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(FloxTokens.RadiusPill))
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                listOf("首页", "媒体库", "播放记录", "搜索", "设置").forEach { tab ->
                    FloxChip(text = tab, selected = tab == active, largeNav = true, onClick = {})
                }
            }
        }
    }

    @Composable
    private fun SettingsL1Preview() {
        val palette = LocalFloxPalette.current
        val rows = listOf(
            Triple("外观与画面校准", Icons.Default.Palette, Color(0xFF8B5CF6)),
            Triple("播放与杜比视界", Icons.Default.PlayCircle, Color(0xFF3B82F6)),
            Triple("弹幕", Icons.Default.Comment, Color(0xFF06B6D4)),
            Triple("字幕", Icons.Default.Subtitles, Color(0xFFF59E0B)),
            Triple("缓存与备份", Icons.Default.Storage, Color(0xFF10B981)),
            Triple("外部数据源", Icons.Default.CloudDownload, Color(0xFFEC4899)),
            Triple("关于与更新", Icons.Default.Info, Color(0xFF64748B))
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
                .padding(horizontal = 44.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TopNavBar("设置")
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(20.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rows.forEach { (title, icon, tint) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceElevated)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(tint.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                            }
                            Text(title, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                        }
                        // v0.5.3: Zero right-side small-print summary text! Only clean chevron.
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.textSecondary)
                    }
                }
            }
        }
    }

    @Composable
    private fun ServersSpeedTestPreview() {
        val palette = LocalFloxPalette.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
                .padding(horizontal = 44.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            TopNavBar("媒体库")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Emby 服务器管理", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FloxButton(text = "+ 添加服务器", primary = true, onClick = {})
                    FloxButton(text = "全部线路测速", onClick = {})
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(palette.surface)
                    .border(1.5.dp, palette.borderFocus, RoundedCornerShape(20.dp))
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(11.dp).clip(CircleShape).background(FloxColors.WatchedGreen))
                            Text("主力 Emby 服", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.surfaceElevated)
                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("当前使用", style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
                            }
                        }
                        Text("用户：LivingRoom · 电影 486 部 · 剧集 128 部", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FloxButton(text = "线路测速", primary = true, onClick = {})
                        FloxButton(text = "删除", onClick = {})
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FloxChip(text = "电信直连 · 28ms", selected = true, onClick = {})
                    FloxChip(text = "联通备用 · 54ms", selected = false, onClick = {})
                    FloxChip(text = "海外中转 · 162ms", selected = false, onClick = {})
                }
            }
        }
    }

    @Composable
    private fun HomeAndHistoryPreview() {
        val palette = LocalFloxPalette.current
        val sample = MediaItem(
            id = "m1",
            title = "第 3 集：深空回响",
            seriesName = "三体",
            type = MediaType.EPISODE,
            year = 2024,
            runtimeMs = 3000_000L,
            playbackPositionMs = 1500_000L,
            seasonNumber = 1,
            episodeNumber = 3
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
                .padding(horizontal = 44.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            TopNavBar("首页")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FloxChip(text = "● 主力 Emby 服", selected = true, onClick = {})
                FloxChip(text = "备用动漫服", selected = false, onClick = {})
            }
            HeroCarouselBanner(
                items = listOf(sample),
                selectedIndex = 0,
                onSelectIndex = {},
                onPlayClick = {},
                onDetailClick = {},
                autoAdvanceSec = 0
            )
            Text("继续观看", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                ContinueWatchingLandscapeCard(item = sample, onClick = {}, onLongClick = {})
                ContinueWatchingLandscapeCard(
                    item = sample.copy(id = "m2", title = "沙丘 2", seriesName = null, type = MediaType.MOVIE),
                    onClick = {},
                    onLongClick = {}
                )
            }
        }
    }

    @Test
    fun renderSettingsL1Dark() {
        composeRule.setContent { FloxTheme(themeMode = AppThemeMode.DARK) { SettingsL1Preview() } }
        saveRootPng("v053_settings_l1_dark.png")
    }

    @Test
    fun renderSettingsL1Light() {
        composeRule.setContent { FloxTheme(themeMode = AppThemeMode.LIGHT) { SettingsL1Preview() } }
        saveRootPng("v053_settings_l1_light.png")
    }

    @Test
    fun renderServersSpeedTestDark() {
        composeRule.setContent { FloxTheme(themeMode = AppThemeMode.DARK) { ServersSpeedTestPreview() } }
        saveRootPng("v053_servers_speedtest_dark.png")
    }

    @Test
    fun renderServersSpeedTestLight() {
        composeRule.setContent { FloxTheme(themeMode = AppThemeMode.LIGHT) { ServersSpeedTestPreview() } }
        saveRootPng("v053_servers_speedtest_light.png")
    }

    @Test
    fun renderHomeDark() {
        composeRule.setContent { FloxTheme(themeMode = AppThemeMode.DARK) { HomeAndHistoryPreview() } }
        saveRootPng("v053_home_dark.png")
    }

    @Test
    fun renderHomeLight() {
        composeRule.setContent { FloxTheme(themeMode = AppThemeMode.LIGHT) { HomeAndHistoryPreview() } }
        saveRootPng("v053_home_light.png")
    }
}
