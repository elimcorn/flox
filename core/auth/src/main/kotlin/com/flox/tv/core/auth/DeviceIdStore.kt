package com.flox.tv.core.auth

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.deviceDataStore by preferencesDataStore(name = "flox_device_identity")

/**
 * Generates a UUID once on first launch and persists it in DataStore so Emby
 * recognizes this TV as a single stable device across restarts.
 */
class DeviceIdStore(private val context: Context) {
    private val keyDeviceId = stringPreferencesKey("persistent_device_id")

    @Volatile
    private var cachedId: String? = null

    suspend fun getOrCreateDeviceId(): String {
        cachedId?.let { return it }
        val existing = context.deviceDataStore.data.map { it[keyDeviceId] }.first()
        if (!existing.isNullOrBlank()) {
            cachedId = existing
            return existing
        }
        val created = "flox-tv-" + UUID.randomUUID().toString()
        context.deviceDataStore.edit { prefs ->
            prefs[keyDeviceId] = created
        }
        cachedId = created
        return created
    }
}
