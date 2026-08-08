package com.yayacash.engine.ui.screens.setup

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yayacash.engine.data.datastore.SettingsRepository
import com.yayacash.engine.provisioning.DeviceProvisioner
import com.yayacash.engine.provisioning.PermissionInventory
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SetupUiState(
    val step: Int = 0,
    val connecting: Boolean = false,
    val tenantId: String = "",
    val connectError: String? = null,
    val missingPermissions: List<String> = emptyList(),
    val isComplete: Boolean = false,
) {
    val connected: Boolean get() = tenantId.isNotBlank()
}

@HiltViewModel
class SetupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val provisioner: DeviceProvisioner,
) : ViewModel() {

    companion object {
        private const val TAG = "SetupViewModel"
        const val TOTAL_STEPS = 5
    }

    private val _state = MutableStateFlow(SetupUiState())
    val state: StateFlow<SetupUiState> = _state.asStateFlow()

    fun nextStep() = _state.update { it.copy(step = it.step + 1) }

    /**
     * Register, enroll and report — with nothing typed.
     *
     * Idempotent, so the retry button and a background run from the foreground
     * service cannot produce two accounts for one handset.
     */
    fun connect() {
        if (_state.value.connecting) return
        _state.update { it.copy(connecting = true, connectError = null) }

        viewModelScope.launch {
            val result = provisioner.ensureProvisioned()
            _state.update { st ->
                result.fold(
                    onSuccess = { st.copy(connecting = false, tenantId = it.tenantId, connectError = null) },
                    onFailure = { e ->
                        Log.e(TAG, "Provisioning failed", e)
                        st.copy(connecting = false, connectError = e.message ?: "No se pudo conectar")
                    },
                )
            }
        }
    }

    /** Re-read what the phone granted while the merchant was in Settings. */
    fun refreshPermissions() {
        _state.update { it.copy(missingPermissions = PermissionInventory.missing(context)) }
    }

    /**
     * Finish. The last capability report goes out here, because permissions
     * granted during setup are the whole point of the flow and the backend
     * should know the outcome before the merchant walks away from the phone.
     */
    fun completeSetup() {
        viewModelScope.launch {
            settings.setSetupComplete(true)
            runCatching { provisioner.reportCapabilities() }
            _state.update { it.copy(isComplete = true) }
        }
    }
}
