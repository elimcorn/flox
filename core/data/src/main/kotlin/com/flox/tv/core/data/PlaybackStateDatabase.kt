package com.flox.tv.core.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert

/**
 * Isolated Room DB #3: PlaybackStateDatabase.
 * Stores per-item / per-series multi-version, audio/subtitle/secondary-subtitle,
 * danmaku state/source/mapping, and manual per-season intro/outro segment memory.
 */
@Entity(tableName = "media_selection_memory")
data class MediaSelectionEntity(
    @PrimaryKey val selectionKey: String, // "${accountId}_${itemOrSeriesId}"
    val accountId: String,
    val itemId: String,
    val mediaSourceId: String? = null,
    val audioLanguage: String? = null,
    val audioTrackTitle: String? = null,
    val subtitleLanguage: String? = null,
    val subtitleTrackTitle: String? = null,
    val subtitlesDisabled: Boolean = false,
    val secondarySubtitleIndex: Int? = null,
    val secondarySubtitleLang: String? = null,
    val danmakuEnabled: Boolean? = null,
    val danmakuSourceUrl: String? = null,
    val dandanAnimeId: Int? = null,
    val dandanAnimeTitle: String? = null,
    val dandanEpisodeOffset: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "season_segment_memory")
data class SeasonSegmentEntity(
    @PrimaryKey val seasonKey: String, // "${accountId}_${seriesId}_S${seasonNumber}"
    val accountId: String,
    val seriesId: String,
    val seasonNumber: Int,
    val introStartMs: Long? = null,
    val introEndMs: Long? = null,
    val outroStartMs: Long? = null,
    val outroEndMs: Long? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Dao
interface PlaybackStateDao {
    @Query("SELECT * FROM media_selection_memory WHERE selectionKey = :key LIMIT 1")
    suspend fun getSelection(key: String): MediaSelectionEntity?

    @Upsert
    suspend fun upsertSelection(entity: MediaSelectionEntity)

    @Query("SELECT * FROM season_segment_memory WHERE seasonKey = :seasonKey LIMIT 1")
    suspend fun getSeasonSegment(seasonKey: String): SeasonSegmentEntity?

    @Upsert
    suspend fun upsertSeasonSegment(entity: SeasonSegmentEntity)

    @Query("SELECT * FROM media_selection_memory")
    suspend fun getAllSelections(): List<MediaSelectionEntity>

    @Query("SELECT * FROM season_segment_memory")
    suspend fun getAllSeasonSegments(): List<SeasonSegmentEntity>
}

@Database(
    entities = [MediaSelectionEntity::class, SeasonSegmentEntity::class],
    version = 2,
    exportSchema = false
)
abstract class PlaybackStateDatabase : RoomDatabase() {
    abstract fun playbackStateDao(): PlaybackStateDao

    companion object {
        fun create(context: Context): PlaybackStateDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                PlaybackStateDatabase::class.java,
                "flox_playback_state.db"
            ).fallbackToDestructiveMigration(dropAllTables = true).build()
        }
    }
}
