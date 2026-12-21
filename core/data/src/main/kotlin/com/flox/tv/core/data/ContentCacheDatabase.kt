package com.flox.tv.core.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(tableName = "home_section_cache")
data class HomeSectionCacheEntity(
    @PrimaryKey val cacheKey: String,
    val accountId: String,
    val sectionId: String,
    val title: String,
    val itemsJson: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "home_section_prefs")
data class HomeSectionPrefEntity(
    @PrimaryKey val prefKey: String,
    val accountId: String,
    val sectionId: String,
    val title: String,
    val enabled: Boolean = true,
    val sortOrder: Int = 0
)

@Entity(tableName = "library_filter_prefs")
data class LibraryFilterPrefEntity(
    @PrimaryKey val prefKey: String,
    val accountId: String,
    val libraryId: String,
    val filterMode: String = "ALL",
    val sortBy: String = "DATE_CREATED",
    val sortOrder: String = "Descending"
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val historyKey: String,
    val accountId: String,
    val query: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Dao
interface ContentCacheDao {
    @Query("SELECT * FROM home_section_cache WHERE accountId = :accountId")
    suspend fun getHomeCaches(accountId: String): List<HomeSectionCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHomeCache(entity: HomeSectionCacheEntity)

    @Query("DELETE FROM home_section_cache WHERE accountId = :accountId")
    suspend fun clearHomeCaches(accountId: String)

    @Query("SELECT * FROM home_section_prefs WHERE accountId = :accountId ORDER BY sortOrder ASC")
    suspend fun getHomeSectionPrefs(accountId: String): List<HomeSectionPrefEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHomeSectionPrefs(prefs: List<HomeSectionPrefEntity>)

    @Query("SELECT * FROM library_filter_prefs WHERE prefKey = :prefKey LIMIT 1")
    suspend fun getLibraryFilterPref(prefKey: String): LibraryFilterPrefEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLibraryFilterPref(pref: LibraryFilterPrefEntity)

    @Query("SELECT * FROM search_history WHERE accountId = :accountId ORDER BY updatedAtMs DESC LIMIT 15")
    suspend fun getSearchHistory(accountId: String): List<SearchHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchHistory(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE accountId = :accountId")
    suspend fun clearSearchHistory(accountId: String)
}

@Database(
    entities = [
        HomeSectionCacheEntity::class,
        HomeSectionPrefEntity::class,
        LibraryFilterPrefEntity::class,
        SearchHistoryEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ContentCacheDatabase : RoomDatabase() {
    abstract fun contentCacheDao(): ContentCacheDao

    companion object {
        fun create(context: Context): ContentCacheDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                ContentCacheDatabase::class.java,
                "flox_content_cache.db"
            ).build()
    }
}
