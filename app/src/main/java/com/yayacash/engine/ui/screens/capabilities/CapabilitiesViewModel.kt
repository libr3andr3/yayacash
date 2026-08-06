package com.yayacash.engine.ui.screens.capabilities

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.PowerManager
import com.yayacash.engine.Features
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject

data class CapabilityItem(
    val id: String,
    val title: String,
    val desc: String,
    val granted: Boolean,
    val permission: String? = null,
)

data class CapabilitiesUiState(
    val items: List<CapabilityItem> = emptyList(),
    val vpnPrepared: Boolean = false,
    val vpnActive: Boolean = false,
)

@HiltViewModel
class CapabilitiesViewModel @Inject constructor() : ViewModel() {

    private val _state = MutableStateFlow(CapabilitiesUiState())
    val state: StateFlow<CapabilitiesUiState> = _state.asStateFlow()

    fun refresh(context: Context) {
        val pm = context.packageManager
        val items = listOf(
            cap("notif", "Notificaciones (Yape/Plin)", "Detecta pagos y confirma cobros.",
                checkPerm(context, "android.permission.POST_NOTIFICATIONS")),
            cap("listener", "Listener de notificaciones", "Lee notificaciones de billeteras.",
                isListenerEnabled(context)),
            cap("location", "Ubicación GPS", "Sabe dónde entregar.",
                checkPerm(context, "android.permission.ACCESS_FINE_LOCATION")),
            cap("camera", "Cámara", "Fotos de productos + visión IA.",
                checkPerm(context, "android.permission.CAMERA")),
            cap("mic", "Micrófono", "Voz: dicta pedidos, responde llamadas IA.",
                checkPerm(context, "android.permission.RECORD_AUDIO")),
            cap("battery", "Sin límite de batería", "El agente corre 24/7.",
                (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .isIgnoringBatteryOptimizations(context.packageName)),
            cap("install", "Instalar actualizaciones", "Canal oficial OTA.",
                pm.canRequestPackageInstalls()),
        ) + if (Features.SMS) listOf(
            cap("sms_send", "Enviar SMS", "El agente inicia conversaciones, no solo responde.",
                checkPerm(context, Manifest.permission.SEND_SMS), Manifest.permission.SEND_SMS),
            cap("sms_read", "Leer SMS", "Historial real de mensajes, no solo notificaciones.",
                checkPerm(context, Manifest.permission.READ_SMS), Manifest.permission.READ_SMS),
        ) else emptyList()
        _state.update { it.copy(items = items, vpnPrepared = VpnService.prepare(context) == null) }
    }

    private fun cap(id: String, t: String, d: String, g: Boolean, perm: String? = null) =
        CapabilityItem(id, t, d, g, perm)

    private fun checkPerm(ctx: Context, perm: String) =
        ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    private fun isListenerEnabled(ctx: Context): Boolean {
        val flat = android.provider.Settings.Secure.getString(
            ctx.contentResolver, "enabled_notification_listeners"
        ) ?: return false
        return flat.contains(ctx.packageName)
    }
}