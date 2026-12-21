package com.flox.tv.feature.library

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flox.tv.core.data.EmbyRepository
import com.flox.tv.core.data.LibraryFilterMode
import com.flox.tv.core.data.LibrarySortBy
import com.flox.tv.core.data.LibraryView
import com.flox.tv.core.data.MediaItem
import com.flox.tv.core.data.MediaType
import com.flox.tv.core.ui.BackdropLayer
import com.flox.tv.core.ui.EmptyStateView
import com.flox.tv.core.ui.ErrorRetryView
import com.flox.tv.core.ui.FloxButton
import com.flox.tv.core.ui.FloxChip
import com.flox.tv.core.ui.FloxTextFieldWithQr
import com.flox.tv.core.ui.FloxClickableSurface
import com.flox.tv.core.ui.ProvideHorizontalTvScroll
import com.flox.tv.core.ui.ProvideVerticalTvScroll
import com.flox.tv.core.ui.CinemaBackground
import com.flox.tv.core.ui.FloxColors
import com.flox.tv.core.ui.LocalAccentColor
import com.flox.tv.core.ui.LocalFloxPalette
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import com.flox.tv.core.ui.MediaActionDialog
import com.flox.tv.core.ui.OverscanBox
import com.flox.tv.core.ui.isPhoneLayout
import com.flox.tv.core.ui.PosterCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LibraryListScreen(
    embyRepository: EmbyRepository,
    overscanPercent: Int,
    serverName: String = "Emby 服务器",
    routeLabel: String = "默认线路",
    onOpenRoutes: () -> Unit = {},
    onOpenLibrary: (LibraryView) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val accent = LocalAccentColor.current
    val palette = LocalFloxPalette.current
    BackHandler { onBack() }
    var libraries by remember { mutableStateOf<List<LibraryView>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    fun load() {
        isLoading = true
        error = null
        scope.launch {
            runCatching { embyRepository.getLibraries() }.fold(
                onSuccess = { libraries = it; isLoading = false },
                onFailure = { error = "加载媒体库失败：${it.message}"; isLoading = false }
            )
        }
    }

    LaunchedEffect(Unit) { load() }

    CinemaBackground {
        OverscanBox(overscanPercent = overscanPercent) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    FloxButton(text = "返回", onClick = onBack)
                    Text("资源库", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(16.dp))

                // SenPlayer-style tinted gradient server card with inline route switcher
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(accent.copy(alpha = 0.28f), palette.surfaceElevated)
                            )
                        )
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("E", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(serverName, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                                    // Real status from the actual library load, never hardcoded.
                                    val statusColor = when {
                                        error != null -> Color(0xFFE5484D)
                                        isLoading -> palette.textSecondary
                                        else -> FloxColors.WatchedGreen
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(statusColor)
                                    )
                                    Text(
                                        when {
                                            error != null -> "离线"
                                            isLoading -> "检测中"
                                            else -> "在线"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor
                                    )
                                }
                                Text(
                                    text = "当前线路：$routeLabel · 共 ${libraries.size} 个媒体库",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.textSecondary
                                )
                            }
                        }
                        FloxButton(text = "切换线路", onClick = onOpenRoutes)
                    }
                }
                Spacer(Modifier.height(18.dp))

                when {
                    error != null -> ErrorRetryView(error!!, onRetry = ::load)
                    !isLoading && libraries.isEmpty() -> EmptyStateView("该账号下暂无可见媒体库")
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (isPhoneLayout()) 3 else 4),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                            contentPadding = PaddingValues(4.dp)
                        ) {
                            itemsIndexed(libraries, key = { _, lib -> lib.id }) { _, lib ->
                                FloxClickableSurface(
                                    onClick = { onOpenLibrary(lib) },
                                    shape = RoundedCornerShape(12.dp),
                                    containerColor = FloxColors.SurfaceElevated,
                                    focusedContainerColor = Color.White,
                                    contentColor = Color.White,
                                    focusedContentColor = FloxColors.Background,
                                    borderColor = FloxColors.BorderSubtle,
                                    focusedBorderColor = accent,
                                    focusedScale = 1.05f,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(112.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(18.dp),
                                        contentAlignment = Alignment.BottomStart
                                    ) {
                                        Column {
                                            Text(
                                                text = lib.name,
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = lib.collectionType.ifBlank { "混合媒体" }.uppercase(),
                                                style = MaterialTheme.typography.labelMedium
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

@Composable
fun LibraryDetailScreen(
    embyRepository: EmbyRepository,
    libraryId: String,
    libraryName: String,
    collectionType: String,
    overscanPercent: Int,
    onOpenDetails: (MediaItem) -> Unit,
    onDirectPlay: (MediaItem) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var filterMode by remember(libraryId) { mutableStateOf(LibraryFilterMode.ALL) }
    var sortBy by remember(libraryId) { mutableStateOf(LibrarySortBy.DATE_CREATED) }
    var prefsLoaded by remember(libraryId) { mutableStateOf(false) }

    var items by remember(libraryId) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var totalCount by remember(libraryId) { mutableIntStateOf(0) }
    var isLoading by remember(libraryId) { mutableStateOf(true) }
    var isLoadingMore by remember(libraryId) { mutableStateOf(false) }
    var error by remember(libraryId) { mutableStateOf<String?>(null) }
    var actionTarget by remember { mutableStateOf<MediaItem?>(null) }
    BackHandler { if (actionTarget != null) actionTarget = null else onBack() }

    val supported = collectionType.lowercase() in setOf("movies", "tvshows", "boxsets", "homevideos", "mixed", "")

    fun loadPage(startIndex: Int, activeFilter: LibraryFilterMode = filterMode, activeSort: LibrarySortBy = sortBy) {
        if (!supported) {
            isLoading = false
            return
        }
        if (startIndex == 0) isLoading = true else isLoadingMore = true
        error = null
        scope.launch {
            runCatching {
                embyRepository.getLibraryItems(
                    parentId = libraryId,
                    collectionType = collectionType,
                    filterMode = activeFilter,
                    sortBy = activeSort,
                    startIndex = startIndex,
                    limit = 60
                )
            }.fold(
                onSuccess = { page ->
                    items = if (startIndex == 0) page.items else items + page.items
                    totalCount = page.totalCount
                    isLoading = false
                    isLoadingMore = false
                },
                onFailure = {
                    error = "加载媒体库条目失败：${it.message}"
                    isLoading = false
                    isLoadingMore = false
                }
            )
        }
    }

    LaunchedEffect(libraryId) {
        val (savedFilter, savedSort) = embyRepository.getLibraryFilterPref(libraryId)
        filterMode = savedFilter
        sortBy = savedSort
        prefsLoaded = true
        loadPage(0, savedFilter, savedSort)
    }

    CinemaBackground {
        OverscanBox(overscanPercent = overscanPercent) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    FloxButton(text = "返回", onClick = onBack)
                    Text(
                        text = if (totalCount > 0) "$libraryName（共 $totalCount 项）" else libraryName,
                        style = MaterialTheme.typography.headlineMedium
                    )
                }

                if (supported && prefsLoaded) {
                    Spacer(Modifier.height(14.dp))
                    // Filter chips (persisted per library)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("筛选：", style = MaterialTheme.typography.labelMedium, color = FloxColors.TextMuted)
                        LibraryFilterMode.entries.forEach { mode ->
                            FloxChip(
                                text = mode.label,
                                selected = filterMode == mode,
                                onClick = {
                                    if (filterMode != mode) {
                                        filterMode = mode
                                        scope.launch { embyRepository.saveLibraryFilterPref(libraryId, mode, sortBy) }
                                        loadPage(0, mode, sortBy)
                                    }
                                }
                            )
                        }
                        Spacer(Modifier.padding(horizontal = 8.dp))
                        Text("排序：", style = MaterialTheme.typography.labelMedium, color = FloxColors.TextMuted)
                        LibrarySortBy.entries.forEach { sort ->
                            FloxChip(
                                text = sort.label,
                                selected = sortBy == sort,
                                onClick = {
                                    if (sortBy != sort) {
                                        sortBy = sort
                                        scope.launch { embyRepository.saveLibraryFilterPref(libraryId, filterMode, sort) }
                                        loadPage(0, filterMode, sort)
                                    }
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                when {
                    !supported -> EmptyStateView("当前媒体库类型（$collectionType）暂不支持视频网格浏览，后续版本将扩展支持。")
                    error != null && items.isEmpty() -> ErrorRetryView(error!!, onRetry = { loadPage(0) })
                    isLoading && items.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = LocalAccentColor.current)
                        }
                    }
                    !isLoading && items.isEmpty() -> EmptyStateView("当前筛选条件下暂无内容")
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (isPhoneLayout()) 3 else 5),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalArrangement = Arrangement.spacedBy(22.dp),
                            contentPadding = PaddingValues(8.dp)
                        ) {
                            itemsIndexed(items, key = { _, it -> it.id }) { index, item ->
                                if (index >= items.size - 10 && !isLoadingMore && items.size < totalCount) {
                                    LaunchedEffect(items.size) { loadPage(items.size) }
                                }
                                PosterCard(
                                    item = item,
                                    onClick = { onOpenDetails(item) },
                                    onLongClick = { actionTarget = it }
                                )
                            }
                        }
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
                        runCatching { embyRepository.setFavorite(target.id, !target.isFavorite) }.onSuccess { confirmed ->
                            items = items.map { if (it.id == target.id) it.copy(isFavorite = confirmed) else it }
                        }
                    }
                },
                onTogglePlayed = {
                    scope.launch {
                        runCatching { embyRepository.setPlayed(target.id, !target.played) }.onSuccess { confirmed ->
                            items = items.map { if (it.id == target.id) it.copy(played = confirmed) else it }
                        }
                    }
                }
            )
        }
    }
}

@Composable
fun CollectionsScreen(
    embyRepository: EmbyRepository,
    overscanPercent: Int,
    onOpenCollection: (MediaItem) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var collections by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    fun load() {
        isLoading = true
        error = null
        scope.launch {
            runCatching { embyRepository.getCollections() }.fold(
                onSuccess = { collections = it; isLoading = false },
                onFailure = { error = "加载合集失败：${it.message}"; isLoading = false }
            )
        }
    }

    LaunchedEffect(Unit) { load() }

    CinemaBackground {
        OverscanBox(overscanPercent = overscanPercent) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    FloxButton(text = "返回", onClick = onBack)
                    Text("合集（BoxSets）", style = MaterialTheme.typography.headlineMedium)
                }
                Spacer(Modifier.height(20.dp))

                when {
                    isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = LocalAccentColor.current)
                    }
                    error != null -> ErrorRetryView(error!!, onRetry = ::load)
                    collections.isEmpty() -> EmptyStateView("服务器中暂无合集")
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (isPhoneLayout()) 3 else 5),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalArrangement = Arrangement.spacedBy(22.dp),
                            contentPadding = PaddingValues(8.dp)
                        ) {
                            items(collections, key = { it.id }) { boxSet ->
                                PosterCard(
                                    item = boxSet,
                                    onClick = { onOpenCollection(boxSet) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CollectionDetailScreen(
    embyRepository: EmbyRepository,
    collectionId: String,
    collectionTitle: String,
    overscanPercent: Int,
    onOpenDetails: (MediaItem) -> Unit,
    onDirectPlay: (MediaItem) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var detail by remember(collectionId) { mutableStateOf<MediaItem?>(null) }
    var items by remember(collectionId) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var isLoading by remember(collectionId) { mutableStateOf(true) }
    var error by remember(collectionId) { mutableStateOf<String?>(null) }
    var actionTarget by remember { mutableStateOf<MediaItem?>(null) }
    BackHandler { if (actionTarget != null) actionTarget = null else onBack() }

    fun load() {
        isLoading = true
        error = null
        scope.launch {
            runCatching {
                detail = runCatching { embyRepository.getItemDetail(collectionId) }.getOrNull()
                embyRepository.getCollectionItems(collectionId)
            }.fold(
                onSuccess = { items = it; isLoading = false },
                onFailure = { error = "加载合集内容失败：${it.message}"; isLoading = false }
            )
        }
    }

    LaunchedEffect(collectionId) { load() }

    Box(modifier = Modifier.fillMaxSize()) {
        BackdropLayer(backdropUrl = detail?.backdropUrl ?: items.firstOrNull()?.backdropUrl)
        OverscanBox(overscanPercent = overscanPercent) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    FloxButton(text = "返回", onClick = onBack)
                    Text(
                        text = "${detail?.title ?: collectionTitle}（共 ${items.size} 部）",
                        style = MaterialTheme.typography.headlineMedium
                    )
                }
                if (!detail?.overview.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = detail!!.overview,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(0.75f)
                    )
                }
                Spacer(Modifier.height(18.dp))

                when {
                    isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = LocalAccentColor.current)
                    }
                    error != null -> ErrorRetryView(error!!, onRetry = ::load)
                    items.isEmpty() -> EmptyStateView("该合集中暂无条目")
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (isPhoneLayout()) 3 else 5),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalArrangement = Arrangement.spacedBy(22.dp),
                            contentPadding = PaddingValues(8.dp)
                        ) {
                            items(items, key = { it.id }) { item ->
                                PosterCard(
                                    item = item,
                                    onClick = { onOpenDetails(item) },
                                    onLongClick = { actionTarget = it }
                                )
                            }
                        }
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
                        runCatching { embyRepository.setFavorite(target.id, !target.isFavorite) }.onSuccess { confirmed ->
                            items = items.map { if (it.id == target.id) it.copy(isFavorite = confirmed) else it }
                        }
                    }
                },
                onTogglePlayed = {
                    scope.launch {
                        runCatching { embyRepository.setPlayed(target.id, !target.played) }.onSuccess { confirmed ->
                            items = items.map { if (it.id == target.id) it.copy(played = confirmed) else it }
                        }
                    }
                }
            )
        }
    }
}

@Composable
fun FavoritesScreen(
    embyRepository: EmbyRepository,
    overscanPercent: Int,
    onOpenDetails: (MediaItem) -> Unit,
    onDirectPlay: (MediaItem) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableStateOf("Movie,Series") }
    var items by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var actionTarget by remember { mutableStateOf<MediaItem?>(null) }
    BackHandler { if (actionTarget != null) actionTarget = null else onBack() }

    fun load(types: String = selectedTab) {
        isLoading = true
        error = null
        scope.launch {
            runCatching { embyRepository.getFavoriteItems(includeItemTypes = types, limit = 120) }.fold(
                onSuccess = { items = it; isLoading = false },
                onFailure = { error = "加载收藏列表失败：${it.message}"; isLoading = false }
            )
        }
    }

    LaunchedEffect(selectedTab) { load(selectedTab) }

    CinemaBackground {
        OverscanBox(overscanPercent = overscanPercent) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    FloxButton(text = "返回", onClick = onBack)
                    Text("我的收藏", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.padding(horizontal = 6.dp))
                    FloxChip(text = "全部", selected = selectedTab == "Movie,Series", onClick = { selectedTab = "Movie,Series" })
                    FloxChip(text = "电影", selected = selectedTab == "Movie", onClick = { selectedTab = "Movie" })
                    FloxChip(text = "剧集", selected = selectedTab == "Series", onClick = { selectedTab = "Series" })
                }
                Spacer(Modifier.height(20.dp))

                when {
                    isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = LocalAccentColor.current)
                    }
                    error != null -> ErrorRetryView(error!!, onRetry = { load() })
                    items.isEmpty() -> EmptyStateView("暂无收藏影片，长按任意海报或进入详情页即可收藏")
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (isPhoneLayout()) 3 else 5),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalArrangement = Arrangement.spacedBy(22.dp),
                            contentPadding = PaddingValues(8.dp)
                        ) {
                            items(items, key = { it.id }) { item ->
                                PosterCard(
                                    item = item,
                                    onClick = { onOpenDetails(item) },
                                    onLongClick = { actionTarget = it }
                                )
                            }
                        }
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
                        runCatching { embyRepository.setFavorite(target.id, !target.isFavorite) }.onSuccess { confirmed ->
                            items = if (!confirmed) {
                                items.filterNot { it.id == target.id }
                            } else {
                                items.map { if (it.id == target.id) it.copy(isFavorite = true) else it }
                            }
                        }
                    }
                },
                onTogglePlayed = {
                    scope.launch {
                        runCatching { embyRepository.setPlayed(target.id, !target.played) }.onSuccess { confirmed ->
                            items = items.map { if (it.id == target.id) it.copy(played = confirmed) else it }
                        }
                    }
                }
            )
        }
    }
}

@Composable
fun SearchScreen(
    embyRepository: EmbyRepository,
    overscanPercent: Int,
    onOpenDetails: (MediaItem) -> Unit,
    onOpenCollection: (MediaItem) -> Unit,
    onDirectPlay: (MediaItem) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val accent = LocalAccentColor.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var history by remember { mutableStateOf<List<String>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var actionTarget by remember { mutableStateOf<MediaItem?>(null) }
    BackHandler { if (actionTarget != null) actionTarget = null else onBack() }

    LaunchedEffect(Unit) {
        history = embyRepository.getSearchHistory()
    }

    // 350ms debounced search
    LaunchedEffect(query) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            results = emptyList()
            error = null
            isSearching = false
            return@LaunchedEffect
        }
        delay(350L)
        isSearching = true
        error = null
        runCatching { embyRepository.searchItems(clean) }.fold(
            onSuccess = { list ->
                results = list
                isSearching = false
            },
            onFailure = { e ->
                error = "搜索失败：${e.message}"
                isSearching = false
            }
        )
    }

    fun commitSearchHistory(term: String) {
        val clean = term.trim()
        if (clean.isNotEmpty()) {
            scope.launch {
                embyRepository.addSearchHistory(clean)
                history = embyRepository.getSearchHistory()
            }
        }
    }

    CinemaBackground {
        OverscanBox(overscanPercent = overscanPercent) {
            Column(modifier = Modifier.fillMaxSize()) {
                val searchPalette = LocalFloxPalette.current
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FloxButton(text = "返回", onClick = onBack)
                    Text("搜索", style = MaterialTheme.typography.headlineMedium, color = searchPalette.textPrimary, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FloxTextFieldWithQr(
                        value = query,
                        onValueChange = { query = it },
                        label = "搜索电影、剧集、分集或合集",
                        placeholder = "支持遥控器输入法或手机扫码输入",
                        onQrValueSubmitted = { commitSearchHistory(it) },
                        modifier = Modifier.weight(1f)
                    )
                    if (query.isNotBlank()) {
                        FloxButton(text = "清空", onClick = { query = "" })
                    }
                }

                if (history.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("历史：", style = MaterialTheme.typography.labelMedium, color = FloxColors.TextMuted)
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(history) { h ->
                                FloxChip(text = h, selected = query == h, onClick = { query = h })
                            }
                        }
                        FloxChip(
                            text = "清空历史",
                            onClick = {
                                scope.launch {
                                    embyRepository.clearSearchHistory()
                                    history = emptyList()
                                }
                            }
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                when {
                    query.isBlank() -> EmptyStateView("请输入关键词开始全局搜索")
                    isSearching -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = accent)
                    }
                    error != null -> ErrorRetryView(error!!, onRetry = { val q = query; query = ""; query = q })
                    results.isEmpty() -> EmptyStateView("未找到与「$query」匹配的媒体")
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (isPhoneLayout()) 3 else 5),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalArrangement = Arrangement.spacedBy(22.dp),
                            contentPadding = PaddingValues(8.dp)
                        ) {
                            items(results, key = { it.id }) { item ->
                                PosterCard(
                                    item = item,
                                    onClick = {
                                        commitSearchHistory(query)
                                        if (item.type == MediaType.BOXSET) onOpenCollection(item) else onOpenDetails(item)
                                    },
                                    onLongClick = { actionTarget = it }
                                )
                            }
                        }
                    }
                }
            }
        }

        actionTarget?.let { target ->
            MediaActionDialog(
                item = target,
                onDismiss = { actionTarget = null },
                onOpenDetails = {
                    commitSearchHistory(query)
                    if (target.type == MediaType.BOXSET) onOpenCollection(target) else onOpenDetails(target)
                },
                onPlay = {
                    commitSearchHistory(query)
                    onDirectPlay(target)
                },
                onToggleFavorite = {
                    scope.launch {
                        runCatching { embyRepository.setFavorite(target.id, !target.isFavorite) }.onSuccess { confirmed ->
                            results = results.map { if (it.id == target.id) it.copy(isFavorite = confirmed) else it }
                        }
                    }
                },
                onTogglePlayed = {
                    scope.launch {
                        runCatching { embyRepository.setPlayed(target.id, !target.played) }.onSuccess { confirmed ->
                            results = results.map { if (it.id == target.id) it.copy(played = confirmed) else it }
                        }
                    }
                }
            )
        }
    }
}
