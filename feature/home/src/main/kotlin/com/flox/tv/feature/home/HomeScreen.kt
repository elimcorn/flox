package com.flox.tv.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.SubcomposeAsyncImage
import com.flox.tv.core.auth.AuthRepository
import com.flox.tv.core.auth.AccountEntity
import com.flox.tv.core.data.ChartItemModel
import com.flox.tv.core.data.EmbyRepository
import com.flox.tv.core.data.ExternalMetadataRepository
import com.flox.tv.core.data.MediaItem
import com.flox.tv.core.data.MediaType
import com.flox.tv.core.auth.ServerRouteEntity
import com.flox.tv.core.data.UserSettings
import com.flox.tv.core.ui.BackdropLayer
import com.flox.tv.core.ui.ContinueWatchingLandscapeCard
import com.flox.tv.core.ui.EmptyStateView
import com.flox.tv.core.ui.ErrorRetryView
import com.flox.tv.core.ui.FloxButton
import com.flox.tv.core.ui.FloxChip
import com.flox.tv.core.ui.FloxClickableSurface
import com.flox.tv.core.ui.FloxColors
import com.flox.tv.core.ui.FloxTextFieldWithQr
import com.flox.tv.core.ui.FloxTokens
import com.flox.tv.core.ui.HeroCarouselBanner
import com.flox.tv.core.ui.LocalAccentColor
import com.flox.tv.core.ui.LocalFloxPalette
import com.flox.tv.core.ui.MediaActionDialog
import com.flox.tv.core.ui.OverscanBox
import com.flox.tv.core.ui.PhoneBottomNav
import com.flox.tv.core.ui.isPhoneLayout
import com.flox.tv.core.ui.PosterPlaceholder
import com.flox.tv.core.ui.PosterRow
import com.flox.tv.core.ui.ProvideHorizontalTvScroll
import com.flox.tv.core.ui.ProvideStableFormScroll
import com.flox.tv.core.ui.ProvideVerticalTvScroll
import com.flox.tv.core.ui.SkeletonRow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class HomeSectionState(
    val id: String,
    val title: String,
    val items: List<MediaItem> = emptyList(),
    val chartItems: List<ChartItemModel> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val isResumeRow: Boolean = false,
    val isChartRow: Boolean = false
)

data class ServerHistoryRow(
    val accountId: String,
    val serverName: String,
    val items: List<MediaItem> = emptyList(),
    val error: String? = null
)

/**
 * v0.5.2 Strictly 5 top-level tabs, centered, instant focus-switch:
 * 首页 / 媒体库 / 播放记录 / 搜索 / 设置
 */
enum class HomeTopTab(val label: String) {
    HOME("首页"),
    SERVERS("媒体库"),
    HISTORY("播放记录"),
    COLLECTIONS("合集"),
    FAVORITES("收藏"),
    SEARCH("搜索"),
    SETTINGS("设置")
}

/**
 * In-memory state cache surviving NavHost backstack transitions (Home -> MediaDetail -> Home)
 * so returning to Home renders the exact sections & scroll position on frame 1 and restores
 * focus straight to the previously clicked poster instead of snapping to the "首页" top tab.
 */
private data class CachedHomeUiState(
    val hasInitializedOnce: Boolean = false,
    val sections: List<HomeSectionState> = emptyList(),
    val verticalIndex: Int = 0,
    val verticalOffset: Int = 0,
    val lastOpenedSectionId: String? = null,
    val lastOpenedItemId: String? = null,
    val historyRows: List<ServerHistoryRow> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<MediaItem> = emptyList(),
    val hasSearched: Boolean = false,
    val activeTopTab: HomeTopTab = HomeTopTab.HOME
)

private object HomeScreenStateCache {
    private val map = mutableMapOf<String, CachedHomeUiState>()
    fun get(key: String): CachedHomeUiState? = map[key]
    fun update(key: String, transform: (CachedHomeUiState) -> CachedHomeUiState) {
        map[key] = transform(map[key] ?: CachedHomeUiState())
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    authRepository: AuthRepository,
    embyRepository: EmbyRepository,
    externalMetadataRepository: ExternalMetadataRepository,
    settings: UserSettings,
    accountKey: String,
    activeAccountId: String?,
    serverLabel: String,
    routeLabel: String,
    overscanPercent: Int,
    onOpenDetails: (MediaItem) -> Unit,
    onDirectPlay: (MediaItem) -> Unit,
    onDirectPlayFromAccount: (MediaItem, String?) -> Unit = { item, _ -> onDirectPlay(item) },
    onAddServer: () -> Unit,
    onOpenRoutes: () -> Unit,
    settingsTabContent: @Composable (onSubPageActiveChanged: (Boolean) -> Unit) -> Unit
) {
    val scope = rememberCoroutineScope()
    val accent = LocalAccentColor.current
    val palette = LocalFloxPalette.current
    val initialNavFocus = remember { FocusRequester() }
    val tabFocusMap = remember {
        HomeTopTab.entries.associateWith { tab ->
            if (tab == HomeTopTab.HOME) initialNavFocus else FocusRequester()
        }
    }
    val context = LocalContext.current
    var topBarHasFocus by remember { mutableStateOf(false) }
    val cachedHome = remember(accountKey) { HomeScreenStateCache.get(accountKey) }
    val verticalListState = remember(accountKey) {
        LazyListState(
            firstVisibleItemIndex = cachedHome?.verticalIndex ?: 0,
            firstVisibleItemScrollOffset = cachedHome?.verticalOffset ?: 0
        )
    }
    var lastOpenedItemId by remember(accountKey) { mutableStateOf(cachedHome?.lastOpenedItemId) }
    var lastOpenedSectionId by remember(accountKey) { mutableStateOf(cachedHome?.lastOpenedSectionId) }
    var pendingFocusRestore by remember(accountKey) { mutableStateOf(cachedHome?.lastOpenedItemId != null) }

    // v0.5.15: initialize from cache so returning from detail renders the origin tab
    // on frame 1 (rememberSaveable alone flashed HOME before restoring).
    var activeTopTab by rememberSaveable(accountKey) {
        mutableStateOf(cachedHome?.activeTopTab ?: HomeTopTab.HOME)
    }
    LaunchedEffect(activeTopTab, accountKey) {
        HomeScreenStateCache.update(accountKey) { it.copy(activeTopTab = activeTopTab) }
    }
    // v0.5.15: every exit to detail/playback records origin so return restores tab+focus
    // directly instead of flashing HOME. Declared before use in tab contents below.
    fun markRestorePoint(item: MediaItem) {
        lastOpenedItemId = item.id
        HomeScreenStateCache.update(accountKey) {
            it.copy(lastOpenedItemId = item.id, activeTopTab = activeTopTab)
        }
    }
    var settingsSubPageActive by remember { mutableStateOf(false) }
    LaunchedEffect(activeTopTab) {
        if (activeTopTab != HomeTopTab.SETTINGS) {
            settingsSubPageActive = false
        }
    }
    var sections by remember(accountKey) { mutableStateOf(cachedHome?.sections ?: emptyList()) }

    LaunchedEffect(sections, accountKey) {
        if (sections.isNotEmpty()) {
            HomeScreenStateCache.update(accountKey) { it.copy(sections = sections) }
        }
    }
    var focusedItem by remember(accountKey) { mutableStateOf<MediaItem?>(null) }
    var heroIndex by remember(accountKey) { mutableIntStateOf(0) }
    var featuredItems by remember(accountKey) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var collectionItems by remember(accountKey) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var serverIcons by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var favoriteItems by remember(accountKey) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var isOfflineCacheMode by remember(accountKey) { mutableStateOf(false) }
    // MITNC-1.0 v0.5.18: 首页加载/错误状态，禁止静默空白
    var homeLoading by remember(accountKey) { mutableStateOf(true) }
    var homeError by remember(accountKey) { mutableStateOf<String?>(null) }

    // Server Management state (媒体库 tab) + In-Place Speed Test (v0.5.3 Req #14)
    var accounts by remember { mutableStateOf<List<AccountEntity>>(emptyList()) }
    LaunchedEffect(accounts) {
        // MITNC-1.0 v0.5.16: 服务器图标映射
        if (accounts.isNotEmpty() && serverIcons.isEmpty()) {
            val m = mutableMapOf<String, String>()
            accounts.forEach { acc ->
                runCatching { embyRepository.getServerIconUrl(acc.serverName) }.getOrNull()
                    ?.let { m[acc.id] = it }
            }
            if (m.isNotEmpty()) serverIcons = m
        }
    }
    var routesMap by remember { mutableStateOf<Map<String, List<ServerRouteEntity>>>(emptyMap()) }
    var testingAccountIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var activeMediaCounts by remember(accountKey) { mutableStateOf<Pair<Int, Int>?>(null) }
    var serverActionNotice by remember { mutableStateOf<String?>(null) }
    var deleteConfirmAccount by remember { mutableStateOf<AccountEntity?>(null) }

    // Per-Server Play History state (播放记录 tab, v0.5.3 Req #10)
    var historyRows by remember(accountKey) { mutableStateOf(cachedHome?.historyRows ?: emptyList()) }
    var historyLoading by remember(accountKey) { mutableStateOf(false) }
    var historyError by remember(accountKey) { mutableStateOf<String?>(null) }

    // Inline Search state (搜索 tab)
    var searchQuery by remember(accountKey) { mutableStateOf(cachedHome?.searchQuery ?: "") }
    var searchResults by remember(accountKey) { mutableStateOf(cachedHome?.searchResults ?: emptyList()) }
    var searchLoading by remember(accountKey) { mutableStateOf(false) }
    var searchError by remember(accountKey) { mutableStateOf<String?>(null) }
    var hasSearched by remember(accountKey) { mutableStateOf(cachedHome?.hasSearched ?: false) }
    androidx.compose.runtime.DisposableEffect(accountKey) {
        onDispose {
            HomeScreenStateCache.update(accountKey) {
                it.copy(
                    hasInitializedOnce = true,
                    verticalIndex = verticalListState.firstVisibleItemIndex,
                    verticalOffset = verticalListState.firstVisibleItemScrollOffset,
                    lastOpenedSectionId = lastOpenedSectionId,
                    lastOpenedItemId = lastOpenedItemId,
                    historyRows = historyRows,
                    searchQuery = searchQuery,
                    searchResults = searchResults,
                    hasSearched = hasSearched,
                    activeTopTab = activeTopTab
                )
            }
        }
    }

    var actionTarget by remember { mutableStateOf<MediaItem?>(null) }
    var unmatchedChartModal by remember { mutableStateOf<ChartItemModel?>(null) }

    LaunchedEffect(accountKey, pendingFocusRestore) {
        val isFirstLaunch = cachedHome?.hasInitializedOnce != true
        if (isFirstLaunch && lastOpenedItemId == null) {
            HomeScreenStateCache.update(accountKey) { it.copy(hasInitializedOnce = true) }
            delay(60L)
            val targetReq = tabFocusMap.getValue(activeTopTab)
            runCatching { targetReq.requestFocus() }
            pendingFocusRestore = false
        } else if (pendingFocusRestore && lastOpenedItemId != null) {
            val savedIdx = HomeScreenStateCache.get(accountKey)?.verticalIndex ?: 0
            val savedOff = HomeScreenStateCache.get(accountKey)?.verticalOffset ?: 0
            if (savedIdx > 0 || savedOff > 0) {
                runCatching { verticalListState.scrollToItem(savedIdx, savedOff) }
            }
            // Always release restore flag after bounded window so nothing can ever stay locked
            delay(550L)
            pendingFocusRestore = false
            if (topBarHasFocus) {
                runCatching { tabFocusMap.getValue(activeTopTab).requestFocus() }
            }
        } else {
            pendingFocusRestore = false
        }
    }

    // Proactive off-screen image prefetcher: preload current + next 3 rows immediately so posters are ready before scrolling down
    LaunchedEffect(sections, verticalListState.firstVisibleItemIndex) {
        if (sections.isEmpty()) return@LaunchedEffect
        val loader = context.imageLoader
        val startRow = (verticalListState.firstVisibleItemIndex - 2).coerceAtLeast(0)
        val endRow = (startRow + 4).coerceAtMost(sections.lastIndex)
        for (rowIdx in startRow..endRow) {
            val sec = sections[rowIdx]
            val targetItems = sec.items.take(16)
            for (item in targetItems) {
                val url = if (sec.isResumeRow) (item.backdropUrl ?: item.posterUrl) else item.posterUrl
                if (!url.isNullOrBlank()) {
                    val req = ImageRequest.Builder(context)
                        .data(url)
                        .size(if (sec.isResumeRow) 440 else 320, if (sec.isResumeRow) 248 else 480)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                    loader.enqueue(req)
                }
            }
        }
    }

    // v0.5.14: Strict level-by-level Back — dialogs first, then content -> top bar (same tab,
    // never jumps to HOME), then top bar -> HOME tab, then HOME top bar falls through to exit.
    BackHandler(
        enabled = deleteConfirmAccount != null ||
            actionTarget != null ||
            unmatchedChartModal != null ||
            (!settingsSubPageActive && (!topBarHasFocus || activeTopTab != HomeTopTab.HOME))
    ) {
        when {
            deleteConfirmAccount != null -> deleteConfirmAccount = null
            actionTarget != null -> actionTarget = null
            unmatchedChartModal != null -> unmatchedChartModal = null
            !topBarHasFocus -> {
                // Content level: move focus up to the current tab, keep tab/content unchanged.
                runCatching { tabFocusMap.getValue(activeTopTab).requestFocus() }
            }
            activeTopTab != HomeTopTab.HOME -> {
                activeTopTab = HomeTopTab.HOME
                runCatching { tabFocusMap.getValue(HomeTopTab.HOME).requestFocus() }
            }
        }
    }

    val heroItems = remember(sections, featuredItems) {
        if (featuredItems.isNotEmpty()) return@remember featuredItems.take(6)
        val pool = sections
            .filter { !it.isChartRow }
            .flatMap { it.items }
            .distinctBy { it.id }
            .filter { !it.backdropUrl.isNullOrBlank() || !it.posterUrl.isNullOrBlank() }
        pool.take(6)
    }

    val activeBackdropUrl = if (activeTopTab == HomeTopTab.HOME) {
        focusedItem?.backdropUrl
            ?: focusedItem?.posterUrl
            ?: heroItems.getOrNull(heroIndex)?.backdropUrl
            ?: heroItems.getOrNull(heroIndex)?.posterUrl
    } else null

    fun updateSection(id: String, transform: (HomeSectionState) -> HomeSectionState) {
        sections = sections.map { if (it.id == id) transform(it) else it }
    }

    fun mutateItemInSections(itemId: String, transform: (MediaItem) -> MediaItem) {
        sections = sections.map { sec ->
            sec.copy(items = sec.items.map { if (it.id == itemId) transform(it) else it })
        }
        historyRows = historyRows.map { row ->
            row.copy(items = row.items.map { if (it.id == itemId) transform(it) else it })
        }
        focusedItem = focusedItem?.let { if (it.id == itemId) transform(it) else it }
    }

    /**
     * Flow-aligned Home loader:
     * 1. Resume (继续观看)
     * 2. Emby Views -> one Latest row per actual Emby Library (电影 / 剧集 / 动漫 / 纪录片...)
     * 3. Optional External Charts row if user configured chartSourceUrl
     */
    val latestAccountKey by rememberUpdatedState(accountKey)

    suspend fun loadHomeWithSwr() = coroutineScope {
        homeLoading = true
        homeError = null
        val loadErrors = mutableListOf<String>()
        val expectedAccountKey = accountKey
        val cachedMap = embyRepository.loadCachedHomeSections()
        if (latestAccountKey != expectedAccountKey) return@coroutineScope
        val initialResume = cachedMap["resume"].orEmpty()
        if (sections.isEmpty()) {
            sections = listOf(
                HomeSectionState(
                    id = "resume",
                    title = "继续观看",
                    items = initialResume,
                    isLoading = initialResume.isEmpty(),
                    isResumeRow = true
                )
            )
        }

        var anyFailedWithCache = false

        // MITNC-1.0 v0.5.16: Flow home order featured -> resume(limit=10)
        // -> libraries -> latestMedia(limit=20) parallel. Counts deferred
        // off the critical path; no external enrich fetches during home load.
        val cachedFeatured = cachedMap["featured"].orEmpty()
        if (cachedFeatured.isNotEmpty()) featuredItems = cachedFeatured
        val featuredDeferred = async { runCatching { embyRepository.getFeaturedItems() } }
        val resumeDeferred = async { runCatching { embyRepository.getResumeItems(limit = 10) } }
        val nextUpDeferred = async { runCatching { embyRepository.getNextUpItems(limit = 20) } }
        val resumeRes = resumeDeferred.await()
        if (latestAccountKey != expectedAccountKey) return@coroutineScope
        val libsRes = runCatching { embyRepository.getLibraries() }

        val builtSections = mutableListOf<HomeSectionState>()

        resumeRes.fold(
            onSuccess = { fresh ->
                if (fresh.isNotEmpty()) {
                    builtSections.add(
                        HomeSectionState(
                            id = "resume",
                            title = "继续观看",
                            items = fresh,
                            isLoading = false,
                            isResumeRow = true
                        )
                    )
                    embyRepository.saveHomeSectionCache("resume", "继续观看", fresh)
                }
            },
            onFailure = { e ->
                loadErrors.add("继续观看：${e.message}")
                if (initialResume.isNotEmpty()) {
                    anyFailedWithCache = true
                    builtSections.add(
                        HomeSectionState(
                            id = "resume",
                            title = "继续观看",
                            items = initialResume,
                            isLoading = false,
                            isResumeRow = true
                        )
                    )
                }
            }
        )

        // MITNC-1.0 v0.5.16: NextUp「下一集」行（Flow Shows/NextUp）
        nextUpDeferred.await().onSuccess { fresh ->
            if (fresh.isNotEmpty()) {
                builtSections.add(
                    HomeSectionState(id = "next_up", title = "下一集", items = fresh, isLoading = false, isResumeRow = true)
                )
                embyRepository.saveHomeSectionCache("next_up", "下一集", fresh)
            }
        }

        libsRes.onFailure { loadErrors.add("媒体库列表：${it.message}") }
        val libraries = libsRes.getOrDefault(emptyList())
        if (libraries.isNotEmpty()) {
            // Fetch Latest for each actual Emby Library in parallel (Flow-aligned!)
            val libResults = libraries.map { lib ->
                async {
                    val cacheKey = "lib_${lib.id}"
                    val cached = cachedMap[cacheKey].orEmpty()
                    val res = runCatching { embyRepository.getLatestByLibrary(lib.id, lib.collectionType, limit = 20) }
                    res.fold(
                        onSuccess = { fresh ->
                            val enriched = fresh
                            if (enriched.isNotEmpty()) {
                                embyRepository.saveHomeSectionCache(cacheKey, "最新 · ${lib.name}", enriched)
                            }
                            HomeSectionState(
                                id = cacheKey,
                                title = lib.name,
                                items = enriched,
                                isLoading = false,
                                error = null
                            )
                        },
                        onFailure = { e ->
                            if (cached.isNotEmpty()) {
                                anyFailedWithCache = true
                                HomeSectionState(id = cacheKey, title = lib.name, items = cached, isLoading = false)
                            } else {
                                HomeSectionState(id = cacheKey, title = lib.name, isLoading = false, error = "加载${lib.name}失败：${e.message}")
                            }
                        }
                    )
                }
            }.awaitAll()
            builtSections.addAll(libResults.filter { it.items.isNotEmpty() || it.error != null })
            libResults.filter { it.error != null }.forEach { loadErrors.add(it.error!!) }
        }
        if (builtSections.isEmpty()) {
            // Fallback to Movies + Series if Views/latest returned empty (v0.5.18)
            val mDeferred = async { runCatching { embyRepository.getLatestMovies(20) } }
            val sDeferred = async { runCatching { embyRepository.getLatestSeries(20) } }
            mDeferred.await().onFailure { loadErrors.add("最新电影：${it.message}") }.onSuccess { movies ->
                if (movies.isNotEmpty()) {
                    builtSections.add(HomeSectionState("latest_movies", "最新电影", movies, isLoading = false))
                }
            }
            sDeferred.await().onFailure { loadErrors.add("最新剧集：${it.message}") }.onSuccess { series ->
                if (series.isNotEmpty()) {
                    builtSections.add(HomeSectionState("latest_series", "最新剧集", series, isLoading = false))
                }
            }
        }

        if (settings.chartSourceUrl.isNotBlank()) {
            val charts = runCatching { externalMetadataRepository.getChartItems(settings) }.getOrDefault(emptyList())
            if (charts.isNotEmpty()) {
                builtSections.add(
                    HomeSectionState(
                        id = "charts",
                        title = "热门榜单",
                        chartItems = charts,
                        isLoading = false,
                        isChartRow = true
                    )
                )
            }
        }

        if (latestAccountKey != expectedAccountKey) return@coroutineScope
        if (builtSections.isEmpty()) {
            homeError = buildString {
                append("服务器已登录，但没拉到媒体内容（媒体库 ${libraries.size} 个）。")
                if (loadErrors.isNotEmpty()) append("\n" + loadErrors.distinct().joinToString("\n"))
                else append("\n服务器返回为空，请确认该账号有媒体库权限，或点重试。")
            }
        }
        sections = builtSections
        homeLoading = false
        // featured 最后落地，不阻塞首页主体
        featuredDeferred.await().onFailure { if (homeError == null && sections.isEmpty()) homeError = "精选加载失败：${it.message}" }
            .onSuccess { fresh ->
                if (fresh.isNotEmpty()) {
                    featuredItems = fresh
                    embyRepository.saveHomeSectionCache("featured", "精选", fresh)
                }
            }
        runCatching { embyRepository.getCurrentServerMediaCounts() }
            .onSuccess { activeMediaCounts = it }
        if (focusedItem == null) {
            focusedItem = builtSections.firstNotNullOfOrNull { it.items.firstOrNull() }
        }
        isOfflineCacheMode = anyFailedWithCache
    }

    suspend fun loadServersList() {
        val (accs, rMap) = authRepository.getAllAccountsAndRoutes()
        accounts = accs
        routesMap = rMap
    }

    suspend fun loadHistoryList() = coroutineScope {
        historyLoading = true
        historyError = null
        val (accs, _) = runCatching { authRepository.getAllAccountsAndRoutes() }.getOrDefault(accounts to routesMap)
        if (accs.isEmpty()) {
            runCatching { embyRepository.getPlayHistory(limit = 30) }.fold(
                onSuccess = { list ->
                    historyRows = if (list.isNotEmpty()) {
                        listOf(ServerHistoryRow(activeAccountId ?: "active", serverLabel, list))
                    } else emptyList()
                    historyLoading = false
                },
                onFailure = { e ->
                    historyError = "加载播放记录失败：${e.message}"
                    historyLoading = false
                }
            )
            return@coroutineScope
        }
        val rows = accs.map { acc ->
            async {
                val sess = runCatching { authRepository.resolveSessionForAccount(acc.id) }.getOrNull()
                if (sess == null) {
                    ServerHistoryRow(acc.id, acc.serverName.ifBlank { acc.displayName }, emptyList(), "未连接")
                } else {
                    runCatching { embyRepository.getPlayHistoryForSession(sess, limit = 24) }.fold(
                        onSuccess = { items ->
                            ServerHistoryRow(acc.id, acc.serverName.ifBlank { acc.displayName }, items)
                        },
                        onFailure = { e ->
                            ServerHistoryRow(acc.id, acc.serverName.ifBlank { acc.displayName }, emptyList(), e.message)
                        }
                    )
                }
            }
        }.awaitAll()
        historyRows = rows
        historyLoading = false
    }

    fun executeInlineSearch(query: String) {
        val q = query.trim()
        if (q.isBlank()) return
        searchLoading = true
        searchError = null
        hasSearched = true
        scope.launch {
            runCatching { embyRepository.searchItems(q) }.fold(
                onSuccess = { list ->
                    searchResults = list
                    searchLoading = false
                },
                onFailure = { e ->
                    searchError = "搜索失败：${e.message}"
                    searchLoading = false
                }
            )
        }
    }

    LaunchedEffect(accountKey, settings.chartSourceUrl, settings.tmdbApiKey, settings.doubanApiUrl) {
        if (sections.isNotEmpty() && pendingFocusRestore) {
            // Returning from MediaDetail/Playback: keep cached sections untouched while restoring focus
            delay(1600L)
        }
        loadHomeWithSwr()
        loadServersList()
    }

    LaunchedEffect(activeTopTab, accountKey) {
        when (activeTopTab) {
            HomeTopTab.SERVERS -> loadServersList()
            HomeTopTab.COLLECTIONS -> if (collectionItems.isEmpty()) {
                collectionItems = runCatching { embyRepository.getCollections() }.getOrDefault(emptyList())
            }
            HomeTopTab.FAVORITES -> if (favoriteItems.isEmpty()) {
                favoriteItems = runCatching { embyRepository.getFavoriteItems() }.getOrDefault(emptyList())
            }
            HomeTopTab.HISTORY -> if (historyRows.isEmpty() && !historyLoading) loadHistoryList()
            else -> Unit
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        BackdropLayer(backdropUrl = activeBackdropUrl)

        OverscanBox(overscanPercent = overscanPercent) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Centered 5-Tab Top Navigation Bar (hidden inside Settings L2 to prevent focus flash-back to Home)
                if (!isPhoneLayout() && !(activeTopTab == HomeTopTab.SETTINGS && settingsSubPageActive)) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        val tabs = HomeTopTab.entries
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(FloxTokens.RadiusPill))
                                .background(palette.surfaceOverlay)
                                .border(1.dp, palette.borderSubtle, RoundedCornerShape(FloxTokens.RadiusPill))
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                                .focusProperties {
                                    enter = { tabFocusMap.getValue(activeTopTab) }
                                }
                                .focusGroup()
                                .onFocusChanged { st ->
                                    topBarHasFocus = st.hasFocus
                                }
                        ) {
                            tabs.forEachIndexed { index, tab ->
                                val tabReq = tabFocusMap.getValue(tab)
                                val leftReq = tabs.getOrNull(index - 1)?.let { tabFocusMap.getValue(it) }
                                val rightReq = tabs.getOrNull(index + 1)?.let { tabFocusMap.getValue(it) }
                                FloxChip(
                                    text = tab.label,
                                    selected = activeTopTab == tab,
                                    largeNav = true,
                                    onClick = {
                                        activeTopTab = tab
                                        if (tab == HomeTopTab.HOME) scope.launch { loadHomeWithSwr() }
                                        if (tab == HomeTopTab.HISTORY) scope.launch { loadHistoryList() }
                                        if (tab == HomeTopTab.SERVERS) scope.launch { loadServersList() }
                                    },
                                    modifier = Modifier
                                        .focusRequester(tabReq)
                                        .focusProperties {
                                            if (leftReq != null) left = leftReq
                                            if (rightReq != null) right = rightReq
                                        }
                                        .onFocusChanged { st ->
                                            // Focus switches content immediately (no OK needed).
                                            // Safe against up-from-content mis-jumps: the Row's
                                            // focusProperties.enter redirects to the active tab.
                                            // v0.5.15: during focus-restore the system may land focus on
                                            // the first chip (HOME); switching then caused the visible
                                            // "jump home then back" flash. Ignore tab switches until
                                            // restore finishes (bounded, always released).
                                            if (st.isFocused && activeTopTab != tab && !pendingFocusRestore) {
                                                activeTopTab = tab
                                                if (tab == HomeTopTab.HISTORY) scope.launch { loadHistoryList() }
                                                if (tab == HomeTopTab.SERVERS) scope.launch { loadServersList() }
                                            }
                                        }
                                )
                            }
                        }
                    }
                }

                if (isOfflineCacheMode && activeTopTab == HomeTopTab.HOME) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .clip(RoundedCornerShape(FloxTokens.RadiusSmall))
                            .background(palette.surface)
                            .border(1.dp, FloxColors.RatingGold.copy(alpha = 0.4f), RoundedCornerShape(FloxTokens.RadiusSmall))
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "离线缓存模式：当前展示上次缓存的首页内容",
                            style = MaterialTheme.typography.labelMedium,
                            color = FloxColors.RatingGold
                        )
                        FloxChip(text = "重试刷新", onClick = { scope.launch { loadHomeWithSwr() } })
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Tab Content Area — instant switch on focus, ZERO intermediate screens!
                when (activeTopTab) {
                    HomeTopTab.HOME -> {
                        ProvideVerticalTvScroll {
                            LazyColumn(
                                state = verticalListState,
                                verticalArrangement = Arrangement.spacedBy(if (isPhoneLayout()) 16.dp else 24.dp),
                                contentPadding = PaddingValues(top = 4.dp, bottom = if (isPhoneLayout()) 88.dp else 56.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (accounts.isNotEmpty()) {
                                    item(key = "home_server_selector") {
                                        ProvideHorizontalTvScroll {
                                            LazyRow(
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                items(accounts, key = { "home_srv_${it.id}" }) { acc ->
                                                    val isCurrent = acc.id == activeAccountId
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        serverIcons[acc.id]?.let { iconUrl ->
                                                            coil.compose.AsyncImage(
                                                                model = iconUrl,
                                                                contentDescription = acc.serverName,
                                                                modifier = Modifier.size(22.dp)
                                                            )
                                                        }
                                                    FloxChip(
                                                        text = if (isCurrent) "● ${acc.serverName}" else acc.serverName,
                                                        selected = isCurrent,
                                                        onClick = {
                                                            if (!isCurrent) {
                                                                scope.launch {
                                                                    authRepository.switchAccount(acc.id)
                                                                }
                                                            }
                                                        }
                                                    )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (heroItems.isNotEmpty()) {
                                    item(key = "hero_carousel") {
                                        HeroCarouselBanner(
                                            items = heroItems,
                                            selectedIndex = heroIndex,
                                            onSelectIndex = { idx ->
                                                heroIndex = idx
                                                focusedItem = heroItems.getOrNull(idx)
                                            },
                                            onPlayClick = { item ->
                                                lastOpenedSectionId = "hero"
                                                lastOpenedItemId = item.id
                                                onDirectPlay(item)
                                            },
                                            onDetailClick = { item ->
                                                lastOpenedSectionId = "hero"
                                                lastOpenedItemId = item.id
                                                onOpenDetails(item)
                                            },
                                            autoAdvanceSec = settings.heroCarouselIntervalSec
                                        )
                                    }
                                }

                                if (sections.isEmpty()) {
                                    item(key = "empty_home") {
                                        if (homeLoading) {
                                            SkeletonRow(title = "正在加载媒体内容…")
                                        } else {
                                            ErrorRetryView(
                                                message = homeError ?: "当前服务器暂无可展示的媒体内容，请检查服务器媒体库或切换服务器",
                                                onRetry = { scope.launch { loadHomeWithSwr() } }
                                            )
                                        }
                                    }
                                }

                                items(sections, key = { it.id }) { section ->
                                    when {
                                        section.isChartRow -> {
                                            if (section.chartItems.isNotEmpty()) {
                                                ChartRow(
                                                    title = section.title,
                                                    items = section.chartItems,
                                                    onChartClick = { chart ->
                                                        scope.launch {
                                                            val matches = runCatching { embyRepository.searchItems(chart.title) }.getOrDefault(emptyList())
                                                            val matched = matches.firstOrNull { cand ->
                                                                cand.title.equals(chart.title, ignoreCase = true) &&
                                                                    (chart.year == null || cand.year == null || cand.year == chart.year)
                                                            } ?: matches.firstOrNull { cand ->
                                                                cand.title.contains(chart.title, ignoreCase = true) ||
                                                                    chart.title.contains(cand.title, ignoreCase = true)
                                                            }
                                                            if (matched != null) onOpenDetails(matched) else unmatchedChartModal = chart
                                                        }
                                                    },
                                                    onChartFocused = { chart ->
                                                        focusedItem = MediaItem(
                                                            id = chart.id,
                                                            title = chart.title,
                                                            type = MediaType.MOVIE,
                                                            overview = chart.overview,
                                                            year = chart.year,
                                                            posterUrl = chart.posterUrl,
                                                            backdropUrl = chart.posterUrl
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                        section.isLoading -> SkeletonRow(title = section.title)
                                        section.error != null -> {
                                            Column {
                                                Text(section.title, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                                                Spacer(Modifier.height(8.dp))
                                                ErrorRetryView(
                                                    message = section.error,
                                                    onRetry = {
                                                        updateSection(section.id) { it.copy(isLoading = true, error = null) }
                                                        scope.launch { loadHomeWithSwr() }
                                                    }
                                                )
                                            }
                                        }
                                        section.isResumeRow -> {
                                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                Text(
                                                    text = section.title,
                                                    style = MaterialTheme.typography.titleLarge,
                                                    color = palette.textPrimary
                                                )
                                                ProvideHorizontalTvScroll {
                                                    LazyRow(
                                                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                                                    ) {
                                                        items(section.items, key = { it.id }) { item ->
                                                            val cwRestoreReq = remember(item.id, lastOpenedItemId) {
                                                                if (lastOpenedItemId == item.id) FocusRequester() else null
                                                            }
                                                            var cwFocusLanded by remember(item.id, lastOpenedItemId) { mutableStateOf(false) }
                                                            LaunchedEffect(cwRestoreReq) {
                                                                if (cwRestoreReq != null) {
                                                                    delay(50L)
                                                                    for (attempt in 0 until 8) {
                                                                        runCatching { cwRestoreReq.requestFocus() }
                                                                        delay(45L)
                                                                        if (cwFocusLanded) break
                                                                    }
                                                                    lastOpenedItemId = null
                                                                    lastOpenedSectionId = null
                                                                    pendingFocusRestore = false
                                                                    HomeScreenStateCache.update(accountKey) {
                                                                        it.copy(lastOpenedSectionId = null, lastOpenedItemId = null)
                                                                    }
                                                                }
                                                            }
                                                            ContinueWatchingLandscapeCard(
                                                                item = item,
                                                                focusRequester = cwRestoreReq,
                                                                onClick = {
                                                                    lastOpenedSectionId = section.id
                                                                    lastOpenedItemId = item.id
                                                                    HomeScreenStateCache.update(accountKey) {
                                                                        it.copy(
                                                                            sections = sections,
                                                                            verticalIndex = verticalListState.firstVisibleItemIndex,
                                                                            verticalOffset = verticalListState.firstVisibleItemScrollOffset,
                                                                            lastOpenedSectionId = section.id,
                                                                            lastOpenedItemId = item.id
                                                                        )
                                                                    }
                                                                    onDirectPlay(item)
                                                                },
                                                                onLongClick = { actionTarget = it },
                                                                onFocused = { focusedItem = it; cwFocusLanded = true }
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        else -> {
                                            PosterRow(
                                                title = section.title,
                                                items = section.items,
                                                onItemClick = { item ->
                                                    lastOpenedSectionId = section.id
                                                    lastOpenedItemId = item.id
                                                    HomeScreenStateCache.update(accountKey) {
                                                        it.copy(
                                                            sections = sections,
                                                            verticalIndex = verticalListState.firstVisibleItemIndex,
                                                            verticalOffset = verticalListState.firstVisibleItemScrollOffset,
                                                            lastOpenedSectionId = section.id,
                                                            lastOpenedItemId = item.id
                                                        )
                                                    }
                                                    onOpenDetails(item)
                                                },
                                                onItemLongClick = { item -> actionTarget = item },
                                                onItemFocused = { item -> focusedItem = item },
                                                restoreFocusItemId = if (lastOpenedSectionId == null || lastOpenedSectionId == section.id) lastOpenedItemId else null,
                                                onFocusRestored = {
                                                    lastOpenedItemId = null
                                                    lastOpenedSectionId = null
                                                    pendingFocusRestore = false
                                                    HomeScreenStateCache.update(accountKey) {
                                                        it.copy(lastOpenedSectionId = null, lastOpenedItemId = null)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 媒体库 Tab = Full Emby Server Management (SenPlayer Gradient Cards, NO mixed movie rows)
                    HomeTopTab.SERVERS -> {
                        ProvideVerticalTvScroll {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                contentPadding = PaddingValues(top = 6.dp, bottom = 48.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                item(key = "servers_header") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("Emby 服务器管理", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                                            Text(
                                                text = "共 ${accounts.size} 台服务器 · 点击切换首页数据源，重启自动记忆",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = palette.textSecondary
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            FloxButton(text = "+ 添加服务器", primary = true, onClick = onAddServer)
                                            FloxButton(
                                                text = if (testingAccountIds.isNotEmpty()) "测速中..." else "全部线路测速",
                                                enabled = accounts.isNotEmpty() && testingAccountIds.isEmpty(),
                                                onClick = {
                                                    scope.launch {
                                                        testingAccountIds = accounts.map { it.id }.toSet()
                                                        serverActionNotice = "正在原地测速全部服务器线路..."
                                                        accounts.forEach { acc ->
                                                            runCatching { authRepository.testAllRoutes(acc.id, autoSelectFastest = false) }
                                                        }
                                                        loadServersList()
                                                        testingAccountIds = emptySet()
                                                        serverActionNotice = "全部线路测速完成，延迟结果已更新"
                                                    }
                                                }
                                            )
                                            FloxButton(text = "管理线路", onClick = onOpenRoutes)
                                        }
                                    }
                                }

                                serverActionNotice?.let { notice ->
                                    item(key = "server_notice") {
                                        Text(notice, style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                                    }
                                }

                                if (accounts.isEmpty()) {
                                    item(key = "servers_empty") {
                                        EmptyStateView("尚未添加 Emby 服务器，点击右上角「+ 添加服务器」开始使用")
                                    }
                                } else {
                                    items(accounts, key = { it.id }) { acc ->
                                        val isActive = acc.id == activeAccountId
                                        val isTestingThis = acc.id in testingAccountIds
                                        val accRoutes = routesMap[acc.id].orEmpty()
                                        val activeRoute = accRoutes.firstOrNull { it.isSelected } ?: accRoutes.firstOrNull()

                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(20.dp))
                                                .background(palette.surface)
                                                .border(
                                                    width = if (isActive) 1.5.dp else 1.dp,
                                                    color = if (isActive) palette.borderFocus else palette.borderSubtle,
                                                    shape = RoundedCornerShape(20.dp)
                                                )
                                                .padding(22.dp),
                                            verticalArrangement = Arrangement.spacedBy(14.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(11.dp)
                                                                .clip(CircleShape)
                                                                .background(
                                                                    // v0.5.15: dot from real measured route state, not just active flag
                                                                    when {
                                                                        activeRoute?.lastAvailable == true && (activeRoute?.lastLatencyMs ?: -1L) > 0 -> FloxColors.WatchedGreen
                                                                        activeRoute != null && !activeRoute.lastAvailable && activeRoute.lastLatencyMs == 0L -> FloxColors.ErrorRed
                                                                        isActive && isOfflineCacheMode -> FloxColors.RatingGold
                                                                        else -> palette.textMuted
                                                                    }
                                                                )
                                                        )
                                                        Text(
                                                            text = acc.serverName.ifBlank { "Emby 服务器" },
                                                            style = MaterialTheme.typography.headlineMedium,
                                                            color = palette.textPrimary
                                                        )
                                                        if (isActive) {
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
                                                    }
                                                    Text(
                                                        text = "用户：${acc.displayName}  ·  地址：${activeRoute?.baseUrl ?: "-"}",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = palette.textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    val statsLine = buildList {
                                                        add("线路：${activeRoute?.label ?: "默认"}（共 ${accRoutes.size} 条）")
                                                        if (isActive) {
                                                            activeMediaCounts?.let { (movies, series) ->
                                                                add("电影 $movies 部 · 剧集 $series 部")
                                                            }
                                                        }
                                                    }.joinToString("  ·  ")
                                                    Text(
                                                        text = statsLine,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = palette.textSecondary
                                                    )
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                    FloxButton(
                                                        text = "进入",
                                                        primary = true,
                                                        onClick = {
                                                            scope.launch {
                                                                val ok = isActive || authRepository.switchAccount(acc.id) != null
                                                                if (ok) {
                                                                    serverActionNotice = "已进入「${acc.serverName}」首页"
                                                                    activeTopTab = HomeTopTab.HOME
                                                                } else {
                                                                    serverActionNotice = "进入「${acc.serverName}」失败：账号或登录状态不可用"
                                                                }
                                                            }
                                                        }
                                                    )
                                                    FloxButton(
                                                        text = if (isTestingThis) "测速中..." else "线路测速",
                                                        primary = isActive,
                                                        enabled = !isTestingThis,
                                                        onClick = {
                                                            scope.launch {
                                                                testingAccountIds = testingAccountIds + acc.id
                                                                val results = runCatching { authRepository.testAllRoutes(acc.id, autoSelectFastest = false) }.getOrNull()
                                                                loadServersList()
                                                                testingAccountIds = testingAccountIds - acc.id
                                                                val okCount = results?.count { it.lastAvailable } ?: 0
                                                                serverActionNotice = when {
                                                                    results == null -> "「${acc.serverName}」测速失败"
                                                                    okCount > 0 -> "「${acc.serverName}」测速完成：$okCount/${results.size} 条可用"
                                                                    else -> "「${acc.serverName}」全部线路不可达"
                                                                }
                                                            }
                                                        }
                                                    )
                                                    FloxButton(
                                                        text = "删除",
                                                        onClick = { deleteConfirmAccount = acc }
                                                    )
                                                }
                                            }

                                            // In-place Route List & Live Speed Test Results (v0.5.3 Req #14)
                                            if (accRoutes.isNotEmpty()) {
                                                ProvideHorizontalTvScroll {
                                                    LazyRow(
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                        contentPadding = PaddingValues(vertical = 2.dp)
                                                    ) {
                                                        items(accRoutes, key = { "srv_route_${it.id}" }) { route ->
                                                            val latencyText = when {
                                                                isTestingThis -> "测速中"
                                                                route.lastLatencyMs <= 0 && route.lastAvailable -> "未测速"
                                                                route.lastLatencyMs <= 0 -> "不可用/未测速"
                                                                else -> "可用 ${route.lastLatencyMs}ms"
                                                            }
                                                            FloxChip(
                                                                text = "${route.label} · $latencyText",
                                                                selected = route.isSelected,
                                                                onClick = {
                                                                    scope.launch {
                                                                        val switched = runCatching { authRepository.selectRoute(acc.id, route.id) }.getOrNull()
                                                                        loadServersList()
                                                                        serverActionNotice = if (switched != null) "已切换「${acc.serverName}」至线路「${route.label}」"
                                                                        else "切换被拒：线路不可达或服务器身份不符"
                                                                    }
                                                                }
                                                            )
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

                    // 播放记录 Tab = Recent Play History with progress bar
                    HomeTopTab.HISTORY -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("播放记录", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                                FloxChip(text = "刷新记录", onClick = { scope.launch { loadHistoryList() } })
                            }
                            when {
                                historyLoading -> {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(color = accent)
                                    }
                                }
                                historyError != null -> {
                                    ErrorRetryView(message = historyError!!, onRetry = { scope.launch { loadHistoryList() } })
                                }
                                historyRows.all { it.items.isEmpty() } -> {
                                    EmptyStateView("暂无播放记录，播放任意影片后将自动按服务器同步到这里")
                                }
                                else -> {
                                    ProvideVerticalTvScroll {
                                        LazyColumn(
                                            verticalArrangement = Arrangement.spacedBy(24.dp),
                                            contentPadding = PaddingValues(bottom = 48.dp),
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            items(historyRows, key = { "hist_srv_${it.accountId}" }) { row ->
                                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                    ) {
                                                        Text(
                                                            text = row.serverName,
                                                            style = MaterialTheme.typography.titleLarge,
                                                            color = palette.textPrimary
                                                        )
                                                        Text(
                                                            text = if (row.error != null) "（${row.error}）" else "（${row.items.size} 项）",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = palette.textSecondary
                                                        )
                                                    }
                                                    if (row.items.isEmpty()) {
                                                        Text(
                                                            text = "该服务器暂无播放记录",
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = palette.textSecondary
                                                        )
                                                    } else {
                                                        ProvideHorizontalTvScroll {
                                                            LazyRow(
                                                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                                                            ) {
                                                                items(row.items, key = { "${row.accountId}_${it.id}" }) { item ->
                                                                    ContinueWatchingLandscapeCard(
                                                                        item = item,
                                                                        onClick = {
                                                                            val overrideId = if (row.accountId != activeAccountId) row.accountId else null
                                                                            markRestorePoint(item)
                                                                            onDirectPlayFromAccount(item, overrideId)
                                                                        },
                                                                        onLongClick = { actionTarget = it }
                                                                    )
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

                    // 搜索 Tab = Direct Inline Search (NO intermediate button!)
                    // MITNC-1.0 v0.5.16: Flow-aligned collections/favorites tabs
                    HomeTopTab.COLLECTIONS -> {
                        if (collectionItems.isEmpty()) {
                            EmptyStateView("暂无合集")
                        } else {
                            ProvideVerticalTvScroll {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(22.dp), contentPadding = PaddingValues(bottom = 48.dp), modifier = Modifier.fillMaxSize()) {
                                    item(key = "collections_row") {
                                        PosterRow("合集（${collectionItems.size}）", collectionItems, onItemClick = { markRestorePoint(it); onOpenDetails(it) }, onItemLongClick = { actionTarget = it })
                                    }
                                }
                            }
                        }
                    }

                    HomeTopTab.FAVORITES -> {
                        if (favoriteItems.isEmpty()) {
                            EmptyStateView("暂无收藏")
                        } else {
                            ProvideVerticalTvScroll {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(22.dp), contentPadding = PaddingValues(bottom = 48.dp), modifier = Modifier.fillMaxSize()) {
                                    item(key = "favorites_row") {
                                        PosterRow("收藏（${favoriteItems.size}）", favoriteItems, onItemClick = { markRestorePoint(it); onOpenDetails(it) }, onItemLongClick = { actionTarget = it })
                                    }
                                }
                            }
                        }
                    }

                    HomeTopTab.SEARCH -> {
                        ProvideStableFormScroll {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FloxTextFieldWithQr(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        label = "输入片名 / 剧名关键词（支持遥控器与手机扫码输入）",
                                        onQrValueSubmitted = { submitted -> executeInlineSearch(submitted) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    FloxButton(
                                        text = if (searchLoading) "搜索中..." else "搜索",
                                        primary = true,
                                        enabled = !searchLoading && searchQuery.isNotBlank(),
                                        onClick = { executeInlineSearch(searchQuery) }
                                    )
                                }

                                when {
                                    searchLoading -> {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(color = accent)
                                        }
                                    }
                                    searchError != null -> {
                                        ErrorRetryView(message = searchError!!, onRetry = { executeInlineSearch(searchQuery) })
                                    }
                                    hasSearched && searchResults.isEmpty() -> {
                                        EmptyStateView("未找到与「$searchQuery」匹配的电影或剧集")
                                    }
                                    searchResults.isNotEmpty() -> {
                                        val movies = remember(searchResults) { searchResults.filter { it.type == MediaType.MOVIE } }
                                        val series = remember(searchResults) { searchResults.filter { it.type == MediaType.SERIES } }
                                        val episodes = remember(searchResults) { searchResults.filter { it.type == MediaType.EPISODE } }
                                        ProvideVerticalTvScroll {
                                            LazyColumn(
                                                verticalArrangement = Arrangement.spacedBy(22.dp),
                                                contentPadding = PaddingValues(bottom = 48.dp),
                                                modifier = Modifier.fillMaxSize()
                                            ) {
                                                if (movies.isNotEmpty()) {
                                                    item(key = "s_movies") {
                                                        PosterRow("电影（${movies.size}）", movies, onItemClick = { markRestorePoint(it); onOpenDetails(it) }, onItemLongClick = { actionTarget = it })
                                                    }
                                                }
                                                if (series.isNotEmpty()) {
                                                    item(key = "s_series") {
                                                        PosterRow("剧集（${series.size}）", series, onItemClick = { markRestorePoint(it); onOpenDetails(it) }, onItemLongClick = { actionTarget = it })
                                                    }
                                                }
                                                if (episodes.isNotEmpty()) {
                                                    item(key = "s_episodes") {
                                                        PosterRow("单集（${episodes.size}）", episodes, onItemClick = { markRestorePoint(it); onDirectPlay(it) }, onItemLongClick = { actionTarget = it })
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    else -> {
                                        EmptyStateView("输入关键词或点击右侧「扫码输入」用手机快捷搜索影片（自动分类展示电影/剧集/单集）")
                                    }
                                }
                            }
                        }
                    }

                    // 设置 Tab = Direct Inline Settings L1/L2 (NO intermediate screen!)
                    HomeTopTab.SETTINGS -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            settingsTabContent { subActive ->
                                settingsSubPageActive = subActive
                            }
                        }
                    }
                }
            }
        }

        // Delete Server Confirmation Dialog
        deleteConfirmAccount?.let { targetAcc ->
            Dialog(onDismissRequest = { deleteConfirmAccount = null }) {
                Column(
                    modifier = Modifier
                        .width(460.dp)
                        .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
                        .background(palette.surface)
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(FloxTokens.RadiusLarge))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("确认删除服务器？", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                    Text(
                        text = "将移除「${targetAcc.serverName} (${targetAcc.username})」及其关联线路，本地不会删除服务器上的任何影片文件。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FloxButton(
                            text = "确认删除",
                            primary = true,
                            onClick = {
                                val delId = targetAcc.id
                                deleteConfirmAccount = null
                                scope.launch {
                                    authRepository.deleteAccount(delId)
                                    loadServersList()
                                    serverActionNotice = "已移除服务器「${targetAcc.serverName}」"
                                }
                            }
                        )
                        FloxButton(text = "取消", onClick = { deleteConfirmAccount = null })
                    }
                }
            }
        }

        actionTarget?.let { target ->
            MediaActionDialog(
                item = target,
                onDismiss = { actionTarget = null },
                onOpenDetails = { onOpenDetails(target) },
                onPlay = { onDirectPlay(target) },
                onToggleFavorite = {
                    scope.launch {
                        val nextFav = !target.isFavorite
                        runCatching { embyRepository.setFavorite(target.id, nextFav) }.onSuccess { confirmed ->
                            mutateItemInSections(target.id) { it.copy(isFavorite = confirmed) }
                        }
                    }
                },
                onTogglePlayed = {
                    scope.launch {
                        val nextPlayed = !target.played
                        runCatching { embyRepository.setPlayed(target.id, nextPlayed) }.onSuccess { confirmed ->
                            mutateItemInSections(target.id) { it.copy(played = confirmed) }
                        }
                    }
                }
            )
        }

        unmatchedChartModal?.let { chart ->
            val closeFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }
            Dialog(onDismissRequest = { unmatchedChartModal = null }) {
                Row(
                    modifier = Modifier
                        .width(620.dp)
                        .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
                        .background(palette.surface)
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(FloxTokens.RadiusLarge))
                        .padding(24.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(150.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
                            .background(palette.surfaceElevated)
                    ) {
                        if (!chart.posterUrl.isNullOrBlank()) {
                            SubcomposeAsyncImage(
                                model = chart.posterUrl,
                                contentDescription = chart.title,
                                contentScale = ContentScale.Crop,
                                error = { PosterPlaceholder(chart.title) },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            PosterPlaceholder(chart.title)
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(chart.title, style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary, maxLines = 2)
                        val meta = listOfNotNull(
                            chart.sourceLabel,
                            chart.year?.toString(),
                            chart.rating?.let { "评分 $it" }
                        ).joinToString(" · ")
                        Text(meta, style = MaterialTheme.typography.labelLarge, color = FloxColors.RatingGold)
                        Text(
                            text = chart.overview.ifBlank { "当前 Emby 媒体库未收录该作品，仅展示外部榜单资料。" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "提示：当前媒体库未匹配到同名影片",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textMuted
                        )
                        Spacer(Modifier.height(4.dp))
                        FloxButton(
                            text = "关闭",
                            primary = true,
                            onClick = { unmatchedChartModal = null },
                            modifier = Modifier.focusRequester(closeFocus)
                        )
                    }
                }
            }
        }
        if (isPhoneLayout()) {
            PhoneBottomNav(
                selectedKey = activeTopTab.name,
                onSelect = { key ->
                    val tab = HomeTopTab.valueOf(key)
                    activeTopTab = tab
                    if (tab == HomeTopTab.HOME) scope.launch { loadHomeWithSwr() }
                    if (tab == HomeTopTab.HISTORY) scope.launch { loadHistoryList() }
                    if (tab == HomeTopTab.SERVERS) scope.launch { loadServersList() }
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}

@Composable
private fun ChartRow(
    title: String,
    items: List<ChartItemModel>,
    onChartClick: (ChartItemModel) -> Unit,
    onChartFocused: (ChartItemModel) -> Unit
) {
    val palette = LocalFloxPalette.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = palette.textPrimary,
            modifier = Modifier.padding(bottom = 10.dp)
        )
        ProvideHorizontalTvScroll {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp)
            ) {
                items(items, key = { it.id }) { chart ->
                    Column(modifier = Modifier.width(156.dp)) {
                        FloxClickableSurface(
                            onClick = { onChartClick(chart) },
                            shape = RoundedCornerShape(FloxTokens.RadiusMedium),
                            containerColor = palette.surfaceElevated,
                            focusedContainerColor = palette.surfaceElevated,
                            borderColor = palette.borderSubtle,
                            focusedBorderColor = palette.borderFocus,
                            onFocusedChanged = { if (it) onChartFocused(chart) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(2f / 3f)
                        ) {
                            if (!chart.posterUrl.isNullOrBlank()) {
                                SubcomposeAsyncImage(
                                    model = chart.posterUrl,
                                    contentDescription = chart.title,
                                    contentScale = ContentScale.Crop,
                                    error = { PosterPlaceholder(chart.title) },
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                PosterPlaceholder(chart.title)
                            }
                            chart.rating?.let { r ->
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color.Black.copy(alpha = 0.76f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("★ $r", style = MaterialTheme.typography.labelSmall, color = FloxColors.RatingGold)
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = chart.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
