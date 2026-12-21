package com.flox.tv.core.data

import com.flox.tv.core.auth.CleartextAllowlist
import com.flox.tv.core.auth.ScopedCleartextInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import com.flox.tv.core.auth.FloxHttpConstants
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

enum class DanmakuMode { SCROLL, TOP, BOTTOM }

data class DanmakuComment(
    val cid: Long,
    val timeMs: Long,
    val mode: DanmakuMode,
    val colorArgb: Int,
    val text: String
)

data class DanmakuEpisodeOption(
    val episodeId: Int,
    val episodeTitle: String,
    val animeId: Int,
    val animeTitle: String,
    val sourceUrl: String
)

data class DanmakuLoadResult(
    val episodeId: Int,
    val animeId: Int,
    val animeTitle: String,
    val episodeTitle: String,
    val sourceUrl: String,
    val comments: List<DanmakuComment>
)

@Serializable
private data class DandanMatchRequest(
    val fileName: String,
    val fileHash: String = "00000000000000000000000000000000",
    val fileSize: Long = 0L,
    val videoDuration: Int = 0,
    val matchMode: String = "fileNameOnly"
)

@Serializable
private data class DandanMatchResponse(
    val isMatched: Boolean = false,
    val matches: List<DandanMatchItem> = emptyList()
)

@Serializable
private data class DandanMatchItem(
    val episodeId: Int = 0,
    val animeId: Int = 0,
    val animeTitle: String = "",
    val episodeTitle: String = ""
)

@Serializable
private data class DandanSearchEpisodesResponse(
    val animes: List<DandanSearchAnime> = emptyList()
)

@Serializable
private data class DandanSearchAnime(
    val animeId: Int = 0,
    val animeTitle: String = "",
    val episodes: List<DandanSearchEpisode> = emptyList()
)

@Serializable
private data class DandanSearchEpisode(
    val episodeId: Int = 0,
    val episodeTitle: String = ""
)

@Serializable
private data class DandanCommentsResponse(
    val count: Int = 0,
    val comments: List<DandanCommentDto> = emptyList()
)

@Serializable
private data class DandanCommentDto(
    val cid: Long = 0L,
    val p: String = "",
    val m: String = ""
)

/**
 * Full dandanplay protocol multi-source danmaku client.
 * Supports configurable source endpoints, auto-matching by title/season/episode,
 * manual search & episode binding, comment parsing, and keyword filtering.
 */
class DanmakuRepository(
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
) {
    private val client = OkHttpClient.Builder()
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", FloxHttpConstants.USER_AGENT).build())
        }
        .addInterceptor(ScopedCleartextInterceptor())
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun autoMatchAndLoad(
        seriesTitle: String?,
        itemTitle: String,
        seasonNumber: Int?,
        episodeNumber: Int?,
        runtimeMs: Long,
        sources: List<String>,
        savedAnimeId: Int? = null,
        savedSourceUrl: String? = null,
        episodeOffset: Int = 0
    ): DanmakuLoadResult? = withContext(Dispatchers.IO) {
        val orderedSources = buildList {
            if (!savedSourceUrl.isNullOrBlank()) add(savedSourceUrl.trimEnd('/'))
            sources.forEach { src ->
                val clean = src.trimEnd('/')
                if (clean.isNotBlank() && clean !in this) add(clean)
            }
        }
        orderedSources.forEach { CleartextAllowlist.allowUrl(it) }

        val queryBase = seriesTitle?.takeIf { it.isNotBlank() } ?: itemTitle
        val targetEpisode = episodeNumber?.let { (it + episodeOffset).coerceAtLeast(1) }

        // 1) If user previously bound a specific animeId for this series, resolve via search/episodes directly
        if (savedAnimeId != null && savedAnimeId > 0) {
            for (src in orderedSources) {
                val options = searchEpisodes(queryBase, targetEpisode?.toString(), listOf(src))
                val matched = options.firstOrNull { it.animeId == savedAnimeId }
                if (matched != null) {
                    val comments = fetchComments(matched.sourceUrl, matched.episodeId)
                    return@withContext DanmakuLoadResult(
                        episodeId = matched.episodeId,
                        animeId = matched.animeId,
                        animeTitle = matched.animeTitle,
                        episodeTitle = matched.episodeTitle,
                        sourceUrl = matched.sourceUrl,
                        comments = comments
                    )
                }
            }
        }

        // 2) Try /api/v2/match across configured sources
        val virtualFileName = buildVirtualFileName(queryBase, seasonNumber, targetEpisode)
        val durationSec = (runtimeMs / 1000L).toInt().coerceAtLeast(0)
        for (src in orderedSources) {
            val match = runCatching { matchByFileName(src, virtualFileName, durationSec) }.getOrNull()
            if (match != null && match.episodeId > 0) {
                val comments = fetchComments(src, match.episodeId)
                return@withContext DanmakuLoadResult(
                    episodeId = match.episodeId,
                    animeId = match.animeId,
                    animeTitle = match.animeTitle,
                    episodeTitle = match.episodeTitle,
                    sourceUrl = src,
                    comments = comments
                )
            }
        }

        // 3) Fallback to /api/v2/search/episodes with title + episode number
        for (src in orderedSources) {
            val options = searchEpisodes(queryBase, targetEpisode?.toString(), listOf(src))
            val best = options.firstOrNull()
            if (best != null) {
                val comments = fetchComments(best.sourceUrl, best.episodeId)
                return@withContext DanmakuLoadResult(
                    episodeId = best.episodeId,
                    animeId = best.animeId,
                    animeTitle = best.animeTitle,
                    episodeTitle = best.episodeTitle,
                    sourceUrl = best.sourceUrl,
                    comments = comments
                )
            }
        }
        null
    }

    suspend fun searchEpisodes(
        keyword: String,
        episode: String? = null,
        sources: List<String>
    ): List<DanmakuEpisodeOption> = withContext(Dispatchers.IO) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        val results = mutableListOf<DanmakuEpisodeOption>()
        for (rawSrc in sources) {
            val base = rawSrc.trim().trimEnd('/')
            CleartextAllowlist.allowUrl(base)
            val httpBase = "$base/api/v2/search/episodes".toHttpUrlOrNull() ?: continue
            val urlBuilder = httpBase.newBuilder().addQueryParameter("anime", clean)
            if (!episode.isNullOrBlank()) {
                urlBuilder.addQueryParameter("episode", episode.trim())
            }
            val req = Request.Builder()
                .url(urlBuilder.build())
                .header("Accept", "application/json")
                .get()
                .build()
            runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string().orEmpty()
                    val parsed = json.decodeFromString<DandanSearchEpisodesResponse>(body)
                    parsed.animes.forEach { anime ->
                        anime.episodes.forEach { ep ->
                            results.add(
                                DanmakuEpisodeOption(
                                    episodeId = ep.episodeId,
                                    episodeTitle = ep.episodeTitle,
                                    animeId = anime.animeId,
                                    animeTitle = anime.animeTitle,
                                    sourceUrl = base
                                )
                            )
                        }
                    }
                }
            }
            if (results.isNotEmpty()) break
        }
        results
    }

    suspend fun fetchComments(sourceBaseUrl: String, episodeId: Int): List<DanmakuComment> =
        withContext(Dispatchers.IO) {
            val base = sourceBaseUrl.trim().trimEnd('/')
            CleartextAllowlist.allowUrl(base)
            val req = Request.Builder()
                .url("$base/api/v2/comment/$episodeId?withRelated=true")
                .header("Accept", "application/json")
                .get()
                .build()
            runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val body = resp.body?.string().orEmpty()
                    val parsed = json.decodeFromString<DandanCommentsResponse>(body)
                    parseDandanComments(parsed.comments)
                }
            }.getOrDefault(emptyList())
        }

    private fun matchByFileName(sourceBaseUrl: String, fileName: String, durationSec: Int): DandanMatchItem? {
        val payload = json.encodeToString(
            DandanMatchRequest(fileName = fileName, videoDuration = durationSec)
        )
        val req = Request.Builder()
            .url("${sourceBaseUrl.trimEnd('/')}/api/v2/match")
            .header("Accept", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            val parsed = json.decodeFromString<DandanMatchResponse>(body)
            parsed.matches.firstOrNull()
        }
    }

    companion object {
        fun buildVirtualFileName(title: String, seasonNumber: Int?, episodeNumber: Int?): String {
            val clean = title.trim()
            return when {
                seasonNumber != null && episodeNumber != null ->
                    "$clean S%02dE%02d.mkv".format(seasonNumber, episodeNumber)
                episodeNumber != null ->
                    "$clean E%02d.mkv".format(episodeNumber)
                else -> "$clean.mkv"
            }
        }

        fun parseDandanCommentLine(cid: Long, p: String, text: String): DanmakuComment? {
            if (text.isBlank()) return null
            val parts = p.split(",")
            if (parts.size < 3) return null
            val timeSec = parts[0].toDoubleOrNull() ?: return null
            val modeCode = parts[1].toIntOrNull() ?: 1
            val colorRgb = parts[2].toIntOrNull() ?: 0xFFFFFF
            val mode = when (modeCode) {
                4 -> DanmakuMode.BOTTOM
                5 -> DanmakuMode.TOP
                else -> DanmakuMode.SCROLL
            }
            val colorArgb = (0xFF shl 24) or (colorRgb and 0x00FFFFFF)
            return DanmakuComment(
                cid = cid,
                timeMs = (timeSec * 1000.0).toLong().coerceAtLeast(0L),
                mode = mode,
                colorArgb = colorArgb,
                text = text.trim()
            )
        }

        private fun parseDandanComments(dtos: List<DandanCommentDto>): List<DanmakuComment> {
            return dtos.mapNotNull { parseDandanCommentLine(it.cid, it.p, it.m) }
                .sortedBy { it.timeMs }
        }

        fun filterBlocked(comments: List<DanmakuComment>, blockKeywords: List<String>): List<DanmakuComment> {
            if (blockKeywords.isEmpty()) return comments
            return comments.filter { c ->
                blockKeywords.none { kw -> c.text.contains(kw, ignoreCase = true) }
            }
        }
    }
}
