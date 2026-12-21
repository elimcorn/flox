package com.flox.tv.feature.media

import androidx.activity.compose.BackHandler

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.flox.tv.core.data.CrossServerVersionModel
import com.flox.tv.core.data.EmbyRepository
import com.flox.tv.core.data.ExternalMetadataRepository
import com.flox.tv.core.data.ExternalRatingsModel
import com.flox.tv.core.data.MediaItem
import com.flox.tv.core.data.MediaSourceModel
import com.flox.tv.core.data.MediaType
import com.flox.tv.core.data.PersonModel
import com.flox.tv.core.data.TrailerModel
import com.flox.tv.core.data.UserSettings
import com.flox.tv.core.ui.BackdropLayer
import com.flox.tv.core.ui.EmptyStateView
import com.flox.tv.core.ui.ErrorRetryView
import com.flox.tv.core.ui.FloxButton
import com.flox.tv.core.ui.FloxChip
import com.flox.tv.core.ui.FloxClickableSurface
import com.flox.tv.core.ui.ProvideHorizontalTvScroll
import com.flox.tv.core.ui.FloxColors
import com.flox.tv.core.ui.FloxTokens
import com.flox.tv.core.ui.LocalAccentColor
import com.flox.tv.core.ui.LocalFloxPalette
import com.flox.tv.core.ui.PosterRow
import com.flox.tv.core.ui.OverscanBox
import com.flox.tv.core.ui.isPhoneLayout
import com.flox.tv.core.ui.PosterPlaceholder
import kotlinx.coroutines.launch

private data class CachedMediaDetailState(
    val item: MediaItem? = null,
    val seasons: List<MediaItem> = emptyList(),
    val selectedSeasonId: String? = null,
    val episodes: List<MediaItem> = emptyList(),
    val selectedEpisodeChunk: Int = 0,
    val verticalIndex: Int = 0,
    val verticalOffset: Int = 0,
    val lastPlayedEpisodeId: String? = null
)

private object MediaDetailStateCache {
    private val map = mutableMapOf<String, CachedMediaDetailState>()
    fun get(id: String): CachedMediaDetailState? = map[id]
    fun update(id: String, transform: (CachedMediaDetailState) -> CachedMediaDetailState) {
        map[id] = transform(map[id] ?: CachedMediaDetailState())
    }
}

private fun formatEpisodePlayTitle(seriesTitle: String, ep: MediaItem): String {
    val sPart = ep.seasonNumber?.let { if (it == 0) "特别篇" else "第${it}季" }
    val ePart = ep.episodeNumber?.takeIf { it > 0 }?.let { "第${it}集" }
    val se = listOfNotNull(sPart, ePart).joinToString(" ").takeIf { it.isNotBlank() }
    return listOfNotNull(seriesTitle.takeIf { it.isNotBlank() }, se, ep.title.takeIf { it.isNotBlank() })
        .distinct()
        .joinToString(" · ")
}

@Composable
fun MediaDetailScreen(
    embyRepository: EmbyRepository,
    externalMetadataRepository: ExternalMetadataRepository,
    settings: UserSettings,
    itemId: String,
    overscanPercent: Int,
    onPlayItem: (
        itemId: String,
        title: String,
        startMs: Long,
        nextEpisodeId: String?,
        mediaSourceId: String?,
        overrideAccountId: String?
    ) -> Unit,
    onOpenPerson: (personId: String, personName: String) -> Unit = { _, _ -> },
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val accent = LocalAccentColor.current
    val context = LocalContext.current

    val cachedDetail = remember(itemId) { MediaDetailStateCache.get(itemId) }
    var item by remember(itemId) { mutableStateOf(cachedDetail?.item) }
    var selectedSourceId by remember(itemId) { mutableStateOf<String?>(cachedDetail?.item?.mediaSources?.firstOrNull()?.id) }
    var selectedCrossServer by remember(itemId) { mutableStateOf<CrossServerVersionModel?>(null) }
    var crossServerVersions by remember(itemId) { mutableStateOf<List<CrossServerVersionModel>>(emptyList()) }
    var similarItems by remember(itemId) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var specialFeatures by remember(itemId) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var additionalParts by remember(itemId) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var externalRatings by remember(itemId) { mutableStateOf(ExternalRatingsModel()) }
    var localTrailers by remember(itemId) { mutableStateOf<List<TrailerModel>>(emptyList()) }
    var externalTrailerUrl by remember(itemId) { mutableStateOf<String?>(null) }
    var trailerToast by remember(itemId) { mutableStateOf<String?>(null) }

    var seasons by remember(itemId) { mutableStateOf(cachedDetail?.seasons ?: emptyList()) }
    var selectedSeasonId by remember(itemId) { mutableStateOf(cachedDetail?.selectedSeasonId) }
    var episodes by remember(itemId) { mutableStateOf(cachedDetail?.episodes ?: emptyList()) }
    var selectedEpisodeChunk by remember(itemId) { mutableIntStateOf(cachedDetail?.selectedEpisodeChunk ?: 0) }
    var lastPlayedEpisodeId by remember(itemId) { mutableStateOf(cachedDetail?.lastPlayedEpisodeId) }
    val detailListState = remember(itemId) {
        LazyListState(
            firstVisibleItemIndex = cachedDetail?.verticalIndex ?: 0,
            firstVisibleItemScrollOffset = cachedDetail?.verticalOffset ?: 0
        )
    }
    val playCtaFocus = remember { FocusRequester() }
    var isLoading by remember(itemId) { mutableStateOf(cachedDetail?.item == null) }
    var isEpisodesLoading by remember(itemId) { mutableStateOf(false) }
    var error by remember(itemId) { mutableStateOf<String?>(null) }

    BackHandler {
        onBack()
    }

    DisposableEffect(itemId) {
        onDispose {
            MediaDetailStateCache.update(itemId) {
                it.copy(
                    item = item,
                    seasons = seasons,
                    selectedSeasonId = selectedSeasonId,
                    episodes = episodes,
                    selectedEpisodeChunk = selectedEpisodeChunk,
                    verticalIndex = detailListState.firstVisibleItemIndex,
                    verticalOffset = detailListState.firstVisibleItemScrollOffset,
                    lastPlayedEpisodeId = lastPlayedEpisodeId
                )
            }
        }
    }

    fun loadEpisodes(seriesId: String, seasonId: String) {
        selectedSeasonId = seasonId
        selectedEpisodeChunk = 0
        isEpisodesLoading = true
        scope.launch {
            runCatching { embyRepository.getEpisodes(seriesId, seasonId) }.fold(
                onSuccess = { episodes = it; isEpisodesLoading = false },
                onFailure = { episodes = emptyList(); isEpisodesLoading = false }
            )
        }
    }

    fun loadDetail(silent: Boolean = false) {
        if (!silent && item == null) isLoading = true
        error = null
        scope.launch {
            runCatching { embyRepository.getItemDetail(itemId) }.fold(
                onSuccess = { rawDetail ->
                    item = rawDetail
                    val savedId = embyRepository.getSavedMediaSourceId(rawDetail.id)
                    selectedSourceId = rawDetail.mediaSources.firstOrNull { it.id == savedId }?.id
                        ?: rawDetail.mediaSources.firstOrNull()?.id
                    selectedCrossServer = null
                    isLoading = false

                    // Parallel Phase 3 enrichment: TMDB gap-fill, Douban/IMDb/RT ratings, Trailers, Cross-Server versions
                    launch {
                        val enriched = runCatching {
                            externalMetadataRepository.enrichFromTmdbIfNeeded(rawDetail, settings)
                        }.getOrDefault(rawDetail)
                        if (enriched != rawDetail) {
                            item = item?.copy(
                                posterUrl = item?.posterUrl ?: enriched.posterUrl,
                                backdropUrl = item?.backdropUrl ?: enriched.backdropUrl,
                                overview = item?.overview?.ifBlank { enriched.overview } ?: enriched.overview
                            )
                        }
                    }
                    launch {
                        externalRatings = runCatching {
                            externalMetadataRepository.getExternalRatings(rawDetail, settings)
                        }.getOrDefault(ExternalRatingsModel())
                    }
                    launch {
                        val locals = runCatching { embyRepository.getLocalTrailers(rawDetail.id) }.getOrDefault(emptyList())
                        localTrailers = locals
                        if (locals.isEmpty()) {
                            val remote = rawDetail.remoteTrailerUrls.firstOrNull()
                                ?: runCatching { externalMetadataRepository.findExternalTrailerUrl(rawDetail, settings) }.getOrNull()
                            externalTrailerUrl = remote
                        }
                    }
                    launch {
                        crossServerVersions = runCatching { embyRepository.findCrossServerVersions(rawDetail) }.getOrDefault(emptyList())
                    }
                    launch {
                        similarItems = runCatching { embyRepository.getSimilarItems(rawDetail.id, limit = 18) }.getOrDefault(emptyList())
                    }
                    launch {
                        // MITNC-1.0 v0.5.16: SpecialFeatures / AdditionalParts
                        specialFeatures = runCatching { embyRepository.getSpecialFeatures(rawDetail.id) }.getOrDefault(emptyList())
                        additionalParts = runCatching { embyRepository.getAdditionalParts(rawDetail.id) }.getOrDefault(emptyList())
                    }

                    if (rawDetail.type == MediaType.SERIES) {
                        runCatching { embyRepository.getSeasons(rawDetail.id) }.onSuccess { sList ->
                            seasons = sList
                            val targetSeason = sList.firstOrNull { it.id == selectedSeasonId } ?: sList.firstOrNull()
                            if (targetSeason != null) {
                                if (episodes.isEmpty() || selectedSeasonId != targetSeason.id) {
                                    loadEpisodes(rawDetail.id, targetSeason.id)
                                } else {
                                    scope.launch {
                                        runCatching { embyRepository.getEpisodes(rawDetail.id, targetSeason.id) }
                                            .onSuccess { if (it.isNotEmpty()) episodes = it }
                                    }
                                }
                            }
                        }
                    }
                },
                onFailure = {
                    error = "加载影片详情失败：${it.message}"
                    isLoading = false
                }
            )
        }
    }

    LaunchedEffect(itemId) {
        if (cachedDetail?.item != null) {
            kotlinx.coroutines.delay(500L)
            loadDetail(silent = true)
        } else {
            loadDetail(silent = false)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        BackdropLayer(backdropUrl = item?.backdropUrl ?: item?.posterUrl)

        OverscanBox(overscanPercent = overscanPercent) {
            when {
                isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = accent)
                    }
                }
                error != null -> {
                    ErrorRetryView(error!!, onRetry = ::loadDetail)
                }
                item != null -> {
                    val detail = item!!
                    LaunchedEffect(detail.id, episodes, lastPlayedEpisodeId) {
                        val targetEpId = lastPlayedEpisodeId
                        if (targetEpId == null) {
                            runCatching { playCtaFocus.requestFocus() }
                        } else if (episodes.isNotEmpty()) {
                            val epPos = episodes.indexOfFirst { it.id == targetEpId }
                            if (epPos >= 0) {
                                val targetChunk = epPos / 20
                                if (selectedEpisodeChunk != targetChunk) {
                                    selectedEpisodeChunk = targetChunk
                                }
                            } else {
                                lastPlayedEpisodeId = null
                                runCatching { playCtaFocus.requestFocus() }
                            }
                        }
                    }
                    val activeSource: MediaSourceModel? = detail.mediaSources.firstOrNull { it.id == selectedSourceId }
                        ?: detail.mediaSources.firstOrNull()
                    val isDisc = detail.videoType?.lowercase() in setOf("iso", "bluray", "dvd") ||
                        activeSource?.container?.lowercase()?.contains("iso") == true

                    LazyColumn(
                        state = detailListState,
                        verticalArrangement = Arrangement.spacedBy(if (isPhoneLayout()) 16.dp else 22.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(if (isPhoneLayout()) 16.dp else 30.dp),
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                // Left 2:3 Poster with cinema elevation
                                Box(
                                    modifier = Modifier
                                        .width(if (isPhoneLayout()) 120.dp else 200.dp)
                                        .aspectRatio(2f / 3f)
                                        .shadow(20.dp, RoundedCornerShape(FloxTokens.RadiusMedium))
                                        .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
                                        .background(FloxColors.SurfaceElevated)
                                        .border(1.dp, FloxColors.BorderSubtle, RoundedCornerShape(FloxTokens.RadiusMedium))
                                ) {
                                    if (!detail.posterUrl.isNullOrBlank()) {
                                        SubcomposeAsyncImage(
                                            model = detail.posterUrl,
                                            contentDescription = detail.title,
                                            contentScale = ContentScale.Crop,
                                            error = { PosterPlaceholder(detail.title) },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        PosterPlaceholder(detail.title)
                                    }
                                }

                                // Right Cinema Info Panel
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = detail.title,
                                        style = MaterialTheme.typography.displayMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    val metaParts = listOfNotNull(
                                        detail.year?.toString(),
                                        detail.runtimeMs.takeIf { it > 0 }?.let { "${it / 60_000L} 分钟" },
                                        detail.genres.take(4).joinToString(" · ").takeIf { it.isNotBlank() }
                                    )
                                    if (metaParts.isNotEmpty()) {
                                        Text(
                                            text = metaParts.joinToString("   |   "),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = FloxColors.TextSecondary
                                        )
                                    }

                                    // Rating Badges row (Emby + Douban + IMDb + Rotten Tomatoes)
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        detail.rating?.takeIf { it > 0f }?.let { score ->
                                            RatingBadge("媒体库", "%.1f".format(score), FloxColors.RatingGold)
                                        }
                                        externalRatings.douban?.takeIf { it.isNotBlank() }?.let {
                                            RatingBadge("豆瓣", it, FloxColors.DoubanGreen)
                                        }
                                        externalRatings.imdb?.takeIf { it.isNotBlank() }?.let {
                                            RatingBadge("IMDb", it, FloxColors.ImdbYellow)
                                        }
                                        externalRatings.rottenTomatoes?.takeIf { it.isNotBlank() }?.let {
                                            RatingBadge("烂番茄", it, FloxColors.RottenRed)
                                        }
                                    }

                                    // Media technical spec pills (incl. ISO/BDMV badge)
                                    activeSource?.let { src ->
                                        val pills = buildList {
                                            if (isDisc) add("ISO/BDMV 主片")
                                            src.videoStream?.resolutionLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
                                            src.videoStream?.hdrLabel?.takeIf { it != "SDR" }?.let { add(it) }
                                            src.videoStream?.codec?.takeIf { it.isNotBlank() }?.let { add(it.uppercase()) }
                                            src.audioStreams.firstOrNull()?.let { a ->
                                                add("${a.codec.uppercase()} ${a.channels}ch")
                                            }
                                            if (src.subtitleStreams.isNotEmpty()) {
                                                add("${src.subtitleStreams.size} 字幕")
                                            }
                                            if (src.bitrate > 0) add(formatBitrate(src.bitrate))
                                        }
                                        if (pills.isNotEmpty()) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                pills.forEach { badge ->
                                                    val pal = LocalFloxPalette.current
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(pal.surfaceElevated)
                                                            .border(1.dp, pal.borderSubtle, RoundedCornerShape(6.dp))
                                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                                    ) {
                                                        Text(
                                                            text = badge,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = pal.textPrimary
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Multi-version + Cross-Server version switcher
                                    if (detail.mediaSources.size > 1 || crossServerVersions.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = if (crossServerVersions.isNotEmpty()) {
                                                    "版本与跨服务器聚合（进度将上报至实际播放服务器）"
                                                } else {
                                                    "选择版本（已记忆上次选择）"
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                color = FloxColors.TextSecondary
                                            )
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(detail.mediaSources, key = { "local_${it.id}" }) { src ->
                                                    FloxChip(
                                                        text = formatVersionLabel(src),
                                                        selected = selectedCrossServer == null && src.id == selectedSourceId,
                                                        onClick = {
                                                            selectedCrossServer = null
                                                            selectedSourceId = src.id
                                                            scope.launch {
                                                                embyRepository.saveMediaSourceId(detail.id, src.id)
                                                            }
                                                        }
                                                    )
                                                }
                                                items(crossServerVersions, key = { "cross_${it.accountId}_${it.mediaSourceId}" }) { cs ->
                                                    FloxChip(
                                                        text = cs.label,
                                                        selected = selectedCrossServer?.accountId == cs.accountId &&
                                                            selectedCrossServer?.mediaSourceId == cs.mediaSourceId,
                                                        onClick = { selectedCrossServer = cs }
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (detail.overview.isNotBlank()) {
                                        Text(
                                            text = detail.overview,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 4,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    trailerToast?.let {
                                        Text(it, style = MaterialTheme.typography.labelMedium, color = FloxColors.RatingGold)
                                    }

                                    Spacer(Modifier.height(4.dp))

                                    // Primary Action Row
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        if (detail.type == MediaType.SERIES) {
                                            val nextEp = episodes.firstOrNull { !it.played } ?: episodes.firstOrNull()
                                            if (nextEp != null) {
                                                val epIdx = episodes.indexOf(nextEp)
                                                val followingId = episodes.getOrNull(epIdx + 1)?.id
                                                val btnText = if (nextEp.playbackPositionMs > 5_000L) {
                                                    "继续播放 ${nextEp.subtitle ?: nextEp.title}"
                                                } else {
                                                    "播放 ${nextEp.subtitle ?: nextEp.title}"
                                                }
                                                FloxButton(
                                                    text = btnText,
                                                    primary = true,
                                                    modifier = Modifier.focusRequester(playCtaFocus),
                                                    onClick = {
                                                        lastPlayedEpisodeId = nextEp.id
                                                        onPlayItem(
                                                            nextEp.id,
                                                            formatEpisodePlayTitle(detail.title, nextEp),
                                                            nextEp.playbackPositionMs,
                                                            followingId,
                                                            null,
                                                            null
                                                        )
                                                    }
                                                )
                                            }
                                        } else {
                                            val cs = selectedCrossServer
                                            val resume = cs == null && detail.playbackPositionMs > 5_000L && !detail.played
                                            FloxButton(
                                                text = when {
                                                    cs != null -> "跨服播放 (${cs.serverName})"
                                                    resume -> "继续播放"
                                                    else -> "立即播放"
                                                },
                                                primary = true,
                                                modifier = Modifier.focusRequester(playCtaFocus),
                                                onClick = {
                                                    if (cs != null) {
                                                        onPlayItem(
                                                            cs.itemId,
                                                            "${detail.title} [${cs.serverName}]",
                                                            0L,
                                                            null,
                                                            cs.mediaSourceId,
                                                            cs.accountId
                                                        )
                                                    } else {
                                                        onPlayItem(
                                                            detail.id,
                                                            detail.title,
                                                            if (resume) detail.playbackPositionMs else 0L,
                                                            null,
                                                            selectedSourceId,
                                                            null
                                                        )
                                                    }
                                                }
                                            )
                                            if (resume) {
                                                FloxButton(
                                                    text = "从头播放",
                                                    onClick = {
                                                        onPlayItem(detail.id, detail.title, 0L, null, selectedSourceId, null)
                                                    }
                                                )
                                            }
                                        }

                                        // Trailer button (server local trailer first, then external URL)
                                        val firstLocalTrailer = localTrailers.firstOrNull()
                                        if (firstLocalTrailer != null || !externalTrailerUrl.isNullOrBlank()) {
                                            FloxButton(
                                                text = "播放预告片",
                                                onClick = {
                                                    val localTrailerId = firstLocalTrailer?.localItemId
                                                    if (!localTrailerId.isNullOrBlank()) {
                                                        onPlayItem(
                                                            localTrailerId,
                                                            "${detail.title} · 预告片",
                                                            0L,
                                                            null,
                                                            null,
                                                            null
                                                        )
                                                    } else if (!externalTrailerUrl.isNullOrBlank()) {
                                                        runCatching {
                                                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(externalTrailerUrl))
                                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                            context.startActivity(intent)
                                                        }.onFailure {
                                                            trailerToast = "未找到可打开外部预告片链接的应用"
                                                        }
                                                    }
                                                }
                                            )
                                        }

                                        FloxButton(
                                            text = if (detail.isFavorite) "已收藏" else "收藏",
                                            onClick = {
                                                scope.launch {
                                                    runCatching {
                                                        embyRepository.setFavorite(detail.id, !detail.isFavorite)
                                                    }.onSuccess { confirmed ->
                                                        item = detail.copy(isFavorite = confirmed)
                                                    }
                                                }
                                            }
                                        )

                                        FloxButton(
                                            text = if (detail.played) "标为未看" else "标为已看",
                                            onClick = {
                                                scope.launch {
                                                    runCatching {
                                                        embyRepository.setPlayed(detail.id, !detail.played)
                                                    }.onSuccess { confirmed ->
                                                        item = detail.copy(played = confirmed)
                                                    }
                                                }
                                            }
                                        )

                                        FloxButton(text = "返回", onClick = onBack)
                                    }
                                }
                            }
                        }

                        // Seasons & Episodes section
                        if (detail.type == MediaType.SERIES) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("剧集分季", style = MaterialTheme.typography.titleLarge)
                                    if (seasons.isNotEmpty()) {
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            items(seasons, key = { it.id }) { season ->
                                                FloxChip(
                                                    text = season.title,
                                                    selected = season.id == selectedSeasonId,
                                                    onClick = { loadEpisodes(detail.id, season.id) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                when {
                                    isEpisodesLoading -> {
                                        Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(color = accent)
                                        }
                                    }
                                    episodes.isEmpty() -> EmptyStateView("该季暂无可播放分集")
                                    else -> {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            val chunkSize = 20
                                            val chunkCount = (episodes.size + chunkSize - 1) / chunkSize
                                            if (chunkCount > 1) {
                                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    items(chunkCount) { c ->
                                                        val startNum = c * chunkSize + 1
                                                        val endNum = minOf((c + 1) * chunkSize, episodes.size)
                                                        FloxChip(
                                                            text = "$startNum-$endNum",
                                                            selected = selectedEpisodeChunk == c,
                                                            onClick = { selectedEpisodeChunk = c }
                                                        )
                                                    }
                                                }
                                            }
                                            val startIdx = (selectedEpisodeChunk * chunkSize).coerceIn(0, episodes.size)
                                            val endIdx = minOf(startIdx + chunkSize, episodes.size)
                                            val visibleIndices = (startIdx until endIdx).toList()
                                            LazyRow(
                                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                                contentPadding = PaddingValues(vertical = 20.dp, horizontal = 16.dp)
                                            ) {
                                                items(visibleIndices, key = { idx -> episodes[idx].id }) { idx ->
                                                    val ep = episodes[idx]
                                                    val nextEpId = episodes.getOrNull(idx + 1)?.id
                                                    val epRestoreReq = remember(ep.id, lastPlayedEpisodeId) {
                                                        if (lastPlayedEpisodeId == ep.id) FocusRequester() else null
                                                    }
                                                    LaunchedEffect(epRestoreReq) {
                                                        if (epRestoreReq != null) {
                                                            for (attempt in 0 until 8) {
                                                                kotlinx.coroutines.delay(45L)
                                                                if (runCatching { epRestoreReq.requestFocus() }.isSuccess) {
                                                                    lastPlayedEpisodeId = null
                                                                    break
                                                                }
                                                            }
                                                        }
                                                    }
                                                    EpisodeCard(
                                                        episode = ep,
                                                        focusRequester = epRestoreReq,
                                                        onClick = {
                                                            lastPlayedEpisodeId = ep.id
                                                            val pos = if (ep.played) 0L else ep.playbackPositionMs
                                                            onPlayItem(ep.id, formatEpisodePlayTitle(detail.title, ep), pos, nextEpId, null, null)
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Cast & Crew section
                        if (detail.people.isNotEmpty()) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("演职员", style = MaterialTheme.typography.titleLarge)
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        contentPadding = PaddingValues(vertical = 6.dp)
                                    ) {
                                        items(detail.people.take(24), key = { "${it.id}_${it.role.orEmpty()}" }) { person ->
                                            PersonCard(
                                                person = person,
                                                onClick = { onOpenPerson(person.id, person.name) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        activeSource?.let { src ->
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("媒体信息", style = MaterialTheme.typography.titleLarge)
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        val infoCards = listOfNotNull(
                                            "视频" to listOfNotNull(
                                                src.videoStream?.resolutionLabel,
                                                src.videoStream?.codec?.uppercase(),
                                                src.videoStream?.hdrLabel,
                                                src.videoStream?.fps?.takeIf { it > 0f }?.let { "%.2f fps".format(it) }
                                            ).joinToString(" · "),
                                            "音频" to (src.audioStreams.firstOrNull()?.let { "${it.codec.uppercase()} ${it.channels}ch · ${it.title.ifBlank { it.language.uppercase() }}" } ?: "未知"),
                                            "容器与码率" to listOfNotNull(
                                                src.container.uppercase().takeIf { it.isNotBlank() },
                                                src.bitrate.takeIf { it > 0 }?.let { formatBitrate(it) },
                                                "${src.subtitleStreams.size} 条内封字幕"
                                            ).joinToString(" · ")
                                        )
                                        val pal = LocalFloxPalette.current
                                        infoCards.forEach { (k, v) ->
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
                                                    .background(pal.surfaceElevated)
                                                    .border(1.dp, pal.borderSubtle, RoundedCornerShape(FloxTokens.RadiusMedium))
                                                    .padding(14.dp)
                                            ) {
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(k, style = MaterialTheme.typography.labelMedium, color = pal.textSecondary)
                                                    Text(v.ifBlank { "-" }, style = MaterialTheme.typography.titleSmall, color = pal.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (specialFeatures.isNotEmpty()) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("花絮与特辑", style = MaterialTheme.typography.titleLarge)
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        contentPadding = PaddingValues(vertical = 8.dp)
                                    ) {
                                        items(specialFeatures, key = { "sf_${it.id}" }) { sf ->
                                            com.flox.tv.core.ui.PosterCard(
                                                item = sf,
                                                onClick = { onPlayItem(sf.id, sf.displayTitle, 0L, null, null, null) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (additionalParts.isNotEmpty()) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("附加部分", style = MaterialTheme.typography.titleLarge)
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        contentPadding = PaddingValues(vertical = 8.dp)
                                    ) {
                                        items(additionalParts, key = { "ap_${it.id}" }) { ap ->
                                            com.flox.tv.core.ui.PosterCard(
                                                item = ap,
                                                onClick = { onPlayItem(ap.id, ap.displayTitle, 0L, null, null, null) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (similarItems.isNotEmpty()) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("类似作品", style = MaterialTheme.typography.titleLarge)
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        contentPadding = PaddingValues(vertical = 8.dp)
                                    ) {
                                        items(similarItems, key = { "sim_${it.id}" }) { sim ->
                                            com.flox.tv.core.ui.PosterCard(
                                                item = sim,
                                                onClick = { onPlayItem(sim.id, sim.displayTitle, 0L, null, null, null) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item { Spacer(Modifier.height(28.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RatingBadge(label: String, score: String, color: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(FloxTokens.RadiusSmall))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.55f), RoundedCornerShape(FloxTokens.RadiusSmall))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
        Text(score, style = MaterialTheme.typography.labelLarge, color = LocalFloxPalette.current.textPrimary, fontWeight = FontWeight.Bold)
    }
}

private fun formatVersionLabel(src: MediaSourceModel): String {
    val parts = buildList {
        val base = src.name.ifBlank { src.container.uppercase().ifBlank { "版本" } }
        add(base)
        src.videoStream?.resolutionLabel?.takeIf { it.isNotBlank() && !base.contains(it, ignoreCase = true) }?.let { add(it) }
        src.videoStream?.hdrLabel?.takeIf { it != "SDR" && !base.contains(it, ignoreCase = true) }?.let { add(it) }
        if (src.bitrate > 0) add(formatBitrate(src.bitrate))
    }
    return parts.joinToString(" · ")
}

private fun formatBitrate(bps: Int): String {
    val mbps = bps / 1_000_000.0
    return if (mbps >= 1.0) "%.1f Mbps".format(mbps) else "${bps / 1000} kbps"
}

@Composable
private fun EpisodeCard(
    episode: MediaItem,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    val palette = LocalFloxPalette.current
    var focused by remember { mutableStateOf(false) }
    val cardRestBg = if (palette.isDark) Color(0xFF1C1C22) else Color(0xFFF2F2F5)
    val cardText = if (palette.isDark) Color.White else Color(0xFF111318)
    val focusBorder = if (palette.isDark) Color.White else Color(0xFF111318)
    FloxClickableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(FloxTokens.RadiusMedium),
        containerColor = cardRestBg,
        focusedContainerColor = palette.focusedBg,
        contentColor = cardText,
        focusedContentColor = palette.focusedText,
        borderColor = palette.borderSubtle,
        focusedBorderColor = focusBorder,
        focusedBorderWidth = 3.5.dp,
        focusedScale = 1.06f,
        onFocusedChanged = { focused = it },
        modifier = Modifier
            .width(if (isPhoneLayout()) 200.dp else 264.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .zIndex(if (focused) 4f else 0f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(FloxTokens.RadiusSmall))
                    .background(palette.surfaceElevated)
            ) {
                if (!episode.posterUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = episode.posterUrl,
                        contentDescription = episode.title,
                        contentScale = ContentScale.Crop,
                        loading = { PosterPlaceholder(episode.title) },
                        error = { PosterPlaceholder(episode.title) },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    PosterPlaceholder(episode.title)
                }
                if (episode.runtimeMs > 0L) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.Black.copy(alpha = 0.75f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("${episode.runtimeMs / 60_000L}m", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                }
                if (episode.played) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(FloxColors.WatchedGreen),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                    }
                }
                if (episode.progressFraction > 0.01f && !episode.played) {
                    LinearProgressIndicator(
                        progress = { episode.progressFraction },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(4.dp),
                        color = LocalAccentColor.current,
                        trackColor = Color.Black.copy(alpha = 0.45f)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            val epPrefix = episode.episodeNumber?.let { "E%02d · ".format(it) }.orEmpty()
            val titleColor = if (focused) palette.focusedText else palette.textPrimary
            val overviewColor = if (focused) palette.focusedText.copy(alpha = 0.78f) else palette.textSecondary
            Text(
                text = "$epPrefix${episode.title}",
                style = MaterialTheme.typography.titleMedium,
                color = titleColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (episode.overview.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = episode.overview,
                    style = MaterialTheme.typography.labelMedium,
                    color = overviewColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PersonCard(
    person: PersonModel,
    onClick: () -> Unit
) {
    val palette = LocalFloxPalette.current
    FloxClickableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(FloxTokens.RadiusMedium),
        containerColor = Color.Transparent,
        focusedContainerColor = palette.focusedBg,
        contentColor = palette.textPrimary,
        focusedContentColor = palette.focusedText,
        borderColor = Color.Transparent,
        focusedBorderColor = palette.borderFocus,
        focusedScale = 1.06f,
        modifier = Modifier.width(if (isPhoneLayout()) 96.dp else 126.dp)
    ) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(FloxColors.SurfaceElevated)
        ) {
            if (!person.imageUrl.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = person.imageUrl,
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    error = { PosterPlaceholder(person.name) },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                PosterPlaceholder(person.name)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = person.name,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val sub = person.role?.takeIf { it.isNotBlank() } ?: person.type.orEmpty()
        if (sub.isNotBlank()) {
            Text(
                text = sub,
                style = MaterialTheme.typography.labelMedium,
                color = androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
}
