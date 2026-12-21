package com.flox.tv.core.auth

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val serverId: String,
    val serverName: String,
    val userId: String,
    val username: String,
    val displayName: String,
    val encryptedPassword: String,
    val encryptedToken: String,
    val avatarKey: String = "avatar_01",
    val accentHex: String = "#3B82F6",
    val isActive: Boolean = false,
    val sortOrder: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "server_routes",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("accountId")]
)
data class ServerRouteEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val label: String,
    val baseUrl: String,
    val isSelected: Boolean = false,
    val lastLatencyMs: Long = -1L,
    val lastAvailable: Boolean = true,
    val allowSelfSignedCert: Boolean = false
)

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY sortOrder ASC, updatedAtMs DESC")
    fun observeAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY sortOrder ASC, updatedAtMs DESC")
    suspend fun getAllAccounts(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveAccount(): AccountEntity?

    @Query("SELECT * FROM accounts WHERE id = :accountId LIMIT 1")
    suspend fun getAccountById(accountId: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccount(account: AccountEntity)

    @Query("UPDATE accounts SET displayName = :displayName, avatarKey = :avatarKey, accentHex = :accentHex, updatedAtMs = :updatedAtMs WHERE id = :accountId")
    suspend fun updateAppearance(accountId: String, displayName: String, avatarKey: String, accentHex: String, updatedAtMs: Long): Int

    @Query("UPDATE accounts SET isActive = 0")
    suspend fun clearActiveFlags()

    @Query("UPDATE accounts SET isActive = 1 WHERE id = :accountId")
    suspend fun markActive(accountId: String)

    @Query("DELETE FROM accounts WHERE id = :accountId")
    suspend fun deleteAccount(accountId: String)

    @Query("SELECT * FROM server_routes WHERE accountId = :accountId ORDER BY isSelected DESC, CASE WHEN lastLatencyMs < 0 THEN 999999 ELSE lastLatencyMs END ASC")
    fun observeRoutesForAccount(accountId: String): Flow<List<ServerRouteEntity>>

    @Query("SELECT * FROM server_routes WHERE accountId = :accountId ORDER BY isSelected DESC, CASE WHEN lastLatencyMs < 0 THEN 999999 ELSE lastLatencyMs END ASC")
    suspend fun getRoutesForAccount(accountId: String): List<ServerRouteEntity>

    @Query("SELECT * FROM server_routes WHERE accountId = :accountId AND isSelected = 1 LIMIT 1")
    suspend fun getSelectedRoute(accountId: String): ServerRouteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRoute(route: ServerRouteEntity)

    @Query("UPDATE server_routes SET isSelected = 0 WHERE accountId = :accountId")
    suspend fun clearSelectedRoute(accountId: String)

    @Query("UPDATE server_routes SET isSelected = 1 WHERE id = :routeId")
    suspend fun selectRoute(routeId: String)

    @Query("UPDATE server_routes SET lastLatencyMs = :latencyMs, lastAvailable = :available WHERE id = :routeId")
    suspend fun updateRouteSpeed(routeId: String, latencyMs: Long, available: Boolean)

    @Query("DELETE FROM server_routes WHERE id = :routeId")
    suspend fun deleteRoute(routeId: String)
}

@Database(
    entities = [AccountEntity::class, ServerRouteEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AccountDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao

    companion object {
        fun create(context: Context): AccountDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AccountDatabase::class.java,
                "flox_accounts.db"
            ).build()
    }
}
