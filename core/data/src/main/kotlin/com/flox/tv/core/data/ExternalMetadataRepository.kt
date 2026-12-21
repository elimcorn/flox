package com.flox.tv.core.data

import com.flox.tv.core.auth.CleartextAllowlist
import com.flox.tv.core.auth.ScopedCleartextInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.flox.tv.core.auth.FloxHttpConstants
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class ExternalRatingsModel(
    val douban: String? = null,
    val imdb: String? = null,
    val rottenTomatoes: String? = null
) {
    val isEmpty: Boolean get() = douban.isNullOrBlank() && imdb.isNullOrBlank() && rottenTomatoes.isNullOrBlank()
}

@Serializable
data class ChartItemModel(
    val id: String,
    val title: String,
    val year: Int? = null,
    val rating: String? = null,
    val posterUrl: String? = null,
    val overview: String = "",
    val mediaType: String = "Movie",
    val sourceLabel: String = "热门榜单"
)

data class TmdbEnrichmentModel(
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val overview: String? = null,
    val trailerUrl: String? = null
)

/**
 * Configurable external metadata client (Douban / OMDb IMDb & Rotten Tomatoes / TMDB / Charts / Trailers).
 * - Zero hardcoded API keys: every source is silently skipped if not configured in Settings.
 * - All responses cached locally in MetadataCacheDatabase.
 * - Supports both Detail screen and Poster Wall enrichment without overwriting Emby metadata.
 */
class ExternalMetadataRepository(
    private val cacheDao: MetadataCacheDao,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
) {
    private val client = OkHttpClient.Builder()
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", FloxHttpConstants.USER_AGENT).build())
        }
        .addInterceptor(ScopedCleartextInterceptor())
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun getExternalRatings(item: MediaItem, settings: UserSettings): ExternalRatingsModel =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val cached = cacheDao.getRating(item.id)
            if (cached != null && (now - cached.updatedAtMs) < RATING_TTL_MS) {
                return@withContext ExternalRatingsModel(
                    douban = cached.doubanScore,
                    imdb = cached.imdbScore,
                    rottenTomatoes = cached.rottenTomatoesScore
                )
            }

            var imdb: String? = null
            var rt: String? = null
            var douban: String? = null

            if (settings.omdbApiKey.isNotBlank() && settings.omdbApiUrl.isNotBlank()) {
                CleartextAllowlist.allowUrl(settings.omdbApiUrl)
                val parsed = runCatching { fetchOmdb(item, settings.omdbApiUrl, settings.omdbApiKey) }.getOrNull()
                if (parsed != null) {
                    imdb = parsed.first
                    rt = parsed.second
                }
            }

            if (settings.doubanApiUrl.isNotBlank()) {
                CleartextAllowlist.allowUrl(settings.doubanApiUrl)
                douban = runCatching { fetchDouban(item, settings.doubanApiUrl, settings.doubanApiKey) }.getOrNull()
            }

            if (!douban.isNullOrBlank() || !imdb.isNullOrBlank() || !rt.isNullOrBlank()) {
                cacheDao.upsertRating(
                    ExternalRatingEntity(
                        itemId = item.id,
                        doubanScore = douban,
                        imdbScore = imdb,
                        rottenTomatoesScore = rt,
                        updatedAtMs = now
                    )
                )
            }
            ExternalRatingsModel(douban = douban, imdb = imdb, rottenTomatoes = rt)
        }

    suspend fun enrichFromTmdbIfNeeded(item: MediaItem, settings: UserSettings): MediaItem =
        withContext(Dispatchers.IO) {
            val needsPoster = item.posterUrl.isNullOrBlank()
            val needsBackdrop = item.backdropUrl.isNullOrBlank()
            val needsOverview = item.overview.isBlank()
            if (!needsPoster && !needsBackdrop && !needsOverview) return@withContext item

            val hasTmdb = settings.tmdbApiKey.isNotBlank() && settings.tmdbApiUrl.isNotBlank()
            val hasDouban = settings.doubanApiUrl.isNotBlank()
            if (!hasTmdb && !hasDouban) return@withContext item

            val now = System.currentTimeMillis()
            val cached = cacheDao.getTmdb(item.id)
            val enrichment = if (cached != null && (now - cached.updatedAtMs) < TMDB_TTL_MS) {
                TmdbEnrichmentModel(cached.posterUrl, cached.backdropUrl, cached.overview, cached.trailerUrl)
            } else {
                var fetched: TmdbEnrichmentModel? = null
                if (hasTmdb) {
                    CleartextAllowlist.allowUrl(settings.tmdbApiUrl)
                    CleartextAllowlist.allowUrl(settings.tmdbImageBaseUrl)
                    fetched = runCatching { fetchTmdbMetadata(item, settings) }.getOrNull()
                }
                if ((fetched == null || (fetched.posterUrl.isNullOrBlank() && fetched.overview.isNullOrBlank())) && hasDouban) {
                    CleartextAllowlist.allowUrl(settings.doubanApiUrl)
                    val doubanMeta = runCatching { fetchDoubanEnrichment(item, settings) }.getOrNull()
                    if (doubanMeta != null) {
                        fetched = TmdbEnrichmentModel(
                            posterUrl = fetched?.posterUrl ?: doubanMeta.posterUrl,
                            backdropUrl = fetched?.backdropUrl ?: doubanMeta.backdropUrl,
                            overview = fetched?.overview ?: doubanMeta.overview,
                            trailerUrl = fetched?.trailerUrl
                        )
                    }
                }
                if (fetched != null) {
                    cacheDao.upsertTmdb(
                        TmdbEnrichmentEntity(
                            itemId = item.id,
                            tmdbId = item.providerIds["Tmdb"],
                            posterUrl = fetched.posterUrl,
                            backdropUrl = fetched.backdropUrl,
                            overview = fetched.overview,
                            trailerUrl = fetched.trailerUrl,
                            updatedAtMs = now
                        )
                    )
                }
                fetched
            } ?: return@withContext item

            // Strictly fill ONLY missing fields; never overwrite existing Emby metadata
            item.copy(
                posterUrl = item.posterUrl?.takeIf { it.isNotBlank() } ?: enrichment.posterUrl,
                backdropUrl = item.backdropUrl?.takeIf { it.isNotBlank() } ?: enrichment.backdropUrl,
                overview = item.overview.takeIf { it.isNotBlank() } ?: enrichment.overview.orEmpty()
            )
        }

    /**
     * Applies cached (and bounded live-fetched) external metadata enrichment to Poster Wall lists
     * so missing posters/backdrops/overviews on Home, Library, and Search stay consistent with Detail.
     */
    suspend fun enrichPosterWallItems(
        items: List<MediaItem>,
        settings: UserSettings,
        maxNetworkFetch: Int = 8
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext items
        val hasExternalSource = (settings.tmdbApiKey.isNotBlank() && settings.tmdbApiUrl.isNotBlank()) ||
            settings.doubanApiUrl.isNotBlank()
        var networkRemaining = if (hasExternalSource) maxNetworkFetch else 0

        items.map { item ->
            val needsAny = item.posterUrl.isNullOrBlank() || item.backdropUrl.isNullOrBlank() || item.overview.isBlank()
            if (!needsAny) return@map item

            val cached = cacheDao.getTmdb(item.id)
            if (cached != null) {
                return@map item.copy(
                    posterUrl = item.posterUrl?.takeIf { it.isNotBlank() } ?: cached.posterUrl,
                    backdropUrl = item.backdropUrl?.takeIf { it.isNotBlank() } ?: cached.backdropUrl,
                    overview = item.overview.takeIf { it.isNotBlank() } ?: cached.overview.orEmpty()
                )
            }
            if (networkRemaining > 0) {
                networkRemaining -= 1
                enrichFromTmdbIfNeeded(item, settings)
            } else {
                item
            }
        }
    }

    suspend fun findExternalTrailerUrl(item: MediaItem, settings: UserSettings): String? =
        withContext(Dispatchers.IO) {
            if (settings.trailerApiUrl.isNotBlank()) {
                CleartextAllowlist.allowUrl(settings.trailerApiUrl)
                val customUrl = runCatching {
                    val base = settings.trailerApiUrl.trim().toHttpUrlOrNull() ?: return@runCatching null
                    val url = base.newBuilder()
                        .addQueryParameter("title", item.title)
                        .apply { item.year?.let { addQueryParameter("year", it.toString()) } }
                        .apply { item.providerIds["Imdb"]?.let { addQueryParameter("imdb", it) } }
                        .build()
                    val body = executeGet(url.toString()) ?: return@runCatching null
                    val obj = json.parseToJsonElement(body).jsonObject
                    obj["url"]?.jsonPrimitive?.contentOrNull
                        ?: obj["trailerUrl"]?.jsonPrimitive?.contentOrNull
                        ?: obj["streamUrl"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                if (!customUrl.isNullOrBlank()) return@withContext customUrl
            }

            if (settings.tmdbApiKey.isNotBlank() && settings.tmdbApiUrl.isNotBlank()) {
                val tmdbId = item.providerIds["Tmdb"] ?: return@withContext null
                val kind = if (item.type == MediaType.SERIES) "tv" else "movie"
                val base = settings.tmdbApiUrl.trimEnd('/')
                CleartextAllowlist.allowUrl(base)
                val url = "$base/$kind/$tmdbId/videos?api_key=${settings.tmdbApiKey}&language=zh-CN"
                val body = executeGet(url) ?: return@withContext null
                val results = runCatching {
                    json.parseToJsonElement(body).jsonObject["results"]?.jsonArray
                }.getOrNull() ?: return@withContext null
                val video = results.firstOrNull {
                    val o = it.jsonObject
                    o["type"]?.jsonPrimitive?.contentOrNull.equals("Trailer", ignoreCase = true)
                } ?: results.firstOrNull()
                val key = video?.jsonObject?.get("key")?.jsonPrimitive?.contentOrNull
                val site = video?.jsonObject?.get("site")?.jsonPrimitive?.contentOrNull
                if (!key.isNullOrBlank() && site.equals("YouTube", ignoreCase = true)) {
                    return@withContext "https://www.youtube.com/watch?v=$key"
                }
            }
            null
        }

    suspend fun getChartItems(settings: UserSettings): List<ChartItemModel> = withContext(Dispatchers.IO) {
        val rawUrl = settings.chartSourceUrl.trim()
        if (rawUrl.isBlank()) return@withContext emptyList()
        CleartextAllowlist.allowUrl(rawUrl)

        val now = System.currentTimeMillis()
        val cached = cacheDao.getChart(rawUrl)
        if (cached != null && (now - cached.updatedAtMs) < CHART_TTL_MS) {
            runCatching { json.decodeFromString<List<ChartItemModel>>(cached.payloadJson) }
                .getOrNull()?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }

        val url = if (settings.chartSourceApiKey.isNotBlank() && !rawUrl.contains("api_key=")) {
            val sep = if (rawUrl.contains("?")) "&" else "?"
            "${rawUrl}${sep}api_key=${settings.chartSourceApiKey}"
        } else rawUrl

        val body = executeGet(url) ?: return@withContext cached?.let {
            runCatching { json.decodeFromString<List<ChartItemModel>>(it.payloadJson) }.getOrNull()
        }.orEmpty()

        val parsed = parseChartPayload(body, settings.tmdbImageBaseUrl)
        if (parsed.isNotEmpty()) {
            cacheDao.upsertChart(
                ChartCacheEntity(
                    sourceKey = rawUrl,
                    payloadJson = json.encodeToString(parsed),
                    updatedAtMs = now
                )
            )
        }
        parsed
    }

    private fun fetchOmdb(item: MediaItem, baseUrl: String, apiKey: String): Pair<String?, String?>? {
        val base = baseUrl.trim().toHttpUrlOrNull() ?: return null
        val builder = base.newBuilder().addQueryParameter("apikey", apiKey.trim())
        val imdbId = item.providerIds["Imdb"]
        if (!imdbId.isNullOrBlank()) {
            builder.addQueryParameter("i", imdbId)
        } else {
            builder.addQueryParameter("t", item.title)
            item.year?.let { builder.addQueryParameter("y", it.toString()) }
        }
        val body = executeGet(builder.build().toString()) ?: return null
        val obj = json.parseToJsonElement(body).jsonObject
        if (obj["Response"]?.jsonPrimitive?.contentOrNull.equals("False", ignoreCase = true)) return null
        val imdb = obj["imdbRating"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && it != "N/A" }
        val rt = obj["Ratings"]?.jsonArray?.firstOrNull { el ->
            el.jsonObject["Source"]?.jsonPrimitive?.contentOrNull?.contains("Rotten Tomatoes", ignoreCase = true) == true
        }?.jsonObject?.get("Value")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && it != "N/A" }
        return imdb to rt
    }

    private fun fetchDouban(item: MediaItem, baseUrl: String, apiKey: String): String? {
        val base = baseUrl.trim().toHttpUrlOrNull() ?: return null
        val builder = base.newBuilder().addQueryParameter("title", item.title)
        item.year?.let { builder.addQueryParameter("year", it.toString()) }
        item.providerIds["Imdb"]?.let { builder.addQueryParameter("imdb", it) }
        item.providerIds["Douban"]?.let { builder.addQueryParameter("douban_id", it) }
        if (apiKey.isNotBlank()) builder.addQueryParameter("apikey", apiKey.trim())

        val body = executeGet(builder.build().toString()) ?: return null
        val obj = json.parseToJsonElement(body).jsonObject
        return obj["doubanRating"]?.jsonPrimitive?.contentOrNull
            ?: obj["rating"]?.jsonPrimitive?.contentOrNull
            ?: obj["score"]?.jsonPrimitive?.contentOrNull
            ?: obj["rating"]?.let { r ->
                runCatching { r.jsonObject["average"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            }?.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
    }

    private fun fetchDoubanEnrichment(item: MediaItem, settings: UserSettings): TmdbEnrichmentModel? {
        val base = settings.doubanApiUrl.trim().toHttpUrlOrNull() ?: return null
        val builder = base.newBuilder().addQueryParameter("title", item.title)
        item.year?.let { builder.addQueryParameter("year", it.toString()) }
        item.providerIds["Imdb"]?.let { builder.addQueryParameter("imdb", it) }
        if (settings.doubanApiKey.isNotBlank()) builder.addQueryParameter("apikey", settings.doubanApiKey.trim())
        val body = executeGet(builder.build().toString()) ?: return null
        val obj = json.parseToJsonElement(body).jsonObject
        val poster = obj["posterUrl"]?.jsonPrimitive?.contentOrNull
            ?: obj["poster"]?.jsonPrimitive?.contentOrNull
            ?: obj["cover"]?.jsonPrimitive?.contentOrNull
        val backdrop = obj["backdropUrl"]?.jsonPrimitive?.contentOrNull
            ?: obj["backdrop"]?.jsonPrimitive?.contentOrNull
        val overview = obj["overview"]?.jsonPrimitive?.contentOrNull
            ?: obj["summary"]?.jsonPrimitive?.contentOrNull
            ?: obj["intro"]?.jsonPrimitive?.contentOrNull
        if (poster.isNullOrBlank() && backdrop.isNullOrBlank() && overview.isNullOrBlank()) return null
        return TmdbEnrichmentModel(
            posterUrl = poster?.takeIf { it.isNotBlank() },
            backdropUrl = backdrop?.takeIf { it.isNotBlank() },
            overview = overview?.takeIf { it.isNotBlank() }
        )
    }

    private fun fetchTmdbMetadata(item: MediaItem, settings: UserSettings): TmdbEnrichmentModel? {
        val base = settings.tmdbApiUrl.trimEnd('/')
        val imgBase = settings.tmdbImageBaseUrl.trimEnd('/')
        val isSeries = item.type == MediaType.SERIES
        val kind = if (isSeries) "tv" else "movie"
        val existingTmdbId = item.providerIds["Tmdb"]

        val detailObj: JsonObject = if (!existingTmdbId.isNullOrBlank()) {
            val body = executeGet("$base/$kind/$existingTmdbId?api_key=${settings.tmdbApiKey}&language=zh-CN")
                ?: return null
            json.parseToJsonElement(body).jsonObject
        } else {
            val searchBase = "$base/search/$kind".toHttpUrlOrNull() ?: return null
            val searchUrl = searchBase.newBuilder()
                .addQueryParameter("api_key", settings.tmdbApiKey)
                .addQueryParameter("language", "zh-CN")
                .addQueryParameter("query", item.title)
                .apply {
                    item.year?.let {
                        addQueryParameter(if (isSeries) "first_air_date_year" else "year", it.toString())
                    }
                }
                .build()
            val body = executeGet(searchUrl.toString()) ?: return null
            val first = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: return null
            first
        }

        val posterPath = detailObj["poster_path"]?.jsonPrimitive?.contentOrNull
        val backdropPath = detailObj["backdrop_path"]?.jsonPrimitive?.contentOrNull
        val overview = detailObj["overview"]?.jsonPrimitive?.contentOrNull
        return TmdbEnrichmentModel(
            posterUrl = posterPath?.takeIf { it.isNotBlank() }?.let { "$imgBase$it" },
            backdropUrl = backdropPath?.takeIf { it.isNotBlank() }?.let { "$imgBase$it" },
            overview = overview?.takeIf { it.isNotBlank() }
        )
    }

    private fun executeGet(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", FloxHttpConstants.USER_AGENT)
            .get()
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
    }

    companion object {
        private const val RATING_TTL_MS = 7L * 24 * 60 * 60 * 1000L
        private const val TMDB_TTL_MS = 14L * 24 * 60 * 60 * 1000L
        private const val CHART_TTL_MS = 6L * 60 * 60 * 1000L

        fun parseChartPayload(rawJson: String, tmdbImgBase: String = "https://image.tmdb.org/t/p/w780"): List<ChartItemModel> {
            val el = runCatching { Json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
            val arr: JsonArray = when (el) {
                is JsonArray -> el
                is JsonObject -> el["items"]?.jsonArray
                    ?: el["subjects"]?.jsonArray
                    ?: el["results"]?.jsonArray
                    ?: return emptyList()
                else -> return emptyList()
            }
            val cleanImgBase = tmdbImgBase.trimEnd('/')
            return arr.mapIndexedNotNull { idx, item ->
                val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
                val title = obj["title"]?.jsonPrimitive?.contentOrNull
                    ?: obj["name"]?.jsonPrimitive?.contentOrNull
                    ?: return@mapIndexedNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: "chart_$idx"
                val rawPoster = obj["posterUrl"]?.jsonPrimitive?.contentOrNull
                    ?: obj["cover"]?.jsonPrimitive?.contentOrNull
                    ?: obj["poster_path"]?.jsonPrimitive?.contentOrNull?.let { "$cleanImgBase$it" }
                val rating = obj["rate"]?.jsonPrimitive?.contentOrNull
                    ?: obj["rating"]?.jsonPrimitive?.contentOrNull
                    ?: obj["vote_average"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.let { "%.1f".format(it) }
                val year = obj["year"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: obj["release_date"]?.jsonPrimitive?.contentOrNull?.take(4)?.toIntOrNull()
                    ?: obj["first_air_date"]?.jsonPrimitive?.contentOrNull?.take(4)?.toIntOrNull()
                val overview = obj["overview"]?.jsonPrimitive?.contentOrNull
                    ?: obj["summary"]?.jsonPrimitive?.contentOrNull
                    ?: obj["card_subtitle"]?.jsonPrimitive?.contentOrNull
                    ?: ""
                ChartItemModel(
                    id = id,
                    title = title.trim(),
                    year = year,
                    rating = rating?.takeIf { it.isNotBlank() && it != "0" && it != "0.0" },
                    posterUrl = rawPoster,
                    overview = overview,
                    mediaType = obj["media_type"]?.jsonPrimitive?.contentOrNull ?: "Movie"
                )
            }
        }
    }
}
