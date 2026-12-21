package com.flox.tv.feature.media

import androidx.activity.compose.BackHandler

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.flox.tv.core.data.EmbyRepository
import com.flox.tv.core.data.MediaItem
import com.flox.tv.core.data.PersonDetailModel
import com.flox.tv.core.ui.EmptyStateView
import com.flox.tv.core.ui.ErrorRetryView
import com.flox.tv.core.ui.FloxButton
import com.flox.tv.core.ui.CinemaBackground
import com.flox.tv.core.ui.FloxColors
import com.flox.tv.core.ui.LocalAccentColor
import com.flox.tv.core.ui.MediaActionDialog
import com.flox.tv.core.ui.OverscanBox
import com.flox.tv.core.ui.PosterCard
import com.flox.tv.core.ui.PosterPlaceholder
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

@Composable
fun PersonDetailScreen(
    embyRepository: EmbyRepository,
    personId: String,
    fallbackName: String,
    overscanPercent: Int,
    onOpenDetails: (MediaItem) -> Unit,
    onDirectPlay: (MediaItem) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val accent = LocalAccentColor.current

    var person by remember(personId) { mutableStateOf<PersonDetailModel?>(null) }
    var works by remember(personId) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var isLoading by remember(personId) { mutableStateOf(true) }
    var error by remember(personId) { mutableStateOf<String?>(null) }
    var actionTarget by remember(personId) { mutableStateOf<MediaItem?>(null) }

    BackHandler {
        if (actionTarget != null) {
            actionTarget = null
        } else {
            onBack()
        }
    }

    fun load() {
        isLoading = true
        error = null
        scope.launch {
            runCatching {
                val pDef = async { runCatching { embyRepository.getPersonDetail(personId) }.getOrNull() }
                val wDef = async { embyRepository.getItemsByPerson(personId) }
                val p = pDef.await() ?: PersonDetailModel(id = personId, name = fallbackName)
                val w = wDef.await()
                p to w
            }.fold(
                onSuccess = { (p, w) ->
                    person = p
                    works = w
                    isLoading = false
                },
                onFailure = {
                    error = "加载演职员信息失败：${it.message}"
                    isLoading = false
                }
            )
        }
    }

    LaunchedEffect(personId) { load() }

    CinemaBackground {
        OverscanBox(overscanPercent = overscanPercent) {
            when {
                isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = accent)
                    }
                }
                error != null -> {
                    ErrorRetryView(error!!, onRetry = ::load)
                }
                else -> {
                    val info = person ?: PersonDetailModel(id = personId, name = fallbackName)
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        contentPadding = PaddingValues(bottom = 32.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item(span = { GridItemSpan(5) }) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(160.dp)
                                        .aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(FloxColors.SurfaceElevated)
                                ) {
                                    if (!info.portraitUrl.isNullOrBlank()) {
                                        SubcomposeAsyncImage(
                                            model = info.portraitUrl,
                                            contentDescription = info.name,
                                            contentScale = ContentScale.Crop,
                                            error = { PosterPlaceholder(info.name) },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        PosterPlaceholder(info.name)
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                                    ) {
                                        Text(
                                            text = info.name,
                                            style = MaterialTheme.typography.displaySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        FloxButton(text = "返回", onClick = onBack)
                                    }

                                    val meta = listOfNotNull(
                                        info.birthDate?.takeIf { it.isNotBlank() }?.let { "出生：$it" },
                                        info.birthPlace?.takeIf { it.isNotBlank() }?.let { "出生地：$it" },
                                        "媒体库相关作品：${works.size} 部"
                                    )
                                    Text(
                                        text = meta.joinToString("  ·  "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = FloxColors.RatingGold
                                    )

                                    Text(
                                        text = info.overview.ifBlank { "服务器暂无该演职员的详细简介。" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = FloxColors.TextSecondary,
                                        maxLines = 5,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        item(span = { GridItemSpan(5) }) {
                            Column {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "参演 / 参与作品（点击查看详情，长按可直接播放）",
                                    style = MaterialTheme.typography.titleLarge
                                )
                            }
                        }

                        if (works.isEmpty()) {
                            item(span = { GridItemSpan(5) }) {
                                EmptyStateView("当前媒体库中未找到该演职员的其他作品")
                            }
                        } else {
                            items(works, key = { it.id }) { work ->
                                PosterCard(
                                    item = work,
                                    onClick = { onOpenDetails(work) },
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
                onPlay = {
                    actionTarget = null
                    onDirectPlay(target)
                },
                onOpenDetails = {
                    actionTarget = null
                    onOpenDetails(target)
                },
                onToggleFavorite = {
                    actionTarget = null
                    scope.launch {
                        runCatching { embyRepository.setFavorite(target.id, !target.isFavorite) }
                            .onSuccess { confirmed ->
                                works = works.map { if (it.id == target.id) it.copy(isFavorite = confirmed) else it }
                            }
                    }
                },
                onTogglePlayed = {
                    actionTarget = null
                    scope.launch {
                        runCatching { embyRepository.setPlayed(target.id, !target.played) }
                            .onSuccess { confirmed ->
                                works = works.map { if (it.id == target.id) it.copy(played = confirmed) else it }
                            }
                    }
                }
            )
        }
    }
}
