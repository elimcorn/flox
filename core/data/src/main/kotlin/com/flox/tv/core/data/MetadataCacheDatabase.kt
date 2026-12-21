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
 * Isolated Room DB #4: MetadataCacheDatabase.
 * Keeps Phase 3 external ratings, TMDB enrichment, and chart caches completely separate
 * from AccountDatabase, ContentCacheDatabase, and PlaybackStateDatabase so v0.3.0 -> v0.4.0
 * in-place upgrades preserve 100% of user data without schema conflicts.
 */
@Entity(tableName = "external_ratings_cache")
data class ExternalRatingEntity(
    @PrimaryKey val itemId: String,
    val doubanScore: String? = null,
    val imdbScore: String? = null,
    val rottenTomatoesScore: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "tmdb_enrichment_cache")
data class TmdbEnrichmentEntity(
    @PrimaryKey val itemId: String,
    val tmdbId: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val overview: String? = null,
    val trailerUrl: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "chart_feed_cache")
data class ChartCacheEntity(
    @PrimaryKey val sourceKey: String,
    val payloadJson: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Dao
interface MetadataCacheDao {
    @Query("SELECT * FROM external_ratings_cache WHERE itemId = :itemId LIMIT 1")
    suspend fun getRating(itemId: String): ExternalRatingEntity?

    @Upsert
    suspend fun upsertRating(entity: ExternalRatingEntity)

    @Query("SELECT * FROM tmdb_enrichment_cache WHERE itemId = :itemId LIMIT 1")
    suspend fun getTmdb(itemId: String): TmdbEnrichmentEntity?

    @Upsert
    suspend fun upsertTmdb(entity: TmdbEnrichmentEntity)

    @Query("SELECT * FROM chart_feed_cache WHERE sourceKey = :key LIMIT 1")
    suspend fun getChart(key: String): ChartCacheEntity?

    @Upsert
    suspend fun upsertChart(entity: ChartCacheEntity)
}

@Database(
    entities = [ExternalRatingEntity::class, TmdbEnrichmentEntity::class, ChartCacheEntity::class],
    version = 1,
    exportSchema = false
)
abstract class MetadataCacheDatabase : RoomDatabase() {
    abstract fun metadataCacheDao(): MetadataCacheDao

    companion object {
        fun create(context: Context): MetadataCacheDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                MetadataCacheDatabase::class.java,
                "flox_metadata_cache.db"
            ).fallbackToDestructiveMigration(dropAllTables = true).build()
        }
    }
}
