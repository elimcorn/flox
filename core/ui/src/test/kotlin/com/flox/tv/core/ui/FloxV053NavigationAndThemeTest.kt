package com.flox.tv.core.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import com.flox.tv.core.data.AppThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w1280dp-h720dp-land-xhdpi")
class FloxV053NavigationAndThemeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val allSevenCategories = listOf(
        "外观与画面校准",
        "播放与杜比视界",
        "弹幕",
        "字幕",
        "缓存与备份",
        "外部数据源",
        "关于与更新"
    )

    @Test
    fun `clicking every one of the 7 Settings L2 categories stays on L2 without flashing back to Home`() {
        var activeTab = "设置"
        var activeSubPage: String? = null
        var subPageActiveFlag = false

        composeRule.setContent {
            FloxTheme(themeMode = AppThemeMode.DARK) {
                var currentTab by remember { mutableStateOf("设置") }
                var selectedCat by remember { mutableStateOf<String?>(null) }
                val subActive = selectedCat != null
                activeTab = currentTab
                activeSubPage = selectedCat
                subPageActiveFlag = subActive

                Column {
                    // Exact HomeScreen v0.5.3 contract: top nav hides when Settings L2 is active
                    if (!(currentTab == "设置" && subActive)) {
                        Row {
                            listOf("首页", "媒体库", "播放记录", "搜索", "设置").forEach { tab ->
                                FloxChip(
                                    text = tab,
                                    selected = currentTab == tab,
                                    onFocused = { if (!subActive) currentTab = tab },
                                    onClick = { currentTab = tab }
                                )
                            }
                        }
                    }

                    if (currentTab == "设置") {
                        if (selectedCat == null) {
                            allSevenCategories.forEach { cat ->
                                FloxButton(
                                    text = cat,
                                    onClick = { selectedCat = cat }
                                )
                            }
                        } else {
                            Text("二级页面：$selectedCat")
                            FloxButton(
                                text = "返回设置",
                                onClick = { selectedCat = null }
                            )
                        }
                    }
                }
            }
        }

        // Verify ALL 7 Settings L2 pages sequentially: enter -> stays on L2 -> NOT flashed to 首页 -> back -> returns to L1
        allSevenCategories.forEach { cat ->
            composeRule.onNodeWithText(cat).performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            assertEquals("Must stay on 设置 tab for $cat", "设置", activeTab)
            assertEquals("Must stay on L2 page $cat", cat, activeSubPage)
            assertTrue("subPageActiveFlag must be true on $cat", subPageActiveFlag)
            composeRule.onNodeWithText("二级页面：$cat").assertIsDisplayed()

            // Return to L1
            composeRule.onNodeWithText("返回设置").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            assertEquals("Must remain on 设置 tab after returning from $cat", "设置", activeTab)
            assertEquals("Must return to L1 after $cat", null, activeSubPage)
            assertFalse("subPageActiveFlag must be false on L1", subPageActiveFlag)
        }
    }

    @Test
    fun `closing OSD panel returns focus to exact trigger button rather than Play button`() {
        var focusedButton = ""

        composeRule.setContent {
            FloxTheme(themeMode = AppThemeMode.DARK) {
                var activePanel by remember { mutableStateOf<String?>(null) }
                var lastTrigger by remember { mutableStateOf<String?>(null) }
                val playFocus = remember { FocusRequester() }
                val audioFocus = remember { FocusRequester() }
                val subFocus = remember { FocusRequester() }
                val danmakuFocus = remember { FocusRequester() }

                LaunchedEffect(activePanel) {
                    if (activePanel == null && lastTrigger != null) {
                        when (lastTrigger) {
                            "音轨" -> runCatching { audioFocus.requestFocus() }
                            "字幕" -> runCatching { subFocus.requestFocus() }
                            "弹幕" -> runCatching { danmakuFocus.requestFocus() }
                        }
                    }
                }

                Column {
                    Row {
                        FloxChip(
                            text = "播放",
                            onClick = {},
                            modifier = Modifier
                                .focusRequester(playFocus)
                                .onFocusChanged { if (it.isFocused) focusedButton = "播放" }
                        )
                        FloxChip(
                            text = "音轨",
                            onClick = { lastTrigger = "音轨"; activePanel = "音轨" },
                            modifier = Modifier
                                .focusRequester(audioFocus)
                                .onFocusChanged { if (it.isFocused) focusedButton = "音轨" }
                        )
                        FloxChip(
                            text = "字幕",
                            onClick = { lastTrigger = "字幕"; activePanel = "字幕" },
                            modifier = Modifier
                                .focusRequester(subFocus)
                                .onFocusChanged { if (it.isFocused) focusedButton = "字幕" }
                        )
                        FloxChip(
                            text = "弹幕",
                            onClick = { lastTrigger = "弹幕"; activePanel = "弹幕" },
                            modifier = Modifier
                                .focusRequester(danmakuFocus)
                                .onFocusChanged { if (it.isFocused) focusedButton = "弹幕" }
                        )
                    }
                    if (activePanel != null) {
                        FloxButton(text = "关闭面板", onClick = { activePanel = null })
                    }
                }
            }
        }

        // Open 字幕 -> Close -> Must restore focus to 字幕, NOT 播放
        composeRule.onNodeWithText("字幕").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("关闭面板").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals("Focus must return to 字幕 button", "字幕", focusedButton)

        // Open 弹幕 -> Close -> Must restore focus to 弹幕, NOT 播放
        composeRule.onNodeWithText("弹幕").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("关闭面板").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals("Focus must return to 弹幕 button", "弹幕", focusedButton)
    }

    @Test
    fun `dark and light palettes enforce strict black white text pairing with high contrast`() {
        val dark = DarkFloxPalette
        val light = LightFloxPalette

        assertTrue("Dark textPrimary must be near-white", dark.textPrimary.red > 0.9f && dark.textPrimary.green > 0.9f && dark.textPrimary.blue > 0.9f)
        assertTrue("Light textPrimary must be near-black", light.textPrimary.red < 0.15f && light.textPrimary.green < 0.15f && light.textPrimary.blue < 0.15f)
        // v0.5.8 locked focus colors (no solid black bar in light mode, no solid white bar in dark mode)
        assertEquals(Color(0xFF3A3A42), dark.focusedBg)
        assertEquals(Color(0xFFFFFFFF), dark.focusedText)
        assertEquals(Color(0xFFC8C8D2), dark.borderFocus)
        assertEquals(Color(0xFFE8E8EC), light.focusedBg)
        assertEquals(Color(0xFF111318), light.focusedText)
        assertEquals(Color(0xFF52525B), light.borderFocus)
    }

    @Test
    fun `v056 - top nav focus moves across all 5 tabs without snapping back to Home`() {
        val tabs = listOf("首页", "媒体库", "播放记录", "搜索", "设置")
        var activeTab = "首页"
        lateinit var tabReqs: List<FocusRequester>

        composeRule.setContent {
            FloxTheme(themeMode = AppThemeMode.DARK) {
                var currentTab by remember { mutableStateOf("首页") }
                tabReqs = remember { tabs.map { FocusRequester() } }
                Row {
                    tabs.forEachIndexed { idx, label ->
                        FloxChip(
                            text = label,
                            selected = currentTab == label,
                            largeNav = true,
                            onFocused = {
                                currentTab = label
                                activeTab = label
                            },
                            onClick = {
                                currentTab = label
                                activeTab = label
                            },
                            modifier = Modifier.focusRequester(tabReqs[idx])
                        )
                    }
                }
            }
        }

        tabs.forEachIndexed { idx, expected ->
            composeRule.runOnIdle { tabReqs[idx].requestFocus() }
            composeRule.waitForIdle()
            assertEquals("Top nav must switch to $expected and never snap back to 首页", expected, activeTab)
        }
    }

    @Test
    fun `v056 - PosterRow restores focus to exact previously opened poster on return`() {
        val sampleItems = (1..5).map { idx ->
            com.flox.tv.core.data.MediaItem(
                id = "movie_$idx",
                title = "影片 $idx",
                type = com.flox.tv.core.data.MediaType.MOVIE
            )
        }
        var focusedId = ""
        var restoredCalled = false

        composeRule.setContent {
            FloxTheme(themeMode = AppThemeMode.LIGHT) {
                PosterRow(
                    title = "热门电影",
                    items = sampleItems,
                    onItemClick = {},
                    onItemFocused = { focusedId = it.id },
                    restoreFocusItemId = "movie_3",
                    onFocusRestored = { restoredCalled = true }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 3_000L) { restoredCalled && focusedId == "movie_3" }
        assertEquals("Focus must return directly to movie_3 poster", "movie_3", focusedId)
    }
}
