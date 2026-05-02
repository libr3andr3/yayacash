package com.yayapay.engine.data.datastore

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

private val Context.dataStore by preferencesDataStore(name = "yayapay_settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val RELAY_URL = stringPreferencesKey("relay_url")
        val RELAY_DEVICE_ID = stringPreferencesKey("relay_device_id")
        val RELAY_API_KEY = stringPreferencesKey("relay_api_key")
        val HEARTBEAT_URL = stringPreferencesKey("heartbeat_url")
        val HEARTBEAT_TOKEN = stringPreferencesKey("heartbeat_token")
    }

    data class RelayConfig(
        val url: String,
        val deviceId: String,
        val apiKey: String,
    ) {
        val isValid: Boolean get() = url.isNotBlank() && deviceId.isNotBlank()
    }

    data class HeartbeatConfig(
        val url: String,
        val token: String,
    ) {
        val isValid: Boolean get() = url.isNotBlank()
    }

    val relayConfig: Flow<RelayConfig> = context.dataStore.data.map { prefs ->
        RelayConfig(
            url = prefs[Keys.RELAY_URL].orEmpty(),
            deviceId = prefs[Keys.RELAY_DEVICE_ID].orEmpty(),
            apiKey = prefs[Keys.RELAY_API_KEY].orEmpty(),
        )
    }

    val heartbeatConfig: Flow<HeartbeatConfig> = context.dataStore.data.map { prefs ->
        HeartbeatConfig(
            url = prefs[Keys.HEARTBEAT_URL].orEmpty(),
            token = prefs[Keys.HEARTBEAT_TOKEN].orEmpty(),
        )
    }

    suspend fun currentRelayConfig(): RelayConfig = relayConfig.first()
    suspend fun currentHeartbeatConfig(): HeartbeatConfig = heartbeatConfig.first()

    suspend fun setRelay(url: String, deviceId: String, apiKey: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.RELAY_URL] = url
            prefs[Keys.RELAY_DEVICE_ID] = deviceId
            prefs[Keys.RELAY_API_KEY] = apiKey
        }
    }

    suspend fun setHeartbeat(url: String, token: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.HEARTBEAT_URL] = url
            prefs[Keys.HEARTBEAT_TOKEN] = token
        }
    }
}
