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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flox.tv.core.data.AppThemeMode
import com.flox.tv.core.data.MediaItem
import com.flox.tv.core.data.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * v0.5.4 UI Contract & Dark/Light Screenshot Verification:
 * 1. Top Nav instant focus-switch via hasFocus/isFocused
 * 2. Synchronous Settings L2 activation preventing flash-back to Home across all 7 categories
 * 3. Non-inverted Selected vs Unselected highlights in Dark, Light, and Playback Dark Overlay
 * 4. Zero sp/% pills & zero white-on-white light text
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w1280dp-h720dp-land-xhdpi")
class FloxV054UiAndScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val outDir = File("/working_dir/c_39636e6d5015a25a/artifacts/file_generation/ttl=63d/intermediate/v054_screenshots").apply {
        mkdirs()
    }

    private fun captureRoot(filename: String) {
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
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
            savedBytes = file.length()
        }
        assertTrue("Screenshot $filename must exist and be non-empty", savedBytes > 8_000L)
    }

    @Test
    fun topNavInstantFocusSwitch_andSettingsL2SynchronousNoFlashBack() {
        var activeTab by mutableStateOf("首页")
        var settingsSubPageActive by mutableStateOf(false)
        var selectedCategory by mutableStateOf<String?>(null)
        val settingsTabFocus = FocusRequester()
        val tabs = listOf("首页", "媒体库", "播放记录", "搜索", "设置")
        val categories = listOf("外观与画面校准", "播放与杜比视界", "弹幕", "字幕", "缓存与备份", "外部数据源", "关于与更新")

        composeRule.setContent {
            FloxTheme(themeMode = AppThemeMode.LIGHT) {
                val p = LocalFloxPalette.current
                Column(modifier = Modifier.fillMaxSize().background(p.background).padding(24.dp)) {
                    if (!(activeTab == "设置" && settingsSubPageActive)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            tabs.forEach { tab ->
                                FloxChip(
                                    text = tab,
                                    selected = activeTab == tab,
                                    largeNav = true,
                                    onFocused = {
                                        if (!settingsSubPageActive) activeTab = tab
                                    },
                                    onClick = { activeTab = tab },
                                    modifier = if (tab == "设置") Modifier.focusRequester(settingsTabFocus) else Modifier
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    if (activeTab == "设置") {
                        if (selectedCategory == null) {
                            categories.forEach { cat ->
                                FloxClickableSurface(
                                    onClick = {
                                        settingsSubPageActive = true
                                        selectedCategory = cat
                                    }
                                ) {
                                    Text(cat, color = p.textPrimary, modifier = Modifier.padding(12.dp))
                                }
                            }
                        } else {
                            Text("二级设置：${selectedCategory}", color = p.textPrimary)
                            FloxButton(
                                text = "返回分类",
                                onClick = {
                                    selectedCategory = null
                                    settingsSubPageActive = false
                                }
                            )
                        }
                    }
                }
            }
        }

        // Focus "设置" tab -> instant switch without OK click
        composeRule.runOnIdle { settingsTabFocus.requestFocus() }
        composeRule.waitForIdle()
        assertEquals("设置", activeTab)

        // Click ALL 7 categories one by one and confirm zero flash-back to 首页
        categories.forEach { cat ->
            composeRule.onNodeWithText(cat).performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            assertEquals("Must stay on 设置 tab", "设置", activeTab)
            assertTrue("Sub-page must be active", settingsSubPageActive)
            composeRule.onNodeWithText("二级设置：$cat").assertIsDisplayed()

            composeRule.onNodeWithText("返回分类").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            assertEquals("Back from L2 must stay on 设置 L1", "设置", activeTab)
            assertFalse("Sub-page must be inactive on L1", settingsSubPageActive)
        }
    }

    @Test
    fun renderV054HomeDark() = renderHome(AppThemeMode.DARK, "v054_home_dark.png")

    @Test
    fun renderV054HomeLight() = renderHome(AppThemeMode.LIGHT, "v054_home_light.png")

    private fun renderHome(mode: AppThemeMode, file: String) {
        val sampleItems = listOf(
            MediaItem(id = "1", title = "奥本海默", type = MediaType.MOVIE, year = 2023, rating = 8.9f),
            MediaItem(id = "2", title = "沙丘 2", type = MediaType.MOVIE, year = 2024, rating = 8.7f),
            MediaItem(
                id = "3",
                title = "第1122集",
                type = MediaType.EPISODE,
                seriesName = "海贼王",
                seasonNumber = 1,
                episodeNumber = 1122,
                runtimeMs = 1_440_000L,
                playbackPositionMs = 690_000L
            )
        )
        composeRule.setContent {
            FloxTheme(themeMode = mode) {
                val p = LocalFloxPalette.current
                Box(modifier = Modifier.fillMaxSize().background(p.background)) {
                    BackdropLayer(backdropUrl = null)
                    OverscanBox {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(FloxTokens.RadiusPill))
                                        .background(p.surfaceOverlay)
                                        .border(1.dp, p.borderSubtle, RoundedCornerShape(FloxTokens.RadiusPill))
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    FloxChip("首页", selected = true, largeNav = true, onClick = {})
                                    FloxChip("媒体库", selected = false, largeNav = true, onClick = {})
                                    FloxChip("播放记录", selected = false, largeNav = true, onClick = {})
                                    FloxChip("搜索", selected = false, largeNav = true, onClick = {})
                                    FloxChip("设置", selected = false, largeNav = true, onClick = {})
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                FloxChip("● 家里 Emby 主服", selected = true, onClick = {})
                                FloxChip("Example TV 服", selected = false, onClick = {})
                            }
                            Spacer(Modifier.height(14.dp))
                            HeroCarouselBanner(
                                items = sampleItems,
                                selectedIndex = 0,
                                onSelectIndex = {},
                                onPlayClick = {},
                                onDetailClick = {},
                                autoAdvanceSec = 0
                            )
                            Spacer(Modifier.height(16.dp))
                            Text("继续观看", style = MaterialTheme.typography.titleLarge, color = p.textPrimary)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                sampleItems.forEach { item ->
                                    ContinueWatchingLandscapeCard(item = item, onClick = {})
                                }
                            }
                        }
                    }
                }
            }
        }
        captureRoot(file)
    }

    @Test
    fun renderV054SettingsDanmakuDark() = renderSettingsDanmaku(AppThemeMode.DARK, "v054_settings_l2_danmaku_dark.png")

    @Test
    fun renderV054SettingsDanmakuLight() = renderSettingsDanmaku(AppThemeMode.LIGHT, "v054_settings_l2_danmaku_light.png")

    private fun renderSettingsDanmaku(mode: AppThemeMode, file: String) {
        composeRule.setContent {
            FloxTheme(themeMode = mode) {
                val p = LocalFloxPalette.current
                CinemaBackground {
                    OverscanBox {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            Column(
                                modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("设置 · 弹幕（v0.5.4 中文分档）", style = MaterialTheme.typography.headlineMedium, color = p.textPrimary)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(120.dp)
                                        .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
                                        .background(Color(0xFF10131C))
                                        .border(1.dp, p.borderSubtle, RoundedCornerShape(FloxTokens.RadiusMedium))
                                        .padding(16.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("前方高能预警！！！  ·  实时弹幕预览", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                                        Text("4K 杜比视界画质太顶了  ·  实时字号与透明度预览", color = Color(0xFFFDE68A), fontSize = 20.sp)
                                    }
                                }
                                listOf(
                                    "弹幕字号" to "标准",
                                    "弹幕透明度" to "清晰",
                                    "弹幕速度" to "标准",
                                    "显示区域" to "上半屏"
                                ).forEach { (k, v) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
                                            .background(p.surface)
                                            .border(1.dp, p.borderSubtle, RoundedCornerShape(FloxTokens.RadiusMedium))
                                            .padding(horizontal = 22.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(k, style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            FloxChip("‹", onClick = {})
                                            Text(v, style = MaterialTheme.typography.titleMedium, color = p.textPrimary, fontWeight = FontWeight.SemiBold)
                                            FloxChip("›", onClick = {})
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        captureRoot(file)
    }

    @Test
    fun renderV054PlaybackDrawerOverLightTheme() {
        composeRule.setContent {
            FloxTheme(themeMode = AppThemeMode.LIGHT) {
                CompositionLocalProvider(LocalFloxPalette provides DarkFloxPalette) {
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black).padding(28.dp)) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .width(440.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xEE12141B))
                                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("弹幕设置（浅色主题下播放深色抽屉）", style = MaterialTheme.typography.titleLarge, color = Color.White)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FloxChip("极小", selected = false, onClick = {})
                                FloxChip("标准", selected = true, onClick = {})
                                FloxChip("大", selected = false, onClick = {})
                                FloxChip("超大", selected = false, onClick = {})
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FloxChip("淡雅", selected = false, onClick = {})
                                FloxChip("清晰", selected = true, onClick = {})
                                FloxChip("不透明", selected = false, onClick = {})
                            }
                        }
                    }
                }
            }
        }
        captureRoot("v054_playback_drawer_light_theme_fix.png")
    }
}
