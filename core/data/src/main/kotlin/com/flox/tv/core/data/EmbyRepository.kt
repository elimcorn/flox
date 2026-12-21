package com.flox.tv.core.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

import com.flox.tv.core.auth.ActiveSession
import com.flox.tv.core.auth.AuthRepository
import com.flox.tv.core.auth.FloxHttpConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request

data class PagedItems(
    val items: List<MediaItem>,
    val totalCount: Int
)

enum class LibraryFilterMode(val label: String, val embyFilter: String?) {
    ALL("全部", null),
    UNPLAYED("未看", "IsUnplayed"),
    PLAYED("已看", "IsPlayed"),
    FAVORITE("收藏", "IsFavorite")
}

enum class LibrarySortBy(val label: String, val embySort: String, val defaultOrder: String) {
    DATE_CREATED("添加时间", "DateCreated,SortName", "Descending"),
    NAME("名称", "SortName", "Ascending"),
    YEAR("年份", "ProductionYear,SortName", "Descending"),
    RATING("评分", "CommunityRating,SortName", "Descending"),
    PLAY_COUNT("播放次数", "PlayCount,SortName", "Descending")
}

@kotlinx.serialization.Serializable
data class HomeSectionConfig(
    val sectionId: String,
    val title: String,
    val enabled: Boolean = true,
    val sortOrder: Int = 0
)

class EmbyRepository(
    private val api: EmbyApi,
    private val authRepository: AuthRepository,
    private val cacheDao: ContentCacheDao,
    private val playbackStateDao: PlaybackStateDao,
    private val okHttpClient: OkHttpClient? = null,
    private val json: Json = EmbyNetworkFactory.json
) {
    private fun requireSession(): ActiveSession =
        authRepository.session.value ?: error("当前未登录 Emby 账号")

    // ---- SWR Home Cache & Section Customization ----

    suspend fun getHomeSectionConfigs(): List<HomeSectionConfig> = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext defaultHomeSectionConfigs()
        val saved = cacheDao.getHomeSectionPrefs(s.accountId)
        if (saved.isEmpty()) {
            defaultHomeSectionConfigs()
        } else {
            saved.map { HomeSectionConfig(it.sectionId, it.title, it.enabled, it.sortOrder) }
        }
    }

    suspend fun saveHomeSectionConfigs(configs: List<HomeSectionConfig>) = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext
        val entities = configs.mapIndexed { index, cfg ->
            HomeSectionPrefEntity(
                prefKey = "${s.accountId}_${cfg.sectionId}",
                accountId = s.accountId,
                sectionId = cfg.sectionId,
                title = cfg.title,
                enabled = cfg.enabled,
                sortOrder = index
            )
        }
        cacheDao.upsertHomeSectionPrefs(entities)
    }

    private fun sanitizeImageUrlForCache(url: String?): String? {
        if (url.isNullOrBlank()) return url
        val parsed = url.toHttpUrlOrNull() ?: return url
        if (parsed.queryParameter("api_key") == null) return url
        return parsed.newBuilder().removeAllQueryParameters("api_key").build().toString()
    }

    private fun rebindImageUrlToSession(url: String?, baseUrl: String, accessToken: String): String? {
        if (url.isNullOrBlank()) return url
        val parsed = url.toHttpUrlOrNull() ?: return url
        val target = baseUrl.toHttpUrlOrNull() ?: return url
        // Re-anchor to active route host/scheme/port and attach current accessToken dynamically
        val builder = parsed.newBuilder()
            .scheme(target.scheme)
            .host(target.host)
            .port(target.port)
            .removeAllQueryParameters("api_key")
        if (accessToken.isNotBlank()) {
            builder.addQueryParameter("api_key", accessToken)
        }
        return builder.build().toString()
    }

    suspend fun loadCachedHomeSections(): Map<String, List<MediaItem>> = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext emptyMap()
        val now = System.currentTimeMillis()
        val ttlMs = 24L * 60L * 60L * 1000L
        cacheDao.getHomeCaches(s.accountId)
            .filter { now - it.updatedAtMs <= ttlMs }
            .associate { entity ->
                val list = runCatching { json.decodeFromString<List<MediaItem>>(entity.itemsJson) }
                    .getOrDefault(emptyList())
                    .map { item ->
                        item.copy(
                            posterUrl = rebindImageUrlToSession(item.posterUrl, s.baseUrl, s.accessToken),
                            backdropUrl = rebindImageUrlToSession(item.backdropUrl, s.baseUrl, s.accessToken)
                        )
                    }
                entity.sectionId to list
            }
    }

    suspend fun saveHomeSectionCache(sectionId: String, title: String, items: List<MediaItem>) =
        withContext(Dispatchers.IO) {
            val s = authRepository.session.value ?: return@withContext
            val sanitized = items.map { item ->
                item.copy(
                    posterUrl = sanitizeImageUrlForCache(item.posterUrl),
                    backdropUrl = sanitizeImageUrlForCache(item.backdropUrl)
                )
            }
            val encoded = runCatching { json.encodeToString(sanitized) }.getOrNull() ?: return@withContext
            cacheDao.upsertHomeCache(
                HomeSectionCacheEntity(
                    cacheKey = "${s.accountId}_$sectionId",
                    accountId = s.accountId,
                    sectionId = sectionId,
                    title = title,
                    itemsJson = encoded,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }

    // ---- Home & Library Queries ----

    suspend fun getLibraries(): List<LibraryView> = withContext(Dispatchers.IO) {
        val s = requireSession()
        val result = api.getViews(s.userId)
        result.items.map { dto ->
            val colType = dto.collectionType.orEmpty().lowercase()
            val supported = colType in setOf("movies", "tvshows", "boxsets", "homevideos", "mixed", "")
            LibraryView(
                id = dto.id,
                name = dto.name.ifBlank { "媒体库" },
                collectionType = colType,
                imageUrl = ImageUrlBuilder.primary(s.baseUrl, dto.id, dto.imageTags["Primary"], maxWidth = 480, accessToken = s.accessToken),
                isSupported = supported
            )
        }
    }

    private fun isPlayableMediaType(item: MediaItem): Boolean =
        item.type in setOf(MediaType.MOVIE, MediaType.SERIES, MediaType.EPISODE, MediaType.BOXSET)

    // MITNC-1.0 v0.5.16: featured row first (Flow home order). One request:
    // highest-rated recent movies/series with backdrops for the hero carousel.
    suspend fun getFeaturedItems(limit: Int = 12): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getItems(
            userId = s.userId,
            includeItemTypes = "Movie,Series",
            sortBy = "CommunityRating,DateCreated",
            sortOrder = "Descending",
            limit = limit
        ).items.map { it.toDomain(s.baseUrl, s.accessToken) }
            .filter { isPlayableMediaType(it) && (!it.backdropUrl.isNullOrBlank() || !it.posterUrl.isNullOrBlank()) }
    }

    suspend fun getNextUpItems(limit: Int = 20): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getNextUp(s.userId, limit = limit).items
            .map { it.toDomain(s.baseUrl, s.accessToken) }
            .filter { isPlayableMediaType(it) }
    }

    suspend fun getResumeItems(limit: Int = 10): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getResumeItems(s.userId, limit = limit).items
            .map { it.toDomain(s.baseUrl, s.accessToken) }
            .filter { isPlayableMediaType(it) }
    }

    // MITNC-1.0 v0.5.16: Flow-parity detail extras
    suspend fun getSpecialFeatures(itemId: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getSpecialFeatures(s.userId, itemId).map { it.toDomain(s.baseUrl, s.accessToken) }
    }

    suspend fun getAdditionalParts(itemId: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getAdditionalParts(itemId, s.userId).items.map { it.toDomain(s.baseUrl, s.accessToken) }
    }

    suspend fun searchPersons(term: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getPersons(s.userId, searchTerm = term).items.map { it.toDomain(s.baseUrl, s.accessToken) }
    }

    // MITNC-1.0 v0.5.16: 服务器图标映射（Server-Icon-Map，jsDelivr）
    @Volatile private var serverIconMapCache: Map<String, String>? = null

    suspend fun getServerIconUrl(serverName: String): String? = withContext(Dispatchers.IO) {
        val client = okHttpClient ?: return@withContext null
        val map = serverIconMapCache ?: runCatching {
            val url = "https://cdn.jsdelivr.net/gh/Server-Icon-Map/Server-Icon-Map@main/icon-map.json"
            val req = Request.Builder().url(url).header("User-Agent", FloxHttpConstants.USER_AGENT).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyMap<String, String>()
                val root = org.json.JSONObject(resp.body?.string().orEmpty())
                val out = mutableMapOf<String, String>()
                root.keys().forEach { k -> out[k.lowercase()] = root.optString(k) }
                out
            }
        }.getOrDefault(emptyMap()).also { serverIconMapCache = it }
        val key = serverName.trim().lowercase()
        map[key] ?: map.entries.firstOrNull { key.contains(it.key) || it.key.contains(key) }?.value
    }

    suspend fun getLatestByLibrary(
        parentId: String,
        collectionType: String,
        limit: Int = 20
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        val includeTypes = resolveIncludeItemTypes(collectionType)
        // MITNC-1.0 v0.5.18: 公益服/魔改服常见空结果自愈——严格类型过滤为空时
        // 放宽 IncludeItemTypes 再试；请求抛错时用最小 Fields 重试，避免整行消失。
        val attempts: List<suspend () -> List<BaseItemDto>> = listOf(
            { api.getLatestItems(s.userId, parentId, includeTypes, limit) },
            { api.getLatestItems(s.userId, parentId, null, limit) },
            { api.getLatestItems(s.userId, parentId, null, limit, fields = "Overview,ProductionYear") }
        )
        var lastError: Throwable? = null
        for (attempt in attempts) {
            val res = runCatching { attempt() }
            res.onSuccess { raw ->
                val items = raw.map { it.toDomain(s.baseUrl, s.accessToken) }
                    .filter { isPlayableMediaType(it) }
                if (items.isNotEmpty()) return@withContext items
            }.onFailure { lastError = it }
        }
        if (lastError != null) throw lastError!!
        emptyList()
    }

    suspend fun getLatestMovies(limit: Int = 20): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getLatestItems(s.userId, includeItemTypes = "Movie", limit = limit)
            .map { it.toDomain(s.baseUrl, s.accessToken) }
            .filter { isPlayableMediaType(it) }
    }

    suspend fun getLatestSeries(limit: Int = 20): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getLatestItems(s.userId, includeItemTypes = "Series", limit = limit)
            .map { it.toDomain(s.baseUrl, s.accessToken) }
            .filter { isPlayableMediaType(it) }
    }

    suspend fun getPlayHistory(limit: Int = 50): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        val resumeItems = runCatching {
            api.getResumeItems(s.userId, limit = limit).items
                .filter { it.id.isNotBlank() && (it.name.isNotBlank() || !it.originalTitle.isNullOrBlank()) }
                .map { it.toDomain(s.baseUrl, s.accessToken) }
        }.getOrDefault(emptyList())
        val played = runCatching {
            api.getItems(
                userId = s.userId,
                includeItemTypes = "Movie,Episode",
                filters = "IsPlayed",
                recursive = true,
                sortBy = "DatePlayed",
                sortOrder = "Descending",
                limit = limit
            ).items
                .filter { it.id.isNotBlank() && (it.name.isNotBlank() || !it.originalTitle.isNullOrBlank()) }
                .map { it.toDomain(s.baseUrl, s.accessToken) }
        }.getOrDefault(emptyList())
        (resumeItems + played)
            .filter { isPlayableMediaType(it) && it.title != "未命名条目" }
            .distinctBy { it.id }
            .take(limit)
    }

    suspend fun getPlayHistoryForSession(
        session: com.flox.tv.core.auth.ActiveSession,
        limit: Int = 20
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        if (session.accountId == authRepository.session.value?.accountId) {
            return@withContext getPlayHistory(limit)
        }
        val client = okHttpClient ?: return@withContext emptyList()
        val base = session.baseUrl.trimEnd('/')
        val results = mutableListOf<MediaItem>()
        val endpoints = listOf(
            "Users/${session.userId}/Items/Resume?Limit=$limit&Recursive=true&MediaTypes=Video&ImageTypeLimit=1&EnableImageTypes=Primary,Backdrop,Thumb&Fields=${EmbyApi.DEFAULT_FIELDS}",
            "Users/${session.userId}/Items?IncludeItemTypes=Movie,Episode&Filters=IsPlayed&Recursive=true&SortBy=DatePlayed&SortOrder=Descending&Limit=$limit&ImageTypeLimit=1&EnableImageTypes=Primary,Backdrop,Thumb&Fields=${EmbyApi.DEFAULT_FIELDS}"
        )
        for (ep in endpoints) {
            runCatching {
                val url = appendEmbyPath(base, ep)
                val req = Request.Builder()
                    .url(url)
                    .header("X-Emby-Token", session.accessToken)
                    .header("X-Emby-Authorization", authRepository.buildAuthorizationHeader(session.deviceId, session.accessToken))
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        val parsed = json.decodeFromString(QueryResultDto.serializer(BaseItemDto.serializer()), body)
                        results.addAll(
                            parsed.items
                                .filter { it.id.isNotBlank() && (it.name.isNotBlank() || !it.originalTitle.isNullOrBlank()) }
                                .map { it.toDomain(base, session.accessToken) }
                                .filter { isPlayableMediaType(it) && it.title != "未命名条目" }
                        )
                    }
                }
            }
        }
        results.distinctBy { it.id }.take(limit)
    }

    suspend fun getSimilarItems(itemId: String, limit: Int = 20): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        runCatching {
            api.getSimilarItems(itemId = itemId, userId = s.userId, limit = limit).items
                .map { it.toDomain(s.baseUrl, s.accessToken) }
                .filter { isPlayableMediaType(it) }
        }.getOrDefault(emptyList())
    }

    suspend fun getCurrentServerMediaCounts(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext (0 to 0)
        val movies = runCatching {
            api.getItems(userId = s.userId, includeItemTypes = "Movie", recursive = true, limit = 1).totalRecordCount
        }.getOrDefault(0)
        val series = runCatching {
            api.getItems(userId = s.userId, includeItemTypes = "Series", recursive = true, limit = 1).totalRecordCount
        }.getOrDefault(0)
        movies to series
    }

    suspend fun getFavoriteItems(includeItemTypes: String? = "Movie,Series", limit: Int = 60): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val s = requireSession()
            api.getItems(
                userId = s.userId,
                includeItemTypes = includeItemTypes,
                filters = "IsFavorite",
                recursive = true,
                sortBy = "SortName",
                sortOrder = "Ascending",
                limit = limit
            ).items.map { it.toDomain(s.baseUrl, s.accessToken) }
        }

    suspend fun getCollections(limit: Int = 100): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getItems(
            userId = s.userId,
            includeItemTypes = "BoxSet",
            recursive = true,
            sortBy = "SortName",
            sortOrder = "Ascending",
            limit = limit
        ).items.map { it.toDomain(s.baseUrl, s.accessToken) }
    }

    suspend fun getCollectionItems(collectionId: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getItems(
            userId = s.userId,
            parentId = collectionId,
            recursive = false,
            sortBy = "ProductionYear,SortName",
            sortOrder = "Ascending",
            limit = 200
        ).items.map { it.toDomain(s.baseUrl, s.accessToken) }
    }

    // ---- Library Filter/Sort Persistence ----

    suspend fun getLibraryFilterPref(libraryId: String): Pair<LibraryFilterMode, LibrarySortBy> =
        withContext(Dispatchers.IO) {
            val s = authRepository.session.value ?: return@withContext (LibraryFilterMode.ALL to LibrarySortBy.DATE_CREATED)
            val saved = cacheDao.getLibraryFilterPref("${s.accountId}_$libraryId")
            val filter = runCatching { LibraryFilterMode.valueOf(saved?.filterMode ?: "") }
                .getOrDefault(LibraryFilterMode.ALL)
            val sort = runCatching { LibrarySortBy.valueOf(saved?.sortBy ?: "") }
                .getOrDefault(LibrarySortBy.DATE_CREATED)
            filter to sort
        }

    suspend fun saveLibraryFilterPref(libraryId: String, filter: LibraryFilterMode, sort: LibrarySortBy) =
        withContext(Dispatchers.IO) {
            val s = authRepository.session.value ?: return@withContext
            cacheDao.upsertLibraryFilterPref(
                LibraryFilterPrefEntity(
                    prefKey = "${s.accountId}_$libraryId",
                    accountId = s.accountId,
                    libraryId = libraryId,
                    filterMode = filter.name,
                    sortBy = sort.name,
                    sortOrder = sort.defaultOrder
                )
            )
        }

    suspend fun getLibraryItems(
        parentId: String,
        collectionType: String,
        filterMode: LibraryFilterMode = LibraryFilterMode.ALL,
        sortBy: LibrarySortBy = LibrarySortBy.DATE_CREATED,
        startIndex: Int = 0,
        limit: Int = 60
    ): PagedItems = withContext(Dispatchers.IO) {
        val s = requireSession()
        val includeTypes = resolveIncludeItemTypes(collectionType)
        val res = api.getItems(
            userId = s.userId,
            parentId = parentId,
            includeItemTypes = includeTypes,
            filters = filterMode.embyFilter,
            recursive = true,
            sortBy = sortBy.embySort,
            sortOrder = sortBy.defaultOrder,
            startIndex = startIndex,
            limit = limit
        )
        PagedItems(
            items = res.items.map { it.toDomain(s.baseUrl, s.accessToken) }.filter { isPlayableMediaType(it) },
            totalCount = res.totalRecordCount
        )
    }

    // ---- Global Search & History ----

    suspend fun searchItems(query: String, limit: Int = 50): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        api.getItems(
            userId = s.userId,
            includeItemTypes = "Movie,Series,Episode,BoxSet",
            searchTerm = clean,
            recursive = true,
            sortBy = "SortName",
            sortOrder = "Ascending",
            limit = limit
        ).items.map { it.toDomain(s.baseUrl, s.accessToken) }
    }

    suspend fun getSearchHistory(): List<String> = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext emptyList()
        cacheDao.getSearchHistory(s.accountId).map { it.query }
    }

    suspend fun addSearchHistory(query: String) = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext
        cacheDao.upsertSearchHistory(
            SearchHistoryEntity(
                historyKey = "${s.accountId}_${clean.lowercase()}",
                accountId = s.accountId,
                query = clean,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearSearchHistory() = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext
        cacheDao.clearSearchHistory(s.accountId)
    }

    // ---- Favorite & Played Mutations (Long-Press Menu & Details) ----

    suspend fun setFavorite(itemId: String, favorite: Boolean): Boolean = withContext(Dispatchers.IO) {
        val s = requireSession()
        val res = if (favorite) api.markFavorite(s.userId, itemId) else api.unmarkFavorite(s.userId, itemId)
        res.isFavorite
    }

    suspend fun setPlayed(itemId: String, played: Boolean): Boolean = withContext(Dispatchers.IO) {
        val s = requireSession()
        val res = if (played) api.markPlayed(s.userId, itemId) else api.unmarkPlayed(s.userId, itemId)
        res.played
    }

    // ---- Details, Seasons, Episodes & Multi-Version Selection Memory ----

    suspend fun getItemDetail(itemId: String): MediaItem = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getItemDetail(s.userId, itemId).toDomain(s.baseUrl, s.accessToken)
    }

    suspend fun getSavedMediaSourceId(itemId: String): String? = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext null
        playbackStateDao.getSelection("${s.accountId}_$itemId")?.mediaSourceId
    }

    suspend fun saveMediaSourceId(itemId: String, mediaSourceId: String) = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext
        val key = "${s.accountId}_$itemId"
        val existing = playbackStateDao.getSelection(key)
        playbackStateDao.upsertSelection(
            (existing ?: MediaSelectionEntity(key, s.accountId, itemId)).copy(
                mediaSourceId = mediaSourceId,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun getSeasons(seriesId: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        val seasons = runCatching { api.getSeasons(seriesId, s.userId).items }.getOrNull()
        val resolved = if (!seasons.isNullOrEmpty()) {
            seasons
        } else {
            api.getItems(
                userId = s.userId,
                parentId = seriesId,
                includeItemTypes = "Season",
                recursive = false,
                sortBy = "IndexNumber,SortName",
                sortOrder = "Ascending",
                limit = 200
            ).items
        }
        resolved.map { it.toDomain(s.baseUrl, s.accessToken) }
    }

    suspend fun getEpisodes(seriesId: String, seasonId: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        val primary = fetchAllEpisodesPrimary(seriesId, seasonId, s.userId)
        val dtos = if (primary.isNotEmpty()) primary else fetchAllEpisodesFallback(seasonId, s.userId)
        dtos.map { it.toDomain(s.baseUrl, s.accessToken) }
    }

    private suspend fun fetchAllEpisodesPrimary(seriesId: String, seasonId: String, userId: String): List<BaseItemDto> {
        val all = mutableListOf<BaseItemDto>()
        var startIndex = 0
        val pageSize = 100
        while (true) {
            val page = runCatching {
                api.getEpisodes(seriesId, seasonId, userId, startIndex = startIndex, limit = pageSize)
            }.getOrNull() ?: return emptyList()
            if (page.items.isEmpty()) break
            all.addAll(page.items)
            startIndex += page.items.size
            if (all.size >= page.totalRecordCount || page.items.size < pageSize) break
        }
        return all
    }

    private suspend fun fetchAllEpisodesFallback(seasonId: String, userId: String): List<BaseItemDto> {
        val all = mutableListOf<BaseItemDto>()
        var startIndex = 0
        val pageSize = 100
        while (true) {
            val page = runCatching {
                api.getItems(
                    userId = userId,
                    parentId = seasonId,
                    includeItemTypes = "Episode",
                    recursive = false,
                    sortBy = "IndexNumber,SortName",
                    sortOrder = "Ascending",
                    startIndex = startIndex,
                    limit = pageSize
                )
            }.getOrNull() ?: break
            if (page.items.isEmpty()) break
            all.addAll(page.items)
            startIndex += page.items.size
            if (all.size >= page.totalRecordCount || page.items.size < pageSize) break
        }
        return all
    }

    suspend fun getPlaybackInfo(itemId: String, request: PlaybackInfoRequestDto): PlaybackInfoResponseDto =
        withContext(Dispatchers.IO) {
            api.getPlaybackInfo(itemId, request)
        }

    suspend fun reportPlaying(info: PlaybackStartInfoDto) = withContext(Dispatchers.IO) {
        runCatching { api.reportPlaying(info) }
    }

    suspend fun reportProgress(info: PlaybackProgressInfoDto) = withContext(Dispatchers.IO) {
        runCatching { api.reportProgress(info) }
    }

    suspend fun reportStopped(info: PlaybackStopInfoDto, wasTranscoding: Boolean) = withContext(Dispatchers.IO) {
        val s = authRepository.session.value
        runCatching { api.reportStopped(info) }
        if (wasTranscoding && s != null && info.playSessionId.isNotBlank()) {
            runCatching { api.stopActiveEncodings(s.deviceId, info.playSessionId) }
        }
    }


    // ---- Person Detail & Filmography ----

    suspend fun getPersonDetail(personId: String): PersonDetailModel = withContext(Dispatchers.IO) {
        val s = requireSession()
        val dto = api.getItemDetail(s.userId, personId)
        PersonDetailModel(
            id = dto.id,
            name = dto.name.ifBlank { "未知演职员" },
            overview = dto.overview.orEmpty(),
            birthDate = dto.premiereDate?.take(10),
            birthPlace = dto.productionLocations.firstOrNull(),
            portraitUrl = ImageUrlBuilder.primary(s.baseUrl, dto.id, dto.imageTags["Primary"], maxWidth = 480, accessToken = s.accessToken)
        )
    }

    suspend fun getItemsByPerson(personId: String, limit: Int = 60): List<MediaItem> = withContext(Dispatchers.IO) {
        val s = requireSession()
        api.getItems(
            userId = s.userId,
            includeItemTypes = "Movie,Series",
            personIds = personId,
            recursive = true,
            sortBy = "ProductionYear,SortName",
            sortOrder = "Descending",
            limit = limit
        ).items.map { it.toDomain(s.baseUrl, s.accessToken) }
    }

    // ---- Per-Item & Per-Series Selection Memory (Cross-Episode Carryover) ----

    suspend fun getSelectionMemory(itemId: String, seriesId: String? = null): MediaSelectionEntity? =
        withContext(Dispatchers.IO) {
            val s = authRepository.session.value ?: return@withContext null
            playbackStateDao.getSelection("${s.accountId}_$itemId")
                ?: seriesId?.takeIf { it.isNotBlank() }?.let {
                    playbackStateDao.getSelection("${s.accountId}_series_$it")
                }
        }

    suspend fun updateSelectionMemory(
        itemId: String,
        seriesId: String? = null,
        transform: (MediaSelectionEntity) -> MediaSelectionEntity
    ) = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext
        val itemKey = "${s.accountId}_$itemId"
        val base = playbackStateDao.getSelection(itemKey)
            ?: seriesId?.takeIf { it.isNotBlank() }?.let { playbackStateDao.getSelection("${s.accountId}_series_$it") }
            ?: MediaSelectionEntity(selectionKey = itemKey, accountId = s.accountId, itemId = itemId)
        val updatedItem = transform(base).copy(
            selectionKey = itemKey,
            accountId = s.accountId,
            itemId = itemId,
            updatedAtMs = System.currentTimeMillis()
        )
        playbackStateDao.upsertSelection(updatedItem)

        if (!seriesId.isNullOrBlank()) {
            val seriesKey = "${s.accountId}_series_$seriesId"
            playbackStateDao.upsertSelection(
                updatedItem.copy(
                    selectionKey = seriesKey,
                    itemId = seriesId,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    // ---- Intro / Outro Segments (Server MediaSegments -> Chapters -> Manual Season Memory) ----

    suspend fun getSeasonSegment(seriesId: String, seasonNumber: Int): SeasonSegmentEntity? =
        withContext(Dispatchers.IO) {
            val s = authRepository.session.value ?: return@withContext null
            playbackStateDao.getSeasonSegment("${s.accountId}_${seriesId}_S$seasonNumber")
        }

    suspend fun saveSeasonSegment(
        seriesId: String,
        seasonNumber: Int,
        transform: (SeasonSegmentEntity) -> SeasonSegmentEntity
    ): SeasonSegmentEntity? = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext null
        val key = "${s.accountId}_${seriesId}_S$seasonNumber"
        val existing = playbackStateDao.getSeasonSegment(key)
            ?: SeasonSegmentEntity(
                seasonKey = key,
                accountId = s.accountId,
                seriesId = seriesId,
                seasonNumber = seasonNumber
            )
        val updated = transform(existing).copy(updatedAtMs = System.currentTimeMillis())
        playbackStateDao.upsertSeasonSegment(updated)
        updated
    }

    suspend fun getResolvedSegments(item: MediaItem): List<MediaSegmentModel> = withContext(Dispatchers.IO) {
        val serverSegments = runCatching {
            api.getMediaSegments(item.id).items.mapNotNull { seg ->
                val type = when (seg.type.lowercase()) {
                    "intro", "opening" -> SegmentType.INTRO
                    "outro", "credits", "ending" -> SegmentType.OUTRO
                    else -> null
                } ?: return@mapNotNull null
                val startMs = seg.startTicks / 10_000L
                val endMs = seg.endTicks / 10_000L
                if (endMs > startMs) MediaSegmentModel(type, startMs, endMs, isManual = false) else null
            }
        }.getOrDefault(emptyList())

        // MITNC-1.0 v0.5.16: external skip databases (introdb / theotherdb), IMDb-keyed
        val externalSegments = if (serverSegments.isEmpty()) fetchExternalSkipSegments(item) else emptyList()

        val chapterSegments = if (serverSegments.isEmpty() && externalSegments.isEmpty()) {
            extractSegmentsFromChapters(item.chapters, item.runtimeMs)
        } else emptyList()

        val manualSegments = if (!item.seriesId.isNullOrBlank()) {
            val saved = getSeasonSegment(item.seriesId, item.seasonNumber ?: 1)
            buildList {
                if (saved?.introStartMs != null && saved.introEndMs != null && saved.introEndMs > saved.introStartMs) {
                    add(MediaSegmentModel(SegmentType.INTRO, saved.introStartMs, saved.introEndMs, isManual = true))
                }
                if (saved?.outroStartMs != null && saved.outroEndMs != null && saved.outroEndMs > saved.outroStartMs) {
                    add(MediaSegmentModel(SegmentType.OUTRO, saved.outroStartMs, saved.outroEndMs, isManual = true))
                }
            }
        } else emptyList()

        // Prefer server segments if available; manual season marks fill missing intro/outro (or override when server has none)
        val result = mutableListOf<MediaSegmentModel>()
        val intro = serverSegments.firstOrNull { it.type == SegmentType.INTRO }
            ?: externalSegments.firstOrNull { it.type == SegmentType.INTRO }
            ?: chapterSegments.firstOrNull { it.type == SegmentType.INTRO }
            ?: manualSegments.firstOrNull { it.type == SegmentType.INTRO }
        val outro = serverSegments.firstOrNull { it.type == SegmentType.OUTRO }
            ?: externalSegments.firstOrNull { it.type == SegmentType.OUTRO }
            ?: chapterSegments.firstOrNull { it.type == SegmentType.OUTRO }
            ?: manualSegments.firstOrNull { it.type == SegmentType.OUTRO }
        if (intro != null) result.add(intro)
        if (outro != null) result.add(outro)
        result
    }

    /** MITNC-1.0 v0.5.16: introdb.app + theotherdb.org segment lookup by IMDb id. */
    private fun fetchExternalSkipSegments(item: MediaItem): List<MediaSegmentModel> {
        val client = okHttpClient ?: return emptyList()
        val imdb = item.providerIds.entries.firstOrNull { it.key.equals("Imdb", true) }?.value
            ?.takeIf { it.isNotBlank() } ?: return emptyList()
        val season = item.seasonNumber ?: 1
        val episode = item.episodeNumber ?: 1
        val urls = listOf(
            "https://api.introdb.app/segments?imdb_id=$imdb&season=$season&episode=$episode",
            "https://api.theotherdb.org/segments?imdb_id=$imdb&season=$season&episode=$episode"
        )
        for (url in urls) {
            val parsed = runCatching {
                val req = Request.Builder().url(url).header("User-Agent", FloxHttpConstants.USER_AGENT).get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val body = resp.body?.string().orEmpty()
                    val root = org.json.JSONObject(body)
                    val out = mutableListOf<MediaSegmentModel>()
                    fun addSeg(key: String, type: SegmentType) {
                        val seg = root.optJSONObject(key) ?: return
                        val start = seg.optDouble("start_sec", seg.optDouble("start", -1.0))
                        val end = seg.optDouble("end_sec", seg.optDouble("end", -1.0))
                        if (start >= 0 && end > start) {
                            out.add(MediaSegmentModel(type, (start * 1000).toLong(), (end * 1000).toLong(), isManual = false))
                        }
                    }
                    addSeg("intro", SegmentType.INTRO)
                    addSeg("outro", SegmentType.OUTRO)
                    addSeg("credits", SegmentType.OUTRO)
                    out
                }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    suspend fun fetchSubtitleText(url: String): String? = withContext(Dispatchers.IO) {
        val client = okHttpClient ?: return@withContext null
        runCatching {
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }


    // ---- Local Trailers, Trickplay & Cross-Server Version Aggregation ----

    suspend fun getLocalTrailers(itemId: String): List<TrailerModel> = withContext(Dispatchers.IO) {
        val s = authRepository.session.value ?: return@withContext emptyList()
        runCatching {
            api.getLocalTrailers(s.userId, itemId).map { dto ->
                TrailerModel(title = dto.name.ifBlank { "预告片" }, localItemId = dto.id)
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Builds Emby Trickplay/ThumbnailSet preview URL for scrub preview.
     * Returns null if runtime is unknown; UI hides gracefully on 404 without jank.
     */
    fun buildTrickplayThumbUrl(itemId: String, mediaSourceId: String?, positionMs: Long): String? {
        val s = authRepository.session.value ?: return null
        if (positionMs < 0L) return null
        val index = (positionMs / 10_000L).toInt().coerceAtLeast(0)
        val base = s.baseUrl.trimEnd('/')
        val msPart = mediaSourceId?.takeIf { it.isNotBlank() }?.let { "&mediaSourceId=$it" }.orEmpty()
        return "$base/Videos/$itemId/Trickplay/320/$index.jpg?api_key=${s.accessToken}$msPart"
    }

    /**
     * Queries other saved Emby servers in parallel for the same movie/series (matched by IMDb/TMDB ID or title+year).
     */
    suspend fun findCrossServerVersions(item: MediaItem): List<CrossServerVersionModel> = withContext(Dispatchers.IO) {
        val current = authRepository.session.value ?: return@withContext emptyList()
        val client = okHttpClient ?: return@withContext emptyList()
        val (accounts, _) = authRepository.getAllAccountsAndRoutes()
        val others = accounts.filter { it.id != current.accountId }
        if (others.isEmpty()) return@withContext emptyList()

        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
        val results = mutableListOf<CrossServerVersionModel>()

        for (otherAcc in others) {
            val remoteSession = authRepository.resolveSessionForAccount(otherAcc.id) ?: continue
            runCatching {
                val base = remoteSession.baseUrl.trimEnd('/')
                val encodedTerm = java.net.URLEncoder.encode(item.title, "UTF-8")
                val typeParam = if (item.type == MediaType.SERIES) "Series" else "Movie"
                val url = appendEmbyPath(base, "Users/${remoteSession.userId}/Items?SearchTerm=$encodedTerm&IncludeItemTypes=$typeParam&Recursive=true&Fields=MediaSources,ProviderIds,ProductionYear&Limit=8")
                val req = Request.Builder()
                    .url(url)
                    .header("X-Emby-Token", remoteSession.accessToken)
                    .header("Accept", "application/json")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string().orEmpty()
                    val parsed = json.decodeFromString<QueryResultDto<BaseItemDto>>(body)
                    val matched = parsed.items.firstOrNull { cand ->
                        val sameImdb = !item.providerIds["Imdb"].isNullOrBlank() &&
                            cand.providerIds["Imdb"].equals(item.providerIds["Imdb"], ignoreCase = true)
                        val sameTmdb = !item.providerIds["Tmdb"].isNullOrBlank() &&
                            cand.providerIds["Tmdb"].equals(item.providerIds["Tmdb"], ignoreCase = true)
                        val sameTitleYear = cand.name.equals(item.title, ignoreCase = true) &&
                            (item.year == null || cand.productionYear == null || cand.productionYear == item.year)
                        sameImdb || sameTmdb || sameTitleYear
                    }
                    matched?.mediaSources?.forEach { ms ->
                        val vStream = ms.mediaStreams.firstOrNull { it.type.equals("Video", ignoreCase = true) }
                        val res = when {
                            (vStream?.width ?: 0) >= 3800 -> "4K"
                            (vStream?.width ?: 0) >= 1900 -> "1080P"
                            (vStream?.width ?: 0) >= 1200 -> "720P"
                            else -> ms.container.orEmpty().uppercase()
                        }
                        val label = "[${remoteSession.serverName}] ${ms.name ?: res}".trim()
                        results.add(
                            CrossServerVersionModel(
                                accountId = remoteSession.accountId,
                                serverName = remoteSession.serverName,
                                itemId = matched.id,
                                mediaSourceId = ms.id,
                                label = label,
                                isCurrentServer = false
                            )
                        )
                    }
                }
            }
        }
        results
    }

    suspend fun getPlaybackInfoForSession(
        session: com.flox.tv.core.auth.ActiveSession,
        itemId: String,
        request: PlaybackInfoRequestDto
    ): PlaybackInfoResponseDto = withContext(Dispatchers.IO) {
        val current = authRepository.session.value
        if (current != null && current.accountId == session.accountId) {
            return@withContext api.getPlaybackInfo(itemId, request)
        }
        val client = okHttpClient ?: throw IllegalStateException("OkHttpClient unavailable")
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true; encodeDefaults = true }
        val base = session.baseUrl.trimEnd('/')
        val bodyStr = json.encodeToString(PlaybackInfoRequestDto.serializer(), request)
        val req = Request.Builder()
            .url(appendEmbyPath(base, "Items/$itemId/PlaybackInfo"))
            .header("X-Emby-Token", session.accessToken)
            .header("X-Emby-Authorization", authRepository.buildAuthorizationHeader(session.deviceId, session.accessToken))
            .post(okhttp3.RequestBody.create("application/json; charset=utf-8".toMediaType(), bodyStr))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code} ${resp.message}")
            json.decodeFromString(PlaybackInfoResponseDto.serializer(), resp.body?.string().orEmpty())
        }
    }

    suspend fun reportPlaybackForSession(
        session: com.flox.tv.core.auth.ActiveSession,
        path: String,
        bodyJson: String
    ) = withContext(Dispatchers.IO) {
        val client = okHttpClient ?: return@withContext
        val base = session.baseUrl.trimEnd('/')
        runCatching {
            val req = Request.Builder()
                .url(appendEmbyPath(base, path))
                .header("X-Emby-Token", session.accessToken)
                .header("X-Emby-Authorization", authRepository.buildAuthorizationHeader(session.deviceId, session.accessToken))
                .post(okhttp3.RequestBody.create("application/json; charset=utf-8".toMediaType(), bodyJson))
                .build()
            client.newCall(req).execute().close()
        }
    }

    companion object {
        fun extractSegmentsFromChapters(chapters: List<ChapterModel>, runtimeMs: Long): List<MediaSegmentModel> {
            if (chapters.isEmpty()) return emptyList()
            val sorted = chapters.sortedBy { it.startMs }
            val result = mutableListOf<MediaSegmentModel>()
            sorted.forEachIndexed { idx, ch ->
                val name = ch.name.trim().lowercase()
                val nextStart = sorted.getOrNull(idx + 1)?.startMs ?: runtimeMs
                if (nextStart <= ch.startMs) return@forEachIndexed
                when {
                    name.contains("intro") || name.contains("opening") || name == "op" || name.contains("片头") -> {
                        if (result.none { it.type == SegmentType.INTRO }) {
                            result.add(MediaSegmentModel(SegmentType.INTRO, ch.startMs, nextStart, isManual = false))
                        }
                    }
                    name.contains("outro") || name.contains("credits") || name.contains("ending") || name == "ed" || name.contains("片尾") -> {
                        if (result.none { it.type == SegmentType.OUTRO }) {
                            result.add(MediaSegmentModel(SegmentType.OUTRO, ch.startMs, nextStart, isManual = false))
                        }
                    }
                }
            }
            return result
        }

        fun defaultHomeSectionConfigs(): List<HomeSectionConfig> = listOf(
            HomeSectionConfig("resume", "继续观看", enabled = true, sortOrder = 0),
            HomeSectionConfig("latest_movies", "最新电影", enabled = true, sortOrder = 1),
            HomeSectionConfig("latest_series", "最新剧集", enabled = true, sortOrder = 2),
            HomeSectionConfig("favorites", "我的收藏", enabled = true, sortOrder = 3),
            HomeSectionConfig("charts", "热门榜单", enabled = true, sortOrder = 4)
        )
    }
}


/**
 * Strict Emby item type filter per Flow behavior spec:
 * Never returns null on mixed/unknown libraries so Person, Genre, Studio, or Folder items never leak into media rows.
 */
fun resolveIncludeItemTypes(collectionType: String): String = when (collectionType.trim().lowercase()) {
    "movies" -> "Movie"
    "tvshows" -> "Series"
    "boxsets" -> "BoxSet"
    "homevideos", "photos" -> "Video,Movie"
    "musicvideos" -> "MusicVideo"
    "mixed" -> "Movie,Series,Video"
    else -> "Movie,Series"
}


internal fun appendEmbyPath(baseUrl: String, subPath: String): String =
    EmbyUrlResolver.joinRelativePreservingBasePrefix(baseUrl, subPath)
