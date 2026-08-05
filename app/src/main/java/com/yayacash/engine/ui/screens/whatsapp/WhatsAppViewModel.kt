package com.yayacash.engine.ui.screens.whatsapp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yayacash.engine.data.datastore.SettingsRepository
import com.yayacash.engine.yayacash.AgenteClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WhatsAppUiState(
    val baseUrl: String = AgenteClient.DEFAULT_BASE_URL,
    val phone: String = "",
    val password: String = "",
    val businessName: String = "",
    val isAuthenticated: Boolean = false,
    val isBusy: Boolean = false,
    val error: String? = null,
    val connectionStatus: String? = null, // 'connected' | 'connecting' | 'disconnected' | null
    val linkedPhone: String? = null,
    val qrBitmap: Bitmap? = null,
    val qrStatus: String? = null, // 'connected' | 'waiting' | 'disconnected'
    val workerRunning: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class WhatsAppViewModel @Inject constructor(
    private val agenteClient: AgenteClient,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    companion object {
        private const val TAG = "WhatsAppViewModel"
        private const val POLL_INTERVAL_MS = 5_000L
    }

    private val _uiState = MutableStateFlow(WhatsAppUiState())
    val uiState: StateFlow<WhatsAppUiState> = _uiState.asStateFlow()

    private var pollJob: Job? = null

    init {
        viewModelScope.launch {
            val cfg = settingsRepository.currentAgenteConfig()
            if (cfg.isAuthenticated) {
                _uiState.update {
                    it.copy(
                        baseUrl = cfg.url,
                        phone = cfg.phone,
                        isAuthenticated = true,
                    )
                }
                startPolling()
            }
        }
    }

    fun onPhoneChange(value: String) = _uiState.update { it.copy(phone = value) }
    fun onPasswordChange(value: String) = _uiState.update { it.copy(password = value) }
    fun onBusinessNameChange(value: String) = _uiState.update { it.copy(businessName = value) }

    /** Try login; if the account doesn't exist, register (creates tenant + user). */
    fun connect(phone: String, password: String, businessName: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null, message = null) }
            val base = _uiState.value.baseUrl

            var auth = agenteClient.login(base, phone, password).getOrNull()
            if (auth == null) {
                Log.i(TAG, "Login failed, trying register for $phone")
                auth = agenteClient.register(
                    base, phone, password,
                    businessName = businessName.ifBlank { "Mi Negocio" }
                ).getOrNull()
            }

            if (auth == null || auth.token.isBlank()) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        error = "No se pudo iniciar sesión ni registrar la cuenta. Verifica el número y la contraseña."
                    )
                }
                return@launch
            }

            val tenantId = auth.tenant?.id.orEmpty()
            settingsRepository.setAgenteAuth(base, auth.token, tenantId, phone)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    isAuthenticated = true,
                    phone = phone,
                    password = "",
                    message = "Conectado a agente.ceo. Iniciando sesión de WhatsApp…",
                )
            }
            startPolling()
        }
    }

    /** Ask the backend to (re)start the Baileys worker for this tenant. */
    fun startWorker() {
        val state = _uiState.value
        if (!state.isAuthenticated) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            val cfg = settingsRepository.currentAgenteConfig()
            val result = agenteClient.whatsappConnect(cfg.url, cfg.token)
            _uiState.update { it.copy(isBusy = false) }
            result.onFailure { e ->
                _uiState.update { it.copy(error = "No se pudo iniciar el worker: ${e.message}") }
            }
        }
    }

    fun logout() {
        pollJob?.cancel()
        viewModelScope.launch {
            settingsRepository.clearAgenteAuth()
            _uiState.value = WhatsAppUiState(baseUrl = _uiState.value.baseUrl)
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (true) {
                pollOnce()
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private suspend fun pollOnce() {
        val cfg = settingsRepository.currentAgenteConfig()
        if (!cfg.isAuthenticated) return

        // Status
        agenteClient.whatsappStatus(cfg.url, cfg.token)
            .onSuccess { st ->
                _uiState.update {
                    it.copy(
                        connectionStatus = st.connectionStatus ?: "disconnected",
                        linkedPhone = st.phoneNumber ?: it.linkedPhone,
                        workerRunning = st.workerRunning ?: false,
                        message = null,
                    )
                }
            }
            .onFailure { e ->
                Log.w(TAG, "Status poll failed: ${e.message}")
                _uiState.update { it.copy(error = "Error consultando estado: ${e.message}") }
            }

        // If not connected, fetch the QR
        val st = _uiState.value
        if (st.connectionStatus != "connected") {
            agenteClient.whatsappQr(cfg.url, cfg.token)
                .onSuccess { qr ->
                    val bitmap = qr.qr?.let(::decodeQrDataUrl)
                    _uiState.update {
                        it.copy(
                            qrStatus = qr.status,
                            qrBitmap = bitmap,
                            error = null,
                        )
                    }
                    if (qr.status == "waiting" && bitmap == null) {
                        // QR available server-side but not decodable yet
                        Log.d(TAG, "QR waiting, bitmap null")
                    }
                }
                .onFailure { e ->
                    Log.w(TAG, "QR poll failed: ${e.message}")
                }
        }
    }

    /** data:image/png;base64,.... -> Bitmap */
    private fun decodeQrDataUrl(dataUrl: String): Bitmap? {
        return try {
            val b64 = dataUrl.substringAfter(',')
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            Log.e(TAG, "QR decode failed", e)
            null
        }
    }
}
