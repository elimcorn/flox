package com.flox.tv

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.tvprovider.media.tv.Channel
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import com.flox.tv.core.data.EmbyRepository
import com.flox.tv.core.data.MediaItem
import com.flox.tv.core.data.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Publishes Flox "Continue Watching" & "Latest" programs to Android TV Home Screen Channels (API 26+).
 * Clicking a card deep-links via `flox://play/<id>` or `flox://detail/<id>`.
 * Silently no-ops on API < 26, phones/tablets, or launchers without TvProvider support.
 */
class TvHomeChannelPublisher(
    private val context: Context,
    private val embyRepository: EmbyRepository
) {
    private val prefs = context.getSharedPreferences("flox_tv_channel", Context.MODE_PRIVATE)

    @SuppressLint("RestrictedApi")
    suspend fun syncChannel(enabled: Boolean) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return@withContext
        if (!enabled) return@withContext

        runCatching {
            val resumeItems = runCatching { embyRepository.getResumeItems(limit = 8) }.getOrDefault(emptyList())
            val latestMovies = runCatching { embyRepository.getLatestMovies(limit = 8) }.getOrDefault(emptyList())
            val combined = (resumeItems + latestMovies).distinctBy { it.id }.take(12)
            if (combined.isEmpty()) return@withContext

            val channelId = ensureDefaultChannel() ?: return@withContext
            val resolver = context.contentResolver

            // Clear old preview programs in our channel before republishing fresh list
            resolver.delete(
                TvContractCompat.buildPreviewProgramsUriForChannel(channelId),
                null,
                null
            )

            combined.forEachIndexed { index, item ->
                val isResume = resumeItems.any { it.id == item.id }
                val deepLink = if (isResume && item.type != MediaType.SERIES) {
                    Uri.parse("flox://play/${item.id}?pos=${item.playbackPositionMs}")
                } else {
                    Uri.parse("flox://detail/${item.id}")
                }
                val programType = when (item.type) {
                    MediaType.SERIES -> TvContractCompat.PreviewPrograms.TYPE_TV_SERIES
                    MediaType.EPISODE -> TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE
                    else -> TvContractCompat.PreviewPrograms.TYPE_MOVIE
                }
                val builder = PreviewProgram.Builder()
                    .setChannelId(channelId)
                    .setType(programType)
                    .setTitle(item.title)
                    .setDescription(item.overview.take(200))
                    .setIntentUri(deepLink)
                    .setInternalProviderId(item.id)
                    .setWeight(combined.size - index)
                    .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)

                val art = item.posterUrl ?: item.backdropUrl
                if (!art.isNullOrBlank()) {
                    builder.setPosterArtUri(Uri.parse(art))
                }
                if (item.runtimeMs > 0L) {
                    builder.setDurationMillis(item.runtimeMs.toInt().coerceAtLeast(1))
                }
                if (item.playbackPositionMs > 0L) {
                    builder.setLastPlaybackPositionMillis(item.playbackPositionMs.toInt().coerceAtLeast(0))
                }
                resolver.insert(TvContractCompat.PreviewPrograms.CONTENT_URI, builder.build().toContentValues())
            }
        }
    }

    @SuppressLint("RestrictedApi")
    private fun ensureDefaultChannel(): Long? {
        val existingId = prefs.getLong(KEY_CHANNEL_ID, -1L)
        if (existingId > 0L) {
            val uri = TvContractCompat.buildChannelUri(existingId)
            val exists = runCatching {
                context.contentResolver.query(uri, arrayOf(TvContractCompat.Channels._ID), null, null, null)?.use {
                    it.moveToFirst()
                } == true
            }.getOrDefault(false)
            if (exists) return existingId
        }

        val channel = Channel.Builder()
            .setType(TvContractCompat.Channels.TYPE_PREVIEW)
            .setDisplayName("Flox 继续观看与最新入库")
            .setAppLinkIntentUri(Uri.parse("flox://home"))
            .setInternalProviderId("flox_main_channel")
            .build()

        val insertedUri = context.contentResolver.insert(
            TvContractCompat.Channels.CONTENT_URI,
            channel.toContentValues()
        ) ?: return null

        val newId = ContentUris.parseId(insertedUri)
        if (newId > 0L) {
            prefs.edit().putLong(KEY_CHANNEL_ID, newId).apply()
            runCatching { TvContractCompat.requestChannelBrowsable(context, newId) }
            return newId
        }
        return null
    }

    companion object {
        private const val KEY_CHANNEL_ID = "default_channel_id"
    }
}
