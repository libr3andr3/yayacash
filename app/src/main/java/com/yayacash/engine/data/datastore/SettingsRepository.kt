package com.yayacash.engine.data.datastore

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "yayacash_settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val HEARTBEAT_URL = stringPreferencesKey("heartbeat_url")
        val HEARTBEAT_TOKEN = stringPreferencesKey("heartbeat_token")
        val YAYACASH_URL = stringPreferencesKey("yayacash_url")
        val YAYACASH_USER_ID = stringPreferencesKey("yayacash_user_id")
        val YAYACASH_API_KEY = stringPreferencesKey("yayacash_api_key")
        val YAYACASH_TENANT_ID = stringPreferencesKey("yayacash_tenant_id")
        val AGENTE_URL = stringPreferencesKey("agente_url")
        val AGENTE_TOKEN = stringPreferencesKey("agente_token")
        val AGENTE_TENANT_ID = stringPreferencesKey("agente_tenant_id")
        val AGENTE_PHONE = stringPreferencesKey("agente_phone")
    }

    data class HeartbeatConfig(
        val url: String,
        val token: String,
    ) {
        val isValid: Boolean get() = url.isNotBlank()
    }

    data class YayaCashConfig(
        val url: String,
        val userId: String,
        val apiKey: String,
        val tenantId: String,
    ) {
        val isEnrolled: Boolean get() = url.isNotBlank() && apiKey.isNotBlank() && tenantId.isNotBlank()
        val hasUserId: Boolean get() = url.isNotBlank() && userId.isNotBlank()
    }

    data class AgenteConfig(
        val url: String,
        val token: String,
        val tenantId: String,
        val phone: String,
    ) {
        val isAuthenticated: Boolean get() = url.isNotBlank() && token.isNotBlank() && tenantId.isNotBlank()
    }

    val heartbeatConfig: Flow<HeartbeatConfig> = context.dataStore.data.map { prefs ->
        HeartbeatConfig(
            url = prefs[Keys.HEARTBEAT_URL].orEmpty(),
            token = prefs[Keys.HEARTBEAT_TOKEN].orEmpty(),
        )
    }

    suspend fun currentHeartbeatConfig(): HeartbeatConfig = heartbeatConfig.first()

    suspend fun setHeartbeat(url: String, token: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.HEARTBEAT_URL] = url
            prefs[Keys.HEARTBEAT_TOKEN] = token
        }
    }

    val yayaCashConfig: Flow<YayaCashConfig> = context.dataStore.data.map { prefs ->
        YayaCashConfig(
            url = prefs[Keys.YAYACASH_URL].orEmpty(),
            userId = prefs[Keys.YAYACASH_USER_ID].orEmpty(),
            apiKey = prefs[Keys.YAYACASH_API_KEY].orEmpty(),
            tenantId = prefs[Keys.YAYACASH_TENANT_ID].orEmpty(),
        )
    }

    suspend fun currentYayaCashConfig(): YayaCashConfig = yayaCashConfig.first()

    suspend fun setYayaCashConfig(url: String, userId: String, apiKey: String = "", tenantId: String = "") {
        context.dataStore.edit { prefs ->
            prefs[Keys.YAYACASH_URL] = url
            prefs[Keys.YAYACASH_USER_ID] = userId
            prefs[Keys.YAYACASH_API_KEY] = apiKey
            prefs[Keys.YAYACASH_TENANT_ID] = tenantId
        }
    }

    suspend fun setYayaCashEnrollment(apiKey: String, tenantId: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.YAYACASH_API_KEY] = apiKey
            prefs[Keys.YAYACASH_TENANT_ID] = tenantId
        }
    }

    val agenteConfig: Flow<AgenteConfig> = context.dataStore.data.map { prefs ->
        AgenteConfig(
            url = prefs[Keys.AGENTE_URL].orEmpty(),
            token = prefs[Keys.AGENTE_TOKEN].orEmpty(),
            tenantId = prefs[Keys.AGENTE_TENANT_ID].orEmpty(),
            phone = prefs[Keys.AGENTE_PHONE].orEmpty(),
        )
    }

    suspend fun currentAgenteConfig(): AgenteConfig = agenteConfig.first()

    suspend fun setAgenteAuth(url: String, token: String, tenantId: String, phone: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AGENTE_URL] = url
            prefs[Keys.AGENTE_TOKEN] = token
            prefs[Keys.AGENTE_TENANT_ID] = tenantId
            prefs[Keys.AGENTE_PHONE] = phone
        }
    }

    suspend fun clearAgenteAuth() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.AGENTE_TOKEN)
            prefs.remove(Keys.AGENTE_TENANT_ID)
            prefs.remove(Keys.AGENTE_PHONE)
        }
    }
}
