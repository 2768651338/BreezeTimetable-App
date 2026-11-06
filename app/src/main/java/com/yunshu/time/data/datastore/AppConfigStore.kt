package com.yunshu.time.data.datastore

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.yunshu.time.data.remote.AppEnvironment
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

private val Context.appConfigStore by preferencesDataStore(
    name = "yunshu_app_config",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

data class CachedAppConfig(val payload: String, val fetchedAt: Long)

@Singleton
class AppConfigStore @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val identity = stringPreferencesKey("identity")
    private val payload = stringPreferencesKey("payload")
    private val fetchedAt = longPreferencesKey("fetchedAt")
    private val currentIdentity = AppEnvironment.API_BASE + AppEnvironment.APP_KEY

    suspend fun read(): CachedAppConfig? {
        val cached = context.appConfigStore.data.first()
        if (cached[identity] != currentIdentity) return null
        return cached[payload]?.let { CachedAppConfig(it, cached[fetchedAt] ?: 0L) }
    }

    suspend fun save(value: CachedAppConfig) {
        context.appConfigStore.edit {
            it[identity] = currentIdentity
            it[payload] = value.payload
            it[fetchedAt] = value.fetchedAt
        }
    }
}
