package com.yayacash.engine.ui.screens.setup

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yayacash.engine.R
import com.yayacash.engine.data.datastore.SettingsRepository
import com.yayacash.engine.data.local.db.ApiKeyDao
import com.yayacash.engine.data.model.ApiKeyEntity
import com.yayacash.engine.server.auth.ApiKeyAuth
import com.yayacash.engine.util.IdGenerator
import com.yayacash.engine.yayacash.YayaCashClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SetupUiState(
    val step: Int = 0,
    val generatedApiKey: String = "",
    val isComplete: Boolean = false,
    // yaya.cash
    val yayaCashUrl: String = "https://yaya.cash",
    val yayaCashUserId: String = "",
    val yayaCashPassword: String = "",
    val yayaCashLoading: Boolean = false,
    val yayaCashError: String? = null,
    @StringRes val yayaCashSuccess: Int? = null,
    val yayaCashSkipped: Boolean = false,
)

@HiltViewModel
class SetupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val apiKeyDao: ApiKeyDao,
    private val idGenerator: IdGenerator,
    private val settings: SettingsRepository,
    private val yayaCashClient: YayaCashClient,
) : ViewModel() {

    companion object {
        private const val TAG = "SetupViewModel"
    }

    private val _state = MutableStateFlow(SetupUiState())
    val state: StateFlow<SetupUiState> = _state

    fun nextStep() {
        _state.value = _state.value.copy(step = _state.value.step + 1)
    }

    fun generateApiKey() {
        viewModelScope.launch {
            val rawKey = idGenerator.apiKeySecret()
            val hash = ApiKeyAuth.hashKey(rawKey)
            val entity = ApiKeyEntity(
                id = idGenerator.apiKeyId(),
                name = context.getString(R.string.apikey_default_name),
                keyHash = hash,
                keyPrefix = rawKey.take(12) + "..."
            )
            apiKeyDao.insert(entity)
            _state.value = _state.value.copy(generatedApiKey = rawKey)
        }
    }

    // --- yaya.cash ---

    fun setYayaCashUrl(url: String) { _state.value = _state.value.copy(yayaCashUrl = url) }
    fun setYayaCashUserId(userId: String) { _state.value = _state.value.copy(yayaCashUserId = userId) }
    fun setYayaCashPassword(password: String) { _state.value = _state.value.copy(yayaCashPassword = password) }

    /** Register a new account AND enroll the device. */
    fun registerAndEnroll(deviceId: String, deviceName: String) {
        val s = _state.value
        if (s.yayaCashLoading) return
        _state.value = s.copy(yayaCashLoading = true, yayaCashError = null, yayaCashSuccess = null)

        viewModelScope.launch {
            try {
                // 1. Create account
                val regResult = yayaCashClient.register(s.yayaCashUrl, s.yayaCashUserId, s.yayaCashPassword)
                if (regResult.isFailure) {
                    val msg = regResult.exceptionOrNull()?.message ?: context.getString(R.string.enroll_register_failed)
                    _state.value = _state.value.copy(yayaCashLoading = false, yayaCashError = msg)
                    return@launch
                }
                val auth = regResult.getOrThrow()

                // 2. Enroll device
                val enrollResult = yayaCashClient.enroll(s.yayaCashUrl, auth.apiKey, deviceId, deviceName)
                if (enrollResult.isFailure) {
                    // Account created but enroll failed — save credentials anyway
                    settings.setYayaCashConfig(s.yayaCashUrl, s.yayaCashUserId, auth.apiKey, "")
                    val msg = context.getString(
                        R.string.enroll_register_partial,
                        enrollResult.exceptionOrNull()?.message ?: ""
                    )
                    _state.value = _state.value.copy(yayaCashLoading = false, yayaCashError = msg)
                    return@launch
                }
                val enroll = enrollResult.getOrThrow()

                // 3. Save everything
                settings.setYayaCashConfig(s.yayaCashUrl, s.yayaCashUserId, auth.apiKey, enroll.tenantId)
                Log.i(TAG, "Registered + enrolled: userId=${auth.userId} tenantId=${enroll.tenantId}")
                _state.value = _state.value.copy(
                    yayaCashLoading = false,
                    yayaCashSuccess = R.string.enroll_register_ok,
                )
            } catch (e: Exception) {
                Log.e(TAG, "Register+enroll error", e)
                _state.value = _state.value.copy(
                    yayaCashLoading = false,
                    yayaCashError = e.message ?: context.getString(R.string.error_unexpected),
                )
            }
        }
    }

    /** Login and enroll the device. */
    fun loginAndEnroll(deviceId: String, deviceName: String) {
        val s = _state.value
        if (s.yayaCashLoading) return
        _state.value = s.copy(yayaCashLoading = true, yayaCashError = null, yayaCashSuccess = null)

        viewModelScope.launch {
            try {
                // 1. Login
                val loginResult = yayaCashClient.login(s.yayaCashUrl, s.yayaCashUserId, s.yayaCashPassword)
                if (loginResult.isFailure) {
                    val msg = loginResult.exceptionOrNull()?.message ?: context.getString(R.string.enroll_login_failed)
                    _state.value = _state.value.copy(yayaCashLoading = false, yayaCashError = msg)
                    return@launch
                }
                val auth = loginResult.getOrThrow()

                // 2. Enroll device
                val enrollResult = yayaCashClient.enroll(s.yayaCashUrl, auth.apiKey, deviceId, deviceName)
                if (enrollResult.isFailure) {
                    settings.setYayaCashConfig(s.yayaCashUrl, s.yayaCashUserId, auth.apiKey, "")
                    val msg = context.getString(
                        R.string.enroll_login_partial,
                        enrollResult.exceptionOrNull()?.message ?: ""
                    )
                    _state.value = _state.value.copy(yayaCashLoading = false, yayaCashError = msg)
                    return@launch
                }
                val enroll = enrollResult.getOrThrow()

                // 3. Save
                settings.setYayaCashConfig(s.yayaCashUrl, s.yayaCashUserId, auth.apiKey, enroll.tenantId)
                Log.i(TAG, "Logged in + enrolled: userId=${auth.userId} tenantId=${enroll.tenantId}")
                _state.value = _state.value.copy(
                    yayaCashLoading = false,
                    yayaCashSuccess = R.string.enroll_login_ok,
                )
            } catch (e: Exception) {
                Log.e(TAG, "Login+enroll error", e)
                _state.value = _state.value.copy(
                    yayaCashLoading = false,
                    yayaCashError = e.message ?: context.getString(R.string.error_unexpected),
                )
            }
        }
    }

    fun skipYayaCash() {
        _state.value = _state.value.copy(yayaCashSkipped = true)
        nextStep()
    }

    fun completeSetup() {
        _state.value = _state.value.copy(isComplete = true)
    }
}
