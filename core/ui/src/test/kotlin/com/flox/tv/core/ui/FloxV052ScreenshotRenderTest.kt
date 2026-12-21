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
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
class FloxV052ScreenshotRenderTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val outDir = File("/working_dir/c_39636e6d5015a25a/artifacts/file_generation/ttl=63d/intermediate/v052_screenshots")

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
        assertTrue("Screenshot should be non-empty: $filename ($savedBytes bytes)", savedBytes > 2000L)
    }

    @Composable
    private fun TopNavPreview(activeTab: String) {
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
                    FloxChip(text = tab, selected = tab == activeTab, largeNav = true, onClick = {})
                }
            }
        }
    }

    private fun sampleItems(): List<MediaItem> = listOf(
        MediaItem(
            id = "ep1",
            title = "第1224集",
            seriesName = "海贼王",
            type = MediaType.EPISODE,
            year = 2026,
            rating = 9.3f,
            overview = "未来岛艾格赫德决战高潮，草帽一伙突破重围。",
            runtimeMs = 1_440_000L,
            playbackPositionMs = 720_000L
        ),
        MediaItem(
            id = "mv1",
            title = "星际穿越",
            type = MediaType.MOVIE,
            year = 2014,
            rating = 9.4f,
            overview = "穿越虫洞寻找人类新家园。",
            runtimeMs = 10_140_000L,
            playbackPositionMs = 4_200_000L
        ),
        MediaItem(
            id = "mv2",
            title = "沙丘2",
            type = MediaType.MOVIE,
            year = 2024,
            rating = 8.6f,
            runtimeMs = 9_960_000L
        )
    )

    @Test
    fun renderAllPages_darkAndLight() {
        val items = sampleItems()
        var mode by mutableStateOf(AppThemeMode.DARK)
        var screen by mutableStateOf("HOME")

        composeRule.setContent {
            FloxTheme(themeMode = mode) {
                val palette = LocalFloxPalette.current
                val accent = LocalAccentColor.current
                Box(Modifier.fillMaxSize()) {
                    BackdropLayer(backdropUrl = null)
                    OverscanBox {
                        when (screen) {
                            "HOME" -> {
                                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    TopNavPreview("首页")
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        FloxChip("● 家庭 Emby 主服", selected = true, onClick = {})
                                        FloxChip("备用公益服", selected = false, onClick = {})
                                    }
                                    HeroCarouselBanner(
                                        items = items,
                                        selectedIndex = 0,
                                        onSelectIndex = {},
                                        onPlayClick = {},
                                        onDetailClick = {},
                                        autoAdvanceSec = 0
                                    )
                                    Text("继续观看", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                        ContinueWatchingLandscapeCard(item = items[0], onClick = {})
                                        ContinueWatchingLandscapeCard(item = items[1], onClick = {})
                                    }
                                }
                            }
                            "SERVERS" -> {
                                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                                    TopNavPreview("媒体库")
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Emby 服务器管理", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                                        FloxButton(text = "+ 添加服务器（扫码/手动）", primary = true, onClick = {})
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(palette.surface)
                                            .border(1.5.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                                            .padding(22.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                    Box(Modifier.size(11.dp).clip(CircleShape).background(FloxColors.WatchedGreen))
                                                    Text("家庭 Emby 主服", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                                                }
                                                Text("用户：LivingRoom · 线路：局域网直连 · 电影 428 部 · 剧集 136 部", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                FloxButton(text = "线路与测速", primary = true, onClick = {})
                                                FloxButton(text = "删除", onClick = {})
                                            }
                                        }
                                    }
                                }
                            }
                            "SETTINGS" -> {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    TopNavPreview("设置")
                                    Column(
                                        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(110.dp)
                                                .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
                                                .background(Color(0xFF10131C))
                                                .padding(16.dp)
                                        ) {
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text("前方高能预警！！！  ·  实时弹幕预览", color = Color.White.copy(alpha = 0.85f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                                                Text("4K 杜比视界画质太顶了  ·  字号 20sp / 85%", color = Color(0xFF7DD3FC).copy(alpha = 0.85f), fontSize = 20.sp)
                                            }
                                        }
                                        listOf(
                                            Triple("外观与画面校准", if (mode == AppThemeMode.DARK) "深色 · 100%" else "浅色 · 100%", Icons.Default.Palette to Color(0xFFAF52DE)),
                                            Triple("播放与杜比视界", "自动硬解 · P7 转 P8.1", Icons.Default.PlayCircle to Color(0xFFFF9F0A)),
                                            Triple("字幕", "24sp · 黑边描边", Icons.Default.Subtitles to Color(0xFF5AC8FA))
                                        ).forEach { (title, value, iconPair) ->
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
                                                    .background(palette.surface)
                                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(FloxTokens.RadiusMedium))
                                                    .padding(horizontal = 22.dp, vertical = 16.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                                        Box(
                                                            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(iconPair.second),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(iconPair.first, null, tint = Color.White, modifier = Modifier.size(20.dp))
                                                        }
                                                        Text(title, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                                                    }
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        Text(value, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                                                        Icon(Icons.Default.ChevronRight, null, tint = palette.textMuted)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val captures = listOf(
            Triple("HOME", AppThemeMode.DARK, "01_home_dark.png"),
            Triple("HOME", AppThemeMode.LIGHT, "01_home_light.png"),
            Triple("SERVERS", AppThemeMode.DARK, "02_servers_dark.png"),
            Triple("SERVERS", AppThemeMode.LIGHT, "02_servers_light.png"),
            Triple("SETTINGS", AppThemeMode.DARK, "03_settings_dark.png"),
            Triple("SETTINGS", AppThemeMode.LIGHT, "03_settings_light.png")
        )
        captures.forEach { (targetScreen, targetMode, filename) ->
            composeRule.runOnIdle {
                screen = targetScreen
                mode = targetMode
            }
            saveRootPng(filename)
        }
    }
}
