package com.flox.tv.core.ui

import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.flox.tv.core.data.MediaItem
import com.flox.tv.core.data.MediaType
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class TvFocusAndClickUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleItem(idx: Int) = MediaItem(
        id = "item_$idx",
        title = "测试影片 $idx",
        type = MediaType.MOVIE,
        overview = "这是一段用于测试 Android TV 焦点与滚动行为的影片简介 $idx",
        year = 2024,
        rating = 8.5f
    )

    @Test
    fun floxButton_receivesFocusAndTriggersOnClick_onDpadCenterAndEnter() {
        var primaryClicks = 0
        var secondaryClicks = 0

        composeRule.setContent {
            val firstFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { firstFocus.requestFocus() }
            FloxTheme {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FloxButton(
                        text = "主按钮",
                        primary = true,
                        onClick = { primaryClicks++ },
                        modifier = Modifier.focusRequester(firstFocus).testTag("btn_primary")
                    )
                    FloxButton(
                        text = "次按钮",
                        onClick = { secondaryClicks++ },
                        modifier = Modifier.testTag("btn_secondary")
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_primary").assertIsFocused()

        // Press DPAD_CENTER on primary button
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertEquals("Primary FloxButton must fire onClick on DPAD_CENTER", 1, primaryClicks)

        // Move right to secondary button and press ENTER
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_secondary").assertIsFocused()

        composeRule.onRoot().performKeyInput { pressKey(Key.Enter) }
        composeRule.waitForIdle()
        assertEquals("Secondary FloxButton must fire onClick on ENTER", 1, secondaryClicks)
    }

    @Test
    fun homeTopNav_allSevenNavChipsAndProfile_focusableAndClickableViaDpad() {
        val triggered = mutableListOf<String>()
        val labels = listOf("首页", "媒体库", "合集", "收藏", "搜索", "线路", "设置")

        composeRule.setContent {
            val startFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { startFocus.requestFocus() }
            FloxTheme {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    labels.forEachIndexed { idx, label ->
                        FloxChip(
                            text = label,
                            selected = idx == 0,
                            onClick = { triggered.add(label) },
                            modifier = (if (idx == 0) Modifier.focusRequester(startFocus) else Modifier)
                                .testTag("nav_$label")
                        )
                    }
                    FloxClickableSurface(
                        onClick = { triggered.add("谁在看") },
                        modifier = Modifier.testTag("nav_profile")
                    ) {
                        Text("用户头像")
                    }
                }
            }
        }

        composeRule.waitForIdle()
        labels.forEachIndexed { idx, label ->
            composeRule.onNodeWithTag("nav_$label").assertIsFocused()
            composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            composeRule.waitForIdle()
            if (idx < labels.lastIndex) {
                composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                composeRule.waitForIdle()
            }
        }
        // Move right to profile pill and click
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_profile").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertEquals(
            listOf("首页", "媒体库", "合集", "收藏", "搜索", "线路", "设置", "谁在看"),
            triggered
        )
    }

    @Test
    fun posterCard_firesOnFocused_onClickAndMenuLongClick() {
        var focusedTitle: String? = null
        var clickedTitle: String? = null
        var longClickedTitle: String? = null
        val item = sampleItem(1)

        composeRule.setContent {
            val focusReq = remember { FocusRequester() }
            LaunchedEffect(Unit) { focusReq.requestFocus() }
            FloxTheme {
                PosterCard(
                    item = item,
                    onClick = { clickedTitle = item.title },
                    onLongClick = { longClickedTitle = it.title },
                    onFocused = { focusedTitle = it.title },
                    modifier = Modifier.focusRequester(focusReq).testTag("poster_1")
                )
            }
        }

        composeRule.waitForIdle()
        assertEquals(item.title, focusedTitle)

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertEquals("PosterCard must fire onClick on DPAD_CENTER", item.title, clickedTitle)

        composeRule.onRoot().performKeyInput { pressKey(Key(KeyEvent.KEYCODE_MENU)) }
        composeRule.waitForIdle()
        assertEquals("PosterCard must fire onLongClick on KEYCODE_MENU", item.title, longClickedTitle)
    }

    @Test
    fun homeVerticalAndHorizontalFocus_autoScrollsViewportAndTriggersHeroAndCardClicks() {
        lateinit var verticalState: LazyListState
        lateinit var horizontalState: LazyListState
        var heroPlayed = false
        var clickedRowItem: String? = null

        val heroItems = listOf(sampleItem(100), sampleItem(101))
        val rowItems = (1..10).map { sampleItem(it) }

        composeRule.setContent {
            val topNavFocus = remember { FocusRequester() }
            verticalState = rememberLazyListState()
            horizontalState = rememberLazyListState()
            LaunchedEffect(Unit) { topNavFocus.requestFocus() }

            FloxTheme {
                Column(modifier = Modifier.width(960.dp).height(540.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FloxChip(
                            text = "首页",
                            selected = true,
                            onClick = {},
                            modifier = Modifier.focusRequester(topNavFocus).testTag("top_home")
                        )
                        FloxChip(text = "设置", onClick = {})
                    }

                    ProvideVerticalTvScroll {
                        LazyColumn(
                            state = verticalState,
                            verticalArrangement = Arrangement.spacedBy(24.dp),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 56.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            item(key = "hero") {
                                HeroCarouselBanner(
                                    items = heroItems,
                                    selectedIndex = 0,
                                    onSelectIndex = {},
                                    onPlayClick = { heroPlayed = true },
                                    onDetailClick = {}
                                )
                            }
                            items(4) { rowIdx ->
                                if (rowIdx == 0) {
                                    ProvideHorizontalTvScroll {
                                        LazyRow(
                                            state = horizontalState,
                                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                                        ) {
                                            itemsIndexed(rowItems) { _, item ->
                                                PosterCard(
                                                    item = item,
                                                    onClick = { clickedRowItem = item.id }
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    PosterRow(
                                        title = "栏目 $rowIdx",
                                        items = rowItems.take(4),
                                        onItemClick = { clickedRowItem = it.id }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        // 1. Move DOWN from TopNav into Hero Play button and click it
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertTrue("Hero play button must trigger onPlayClick via DPAD_DOWN + DPAD_CENTER", heroPlayed)

        // 2. Move DOWN into Row 0 and move RIGHT 7 times -> verify horizontal auto-scroll
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()
        repeat(7) {
            composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            composeRule.waitForIdle()
        }
        assertTrue(
            "Horizontal LazyRow must auto-scroll when focusing right past viewport (firstVisible=${horizontalState.firstVisibleItemIndex}, offset=${horizontalState.firstVisibleItemScrollOffset})",
            horizontalState.firstVisibleItemIndex > 0 || horizontalState.firstVisibleItemScrollOffset > 0
        )
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertTrue("Scrolled card must trigger onClick", clickedRowItem != null)

        // 3. Move DOWN through Row 1 -> Row 2 -> Row 3 -> verify vertical auto-scroll
        repeat(3) {
            composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            composeRule.waitForIdle()
        }
        assertTrue(
            "Vertical LazyColumn must auto-scroll when focusing down past viewport (firstVisible=${verticalState.firstVisibleItemIndex}, offset=${verticalState.firstVisibleItemScrollOffset})",
            verticalState.firstVisibleItemIndex > 0 || verticalState.firstVisibleItemScrollOffset > 0
        )
    }

    @Test
    fun mediaActionDialog_allButtonsReachableAndClickableViaDpad() {
        var detailClicked = false
        var playClicked = false
        val item = sampleItem(9)

        composeRule.setContent {
            FloxTheme {
                MediaActionDialog(
                    item = item,
                    onDismiss = {},
                    onOpenDetails = { detailClicked = true },
                    onPlay = { playClicked = true },
                    onToggleFavorite = {},
                    onTogglePlayed = {}
                )
            }
        }

        composeRule.waitForIdle()
        // Initial focus lands on "查看详情" inside the Dialog window
        composeRule.onNodeWithText("查看详情").assertIsFocused()
        composeRule.onNodeWithText("查看详情").performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertTrue("Dialog detail button must trigger onClick", detailClicked)

        // Move down to "立即播放" inside Dialog and press DPAD_CENTER
        composeRule.onNodeWithText("查看详情").performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("立即播放").assertIsFocused()
        composeRule.onNodeWithText("立即播放").performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertTrue("Dialog play button must trigger onClick", playClicked)
    }

    @Test
    fun stableBringIntoViewSpec_returnsZeroDeltaWhenTextFieldVisible_preventingFocusJitter() {
        // 1. Visible child inside container must produce exact 0f scroll delta (no oscillation loop)
        val deltaInside = StableBringIntoViewSpec.calculateScrollDistance(
            offset = 120f,
            size = 64f,
            containerSize = 540f
        )
        assertEquals(0f, deltaInside, 0.0001f)

        // 2. Pivot spec dead-zone must suppress micro-jitter within 12px
        val pivotSpec = FloxPivotBringIntoViewSpec(parentFraction = 0.2f)
        val microDelta = pivotSpec.calculateScrollDistance(
            offset = 112f,
            size = 64f,
            containerSize = 540f
        )
        assertEquals(0f, microDelta, 0.0001f)

        // 3. Focusing FloxTextFieldWithQr inside a LazyColumn must keep scroll at 0
        lateinit var listState: LazyListState
        composeRule.setContent {
            listState = rememberLazyListState()
            var query by remember { mutableStateOf("") }
            val inputFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { inputFocus.requestFocus() }
            FloxTheme {
                LazyColumn(state = listState, modifier = Modifier.width(800.dp).height(480.dp)) {
                    item {
                        FloxTextFieldWithQr(
                            value = query,
                            onValueChange = { query = it },
                            label = "搜索关键词",
                            modifier = Modifier.focusRequester(inputFocus).testTag("search_input")
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)
    }

    @Test
    fun focusedColors_enforceHighContrast_noWhiteOnWhite() {
        // WCAG 2.1 contrast ratio between FocusedBg (#FFFFFF) and FocusedText (#090B10) must be >= 15:1
        val l1 = FloxColors.FocusedBg.luminance()
        val l2 = FloxColors.FocusedText.luminance()
        val contrastRatio = (max(l1, l2) + 0.05f) / (min(l1, l2) + 0.05f)
        assertTrue(
            "Focused contrast ratio must be >= 15:1 to prevent white-on-white (was $contrastRatio)",
            contrastRatio >= 15f
        )

        // Typography styles must NOT hardcode text color (otherwise they override LocalContentColor on focus)
        val typo = buildFloxTypography(1.0f)
        assertEquals(androidx.compose.ui.graphics.Color.Unspecified, typo.labelLarge.color)
        assertEquals(androidx.compose.ui.graphics.Color.Unspecified, typo.bodyMedium.color)
        assertEquals(androidx.compose.ui.graphics.Color.Unspecified, typo.titleMedium.color)
    }

    @Test
    fun heroCarousel_autoAdvancesWhenUnfocused_andPausesWhenFocused() {
        val heroItems = listOf(sampleItem(201), sampleItem(202), sampleItem(203))
        var selectedIdx by mutableIntStateOf(0)

        composeRule.setContent {
            val outsideFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { outsideFocus.requestFocus() }
            FloxTheme {
                Column(modifier = Modifier.width(960.dp).height(540.dp)) {
                    FloxChip(
                        text = "首页",
                        selected = true,
                        onClick = {},
                        modifier = Modifier.focusRequester(outsideFocus).testTag("outside_chip")
                    )
                    HeroCarouselBanner(
                        items = heroItems,
                        selectedIndex = selectedIdx,
                        onSelectIndex = { selectedIdx = it },
                        onPlayClick = {},
                        onDetailClick = {},
                        autoAdvanceSec = 3
                    )
                }
            }
        }

        composeRule.waitForIdle()
        assertEquals(0, selectedIdx)

        // Advance virtual clock by 3.1s while focus is outside Hero -> must auto-advance to index 1
        composeRule.mainClock.advanceTimeBy(3100L)
        composeRule.waitForIdle()
        assertEquals("Hero carousel must auto-advance when focus is outside Hero", 1, selectedIdx)

        // Move focus into Hero -> advance clock by 4s -> must stay paused at index 1
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(4000L)
        composeRule.waitForIdle()
        assertEquals("Hero carousel must pause auto-advance while focused", 1, selectedIdx)
    }

    @Test
    fun v051_lightPalette_enforcesHighFocusContrast_noWhiteOnWhite() {
        val l1 = LightFloxPalette.focusedBg.luminance()
        val l2 = LightFloxPalette.focusedText.luminance()
        val ratio = (max(l1, l2) + 0.05f) / (min(l1, l2) + 0.05f)
        assertTrue("Light theme focused contrast must be >= 15:1 (was $ratio)", ratio >= 15f)
    }

    @Test
    fun v051_topNav_focusSwitchesTabImmediatelyWithoutOk() {
        var activeTab by mutableStateOf("首页")
        composeRule.setContent {
            val firstFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { firstFocus.requestFocus() }
            FloxTheme {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("首页", "资源库", "合集", "收藏").forEachIndexed { idx, label ->
                        FloxChip(
                            text = label,
                            selected = activeTab == label,
                            largeNav = true,
                            onFocused = { activeTab = label },
                            onClick = {},
                            modifier = (if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier)
                                .testTag("v051_nav_$label")
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals("首页", activeTab)

        // Move focus RIGHT without pressing OK -> tab switches immediately to 资源库
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        assertEquals("资源库", activeTab)

        // Move focus RIGHT again -> switches immediately to 合集
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        assertEquals("合集", activeTab)
    }

    @Test
    fun v051_playbackKeyInterceptor_routesBareScreenAndOsdKeysReliably() {
        val registry = PlaybackKeyInterceptorRegistry()
        var showOsd = false
        var drawerOpen = false
        var seekDelta = 0
        var playPauseCount = 0

        registry.handler = handler@{ event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@handler false
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (!showOsd && !drawerOpen) { seekDelta -= 10; true } else false
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (!showOsd && !drawerOpen) { seekDelta += 10; true } else false
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (!showOsd && !drawerOpen) { showOsd = true; true } else false
                KeyEvent.KEYCODE_DPAD_CENTER -> if (!showOsd && !drawerOpen) { playPauseCount++; true } else false
                KeyEvent.KEYCODE_BACK -> when {
                    drawerOpen -> { drawerOpen = false; true }
                    showOsd -> { showOsd = false; true }
                    else -> false
                }
                else -> false
            }
        }

        // Bare screen: Right seeks +10s without waking OSD
        assertTrue(registry.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(10, seekDelta)
        assertEquals(false, showOsd)

        // Bare screen: Left seeks -10s without waking OSD
        assertTrue(registry.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertEquals(0, seekDelta)
        assertEquals(false, showOsd)

        // Bare screen: Center toggles play/pause
        assertTrue(registry.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertEquals(1, playPauseCount)

        // Bare screen: Up summons OSD
        assertTrue(registry.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertEquals(true, showOsd)

        // OSD open: Left/Right are NOT swallowed by bare-screen seek (let Compose focus move across buttons)
        assertEquals(false, registry.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(0, seekDelta)

        // Layered Back: drawer -> OSD -> exit
        drawerOpen = true
        assertTrue(registry.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertEquals(false, drawerOpen)
        assertEquals(true, showOsd)

        assertTrue(registry.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertEquals(false, showOsd)

        assertEquals(false, registry.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
    }
}
