package com.flox.tv.core.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

import kotlinx.serialization.Serializable

@Serializable
enum class MediaType {
    MOVIE,
    SERIES,
    SEASON,
    EPISODE,
    BOXSET,
    MUSIC,
    PERSON,
    UNKNOWN
}

@Serializable
data class LibraryView(
    val id: String,
    val name: String,
    val collectionType: String,
    val imageUrl: String?,
    val isSupported: Boolean
)

@Serializable
data class MediaItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val type: MediaType = MediaType.UNKNOWN,
    val overview: String = "",
    val year: Int? = null,
    val rating: Float? = null,
    val runtimeMs: Long = 0L,
    val playbackPositionMs: Long = 0L,
    val played: Boolean = false,
    val isFavorite: Boolean = false,
    val genres: List<String> = emptyList(),
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val mediaSources: List<MediaSourceModel> = emptyList(),
    val people: List<PersonModel> = emptyList(),
    val chapters: List<ChapterModel> = emptyList(),
    val providerIds: Map<String, String> = emptyMap(),
    val videoType: String? = null,
    val remoteTrailerUrls: List<String> = emptyList()
) {
    val progressFraction: Float
        get() = if (runtimeMs > 0 && playbackPositionMs > 0) {
            (playbackPositionMs.toFloat() / runtimeMs.toFloat()).coerceIn(0f, 1f)
        } else 0f

    val remainingMinutes: Int
        get() = if (runtimeMs > playbackPositionMs) {
            ((runtimeMs - playbackPositionMs) / 60_000L).toInt().coerceAtLeast(1)
        } else 0

    /** Display title for Hero & Continue Watching: never show bare episode number without series name. */
    val displayTitle: String
        get() = if (type == MediaType.EPISODE && !seriesName.isNullOrBlank() && !title.startsWith(seriesName)) {
            "$seriesName · $title"
        } else {
            title
        }
}

@Serializable
data class ChapterModel(
    val name: String,
    val startMs: Long
)

@Serializable
enum class SegmentType { INTRO, OUTRO }

@Serializable
data class MediaSegmentModel(
    val type: SegmentType,
    val startMs: Long,
    val endMs: Long,
    val isManual: Boolean = false
)

@Serializable
data class PersonDetailModel(
    val id: String,
    val name: String,
    val overview: String = "",
    val birthDate: String? = null,
    val birthPlace: String? = null,
    val portraitUrl: String? = null
)

@Serializable
data class PersonModel(
    val id: String,
    val name: String,
    val role: String? = null,
    val type: String? = null,
    val imageUrl: String? = null
)

@Serializable
data class MediaSourceModel(
    val id: String,
    val name: String,
    val container: String,
    val bitrate: Int,
    val runtimeMs: Long,
    val supportsDirectPlay: Boolean,
    val supportsDirectStream: Boolean,
    val supportsTranscoding: Boolean,
    val directStreamUrl: String? = null,
    val transcodingUrl: String? = null,
    val videoStream: VideoStreamModel? = null,
    val audioStreams: List<AudioStreamModel> = emptyList(),
    val subtitleStreams: List<SubtitleStreamModel> = emptyList(),
    val path: String = ""
)

@Serializable
data class VideoStreamModel(
    val index: Int,
    val codec: String,
    val width: Int,
    val height: Int,
    val bitrate: Int,
    val fps: Float,
    val videoRange: String,
    val videoRangeType: String,
    val profile: String
) {
    val resolutionLabel: String
        get() = when {
            width >= 3800 || height >= 2000 -> "4K"
            width >= 1900 || height >= 1000 -> "1080P"
            width >= 1200 || height >= 700 -> "720P"
            height > 0 -> "${height}P"
            else -> ""
        }

    val hdrLabel: String
        get() {
            val combined = "$videoRange $videoRangeType $profile".uppercase()
            return when {
                combined.contains("DOVI") || combined.contains("DOLBY") -> "Dolby Vision"
                combined.contains("HDR10+") || combined.contains("HDR10PLUS") -> "HDR10+"
                combined.contains("HLG") -> "HLG"
                combined.contains("HDR") -> "HDR10"
                else -> "SDR"
            }
        }
}

@Serializable
data class AudioStreamModel(
    val index: Int,
    val codec: String,
    val language: String,
    val title: String,
    val channels: Int,
    val sampleRate: Int,
    val isDefault: Boolean
)

@Serializable
data class SubtitleStreamModel(
    val index: Int,
    val codec: String,
    val language: String,
    val title: String,
    val isExternal: Boolean,
    val isDefault: Boolean,
    val isForced: Boolean,
    val deliveryUrl: String? = null
)

object ImageUrlBuilder {
    private fun buildImageUrl(
        baseUrl: String,
        itemId: String,
        imageType: String,
        tag: String?,
        maxWidth: Int,
        accessToken: String?
    ): String? {
        if (itemId.isBlank() || tag.isNullOrBlank()) return null
        val parsedBase = baseUrl.trim().toHttpUrlOrNull() ?: return null
        val builder = parsedBase.newBuilder()
            .addPathSegment("Items")
            .addPathSegment(itemId)
            .addPathSegment("Images")
            .addPathSegment(imageType)
            .addQueryParameter("maxWidth", maxWidth.toString())
            .addQueryParameter("quality", "90")
            .addQueryParameter("tag", tag)
        if (!accessToken.isNullOrBlank()) {
            builder.addQueryParameter("api_key", accessToken)
        }
        return builder.build().toString()
    }

    fun primary(baseUrl: String, itemId: String, tag: String?, maxWidth: Int = 360, accessToken: String? = null): String? =
        buildImageUrl(baseUrl, itemId, "Primary", tag, maxWidth, accessToken)

    fun backdrop(baseUrl: String, itemId: String, tag: String?, maxWidth: Int = 1280, accessToken: String? = null): String? =
        buildImageUrl(baseUrl, itemId, "Backdrop", tag, maxWidth, accessToken)

    fun thumb(baseUrl: String, itemId: String, tag: String?, maxWidth: Int = 560, accessToken: String? = null): String? =
        buildImageUrl(baseUrl, itemId, "Thumb", tag, maxWidth, accessToken)
}

fun BaseItemDto.toDomain(baseUrl: String, accessToken: String? = null): MediaItem {
    val mediaType = when (type.lowercase()) {
        "movie", "video", "musicvideo" -> MediaType.MOVIE
        "series" -> MediaType.SERIES
        "season" -> MediaType.SEASON
        "episode" -> MediaType.EPISODE
        "boxset" -> MediaType.BOXSET
        "musicalbum", "audio" -> MediaType.MUSIC
        "person" -> MediaType.PERSON
        else -> MediaType.UNKNOWN
    }

    val primaryTag = imageTags["Primary"]
    val thumbTag = imageTags["Thumb"]
    val posterUrl = ImageUrlBuilder.primary(baseUrl, id, primaryTag, maxWidth = 380, accessToken = accessToken)
        ?: ImageUrlBuilder.thumb(baseUrl, id, thumbTag, maxWidth = 480, accessToken = accessToken)

    val backdropTag = backdropImageTags.firstOrNull()
    val backdropUrl = if (!backdropTag.isNullOrBlank()) {
        ImageUrlBuilder.backdrop(baseUrl, id, backdropTag, accessToken = accessToken)
    } else {
        val parentTag = parentBackdropImageTags.firstOrNull()
        val parentId = parentBackdropItemId ?: seriesId
        if (!parentId.isNullOrBlank() && !parentTag.isNullOrBlank()) {
            ImageUrlBuilder.backdrop(baseUrl, parentId, parentTag, accessToken = accessToken)
        } else {
            ImageUrlBuilder.thumb(baseUrl, id, thumbTag, maxWidth = 1280, accessToken = accessToken)
                ?: ImageUrlBuilder.primary(baseUrl, id, primaryTag, maxWidth = 1280, accessToken = accessToken)
        }
    }

    val epSubtitle = if (mediaType == MediaType.EPISODE) {
        val s = parentIndexNumber?.let { "S%02d".format(it) }.orEmpty()
        val e = indexNumber?.let { "E%02d".format(it) }.orEmpty()
        listOfNotNull(seriesName, "$s$e".ifBlank { null }).joinToString(" · ").ifBlank { null }
    } else {
        productionYear?.toString()
    }

    return MediaItem(
        id = id,
        title = name.ifBlank { originalTitle.orEmpty().ifBlank { "未命名条目" } },
        subtitle = epSubtitle,
        type = mediaType,
        overview = overview.orEmpty(),
        year = productionYear,
        rating = communityRating,
        runtimeMs = (runTimeTicks ?: 0L) / 10_000L,
        playbackPositionMs = (userData?.playbackPositionTicks ?: 0L) / 10_000L,
        played = userData?.played == true,
        isFavorite = userData?.isFavorite == true,
        genres = genres,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        seriesId = seriesId,
        seriesName = seriesName,
        seasonId = seasonId,
        seasonNumber = parentIndexNumber,
        episodeNumber = indexNumber,
        mediaSources = mediaSources.map { it.toDomain() },
        chapters = chapters.map { ch ->
            ChapterModel(name = ch.name.orEmpty(), startMs = ch.startPositionTicks / 10_000L)
        },
        people = people.take(15).map { p ->
            PersonModel(
                id = p.id,
                name = p.name,
                role = p.role,
                type = p.type,
                imageUrl = ImageUrlBuilder.primary(baseUrl, p.id, p.primaryImageTag, maxWidth = 220, accessToken = accessToken)
            )
        },
        providerIds = providerIds.mapValues { it.value.trim() }.filterValues { it.isNotBlank() },
        videoType = videoType,
        remoteTrailerUrls = remoteTrailers.mapNotNull { it.url?.takeIf { u -> u.isNotBlank() } }
    )
}

fun MediaSourceDto.toDomain(): MediaSourceModel {
    val video = mediaStreams.firstOrNull { it.type.equals("Video", ignoreCase = true) }?.let { v ->
        VideoStreamModel(
            index = v.index,
            codec = v.codec.orEmpty().lowercase(),
            width = v.width ?: 0,
            height = v.height ?: 0,
            bitrate = v.bitRate ?: (bitrate ?: 0),
            fps = v.realFrameRate ?: v.averageFrameRate ?: 0f,
            videoRange = v.videoRange.orEmpty(),
            videoRangeType = v.videoRangeType.orEmpty(),
            profile = v.profile.orEmpty()
        )
    }
    val audios = mediaStreams
        .filter { it.type.equals("Audio", ignoreCase = true) }
        .map { a ->
            AudioStreamModel(
                index = a.index,
                codec = a.codec.orEmpty().lowercase(),
                language = a.language.orEmpty(),
                title = a.displayTitle ?: a.title ?: "${a.language.orEmpty().uppercase()} ${a.codec.orEmpty().uppercase()}".trim(),
                channels = a.channels ?: 2,
                sampleRate = a.sampleRate ?: 48000,
                isDefault = a.isDefault
            )
        }
    val subs = mediaStreams
        .filter { it.type.equals("Subtitle", ignoreCase = true) }
        .map { s ->
            SubtitleStreamModel(
                index = s.index,
                codec = s.codec.orEmpty().lowercase(),
                language = s.language.orEmpty(),
                title = s.displayTitle ?: s.title ?: "${s.language.orEmpty().uppercase()} ${s.codec.orEmpty().uppercase()}".trim(),
                isExternal = s.isExternal,
                isDefault = s.isDefault,
                isForced = s.isForced,
                deliveryUrl = s.deliveryUrl
            )
        }

    return MediaSourceModel(
        id = id,
        name = name.orEmpty().ifBlank { "默认版本" },
        container = container.orEmpty().lowercase(),
        bitrate = bitrate ?: (video?.bitrate ?: 0),
        runtimeMs = (runTimeTicks ?: 0L) / 10_000L,
        supportsDirectPlay = supportsDirectPlay,
        supportsDirectStream = supportsDirectStream,
        supportsTranscoding = supportsTranscoding,
        directStreamUrl = directStreamUrl,
        transcodingUrl = transcodingUrl,
        videoStream = video,
        audioStreams = audios,
        subtitleStreams = subs,
        path = path.orEmpty()
    )
}

@Serializable
data class CrossServerVersionModel(
    val accountId: String,
    val serverName: String,
    val itemId: String,
    val mediaSourceId: String,
    val label: String,
    val isCurrentServer: Boolean = false
)

@Serializable
data class TrailerModel(
    val title: String,
    val localItemId: String? = null,
    val externalUrl: String? = null
)
