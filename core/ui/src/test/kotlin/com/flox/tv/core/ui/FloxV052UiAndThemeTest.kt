package com.flox.tv.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.flox.tv.core.data.AppThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalTestApi::class)
class FloxV052UiAndThemeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun contrastRatio(c1: Color, c2: Color): Double {
        val l1 = c1.luminance().toDouble()
        val l2 = c2.luminance().toDouble()
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    @Test
    fun darkAndLightPalettes_meetWcacAaaContrast_andZeroWhiteOnWhite() {
        // Dark Mode: textPrimary on background, focusedText on focusedBg
        val darkTextContrast = contrastRatio(DarkFloxPalette.textPrimary, DarkFloxPalette.background)
        val darkFocusContrast = contrastRatio(DarkFloxPalette.focusedText, DarkFloxPalette.focusedBg)
        assertTrue("Dark text contrast too low: $darkTextContrast", darkTextContrast >= 15.0)
        // v0.5.8 locked dark focus: #3A3A42 bg + #FFFFFF white text (~11.1:1 WCAG AAA)
        assertTrue("Dark focus contrast too low: $darkFocusContrast", darkFocusContrast >= 7.0)

        // Light Mode: textPrimary on surface (#FFFFFF) & background (#F2F2F7), v0.5.8 locked focus #E8E8EC + #111318 (~15.4:1)
        val lightCardTextContrast = contrastRatio(LightFloxPalette.textPrimary, LightFloxPalette.surface)
        val lightBgTextContrast = contrastRatio(LightFloxPalette.textPrimary, LightFloxPalette.background)
        val lightFocusContrast = contrastRatio(LightFloxPalette.focusedText, LightFloxPalette.focusedBg)
        assertTrue("Light card text contrast too low: $lightCardTextContrast", lightCardTextContrast >= 15.0)
        assertTrue("Light bg text contrast too low: $lightBgTextContrast", lightBgTextContrast >= 14.0)
        assertTrue("Light focus contrast too low: $lightFocusContrast", lightFocusContrast >= 7.0)
        assertTrue("Light Mode background must be bright", LightFloxPalette.background.luminance() > 0.85f)
    }

    @Test
    fun topNav5Tabs_instantFocusSwitch_withoutPressingOk() {
        var activeTab by mutableStateOf("首页")
        val searchFocus = FocusRequester()
        val settingsFocus = FocusRequester()

        composeRule.setContent {
            FloxTheme(themeMode = AppThemeMode.LIGHT) {
                Column {
                    Row {
                        FloxChip("首页", selected = activeTab == "首页", largeNav = true, onFocused = { activeTab = "首页" }, onClick = {})
                        FloxChip("媒体库", selected = activeTab == "媒体库", largeNav = true, onFocused = { activeTab = "媒体库" }, onClick = {})
                        FloxChip("播放记录", selected = activeTab == "播放记录", largeNav = true, onFocused = { activeTab = "播放记录" }, onClick = {})
                        FloxChip("搜索", selected = activeTab == "搜索", largeNav = true, onFocused = { activeTab = "搜索" }, onClick = {}, modifier = Modifier.focusRequester(searchFocus))
                        FloxChip("设置", selected = activeTab == "设置", largeNav = true, onFocused = { activeTab = "设置" }, onClick = {}, modifier = Modifier.focusRequester(settingsFocus))
                    }
                    Text("ACTIVE_CONTENT:$activeTab")
                }
            }
        }

        // Moving focus to 搜索 immediately switches content without pressing OK
        composeRule.runOnIdle { searchFocus.requestFocus() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ACTIVE_CONTENT:搜索").assertIsDisplayed()

        // Moving focus to 设置 immediately switches content without pressing OK
        composeRule.runOnIdle { settingsFocus.requestFocus() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ACTIVE_CONTENT:设置").assertIsDisplayed()
    }

    @Test
    fun settingsBackNavigation_stepsFromL2ToL1_notHome() {
        var currentLevel by mutableStateOf("L2_DANMAKU")
        var exitedToHome = false

        composeRule.setContent {
            FloxTheme(themeMode = AppThemeMode.DARK) {
                Column {
                    FloxButton(
                        text = if (currentLevel.startsWith("L2")) "返回分类" else "返回首页",
                        onClick = {
                            if (currentLevel.startsWith("L2")) {
                                currentLevel = "L1"
                            } else {
                                exitedToHome = true
                            }
                        }
                    )
                    Text("LEVEL:$currentLevel")
                }
            }
        }

        composeRule.onNodeWithText("返回分类").requestFocus()
        composeRule.waitForIdle()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertEquals("L1", currentLevel)
        assertEquals(false, exitedToHome)
        composeRule.onNodeWithText("LEVEL:L1").assertIsDisplayed()
    }

    @Test
    fun playbackDrawer_opensOnlyClickedSinglePanel() {
        var openPanel by mutableStateOf<String?>(null)

        composeRule.setContent {
            FloxTheme(themeMode = AppThemeMode.DARK) {
                Column {
                    Row {
                        FloxButton("音轨", onClick = { openPanel = "AUDIO" })
                        FloxButton("字幕", onClick = { openPanel = "SUBTITLES" })
                        FloxButton("弹幕", onClick = { openPanel = "DANMAKU" })
                        FloxButton("更多", onClick = { openPanel = "MORE" })
                    }
                    when (openPanel) {
                        "AUDIO" -> Text("ONLY_PANEL:音轨选择")
                        "SUBTITLES" -> Text("ONLY_PANEL:字幕设置")
                        "DANMAKU" -> Text("ONLY_PANEL:弹幕设置")
                        "MORE" -> Text("ONLY_PANEL:播放设置")
                    }
                }
            }
        }

        composeRule.onNodeWithText("音轨").requestFocus()
        composeRule.waitForIdle()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ONLY_PANEL:音轨选择").assertIsDisplayed()
        composeRule.onNodeWithText("ONLY_PANEL:字幕设置").assertDoesNotExist()
        composeRule.onNodeWithText("ONLY_PANEL:弹幕设置").assertDoesNotExist()

        composeRule.onNodeWithText("弹幕").requestFocus()
        composeRule.waitForIdle()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ONLY_PANEL:弹幕设置").assertIsDisplayed()
        composeRule.onNodeWithText("ONLY_PANEL:音轨选择").assertDoesNotExist()
    }
}
