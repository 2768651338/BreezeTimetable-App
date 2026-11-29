package com.yunshu.time.data.remote

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.authStore by preferencesDataStore(name = "yunshu_auth")

data class AuthState(
    val token: String = "",
    val uid: Long = 0,
    val userName: String = "",
    val sessionExpired: Boolean = false
) {
    val isLoggedIn: Boolean get() = token.isNotBlank()
}

/** 登录态存储：token / uid / 用户名。 */
@Singleton
class AuthStore @Inject constructor(@ApplicationContext private val context: Context) {

    private object K {
        val apiBase = stringPreferencesKey("api_base")
        val token = stringPreferencesKey("token")
        val uid = longPreferencesKey("uid")
        val name = stringPreferencesKey("name")
        val expired = booleanPreferencesKey("expired")
    }

    val authState: Flow<AuthState> = context.authStore.data.map { p ->
        if (p[K.apiBase] != AppEnvironment.API_BASE) AuthState() else AuthState(
            token = p[K.token] ?: "",
            uid = p[K.uid] ?: 0L,
            userName = p[K.name] ?: "",
            sessionExpired = p[K.expired] ?: false
        )
    }

    suspend fun snapshot(): AuthState = authState.first()

    suspend fun save(token: String, uid: Long, name: String) {
        context.authStore.edit {
            it[K.apiBase] = AppEnvironment.API_BASE
            it[K.token] = token
            it[K.uid] = uid
            it[K.name] = name
            it.remove(K.expired)
        }
    }

    suspend fun clear() {
        context.authStore.edit {
            it.clear()
        }
    }

    /** 旧请求不能清除用户后来重新登录的会话。 */
    suspend fun expireIfCurrent(token: String) {
        if (token.isBlank()) return
        context.authStore.edit {
            if (it[K.apiBase] == AppEnvironment.API_BASE && it[K.token] == token) {
                it.clear()
                it[K.apiBase] = AppEnvironment.API_BASE
                it[K.expired] = true
            }
        }
    }
}
