package com.yayacash.engine.ui.screens.capabilities

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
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
    /** Runtime permission, granted by a system dialog. */
    val permission: String? = null,
    /** Special access, granted on a Settings screen rather than by a dialog. */
    val settingsAction: String? = null,
    /** Some Settings screens need `package:` on the intent to land on our entry. */
    val needsPackageUri: Boolean = false,
) {
    val actionable: Boolean get() = !granted && (permission != null || settingsAction != null)
}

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

        // Every runtime permission carries its name, so the row can request it.
        // Without one a denied capability is a red cross with nowhere to go, and
        // the merchant has no way to grant it short of hunting through Settings.
        val items = listOf(
            cap("notif", "Notificaciones (Yape/Plin)", "Detecta pagos y confirma cobros.",
                checkPerm(context, Manifest.permission.POST_NOTIFICATIONS),
                Manifest.permission.POST_NOTIFICATIONS),
            // The one Yaya.Cash cannot work without: no listener, no payments.
            CapabilityItem("listener", "Listener de notificaciones",
                "Lee notificaciones de billeteras. Sin esto no se cobra nada.",
                isListenerEnabled(context),
                settingsAction = android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            cap("location", "Ubicación GPS", "Sabe dónde entregar.",
                checkPerm(context, Manifest.permission.ACCESS_FINE_LOCATION),
                Manifest.permission.ACCESS_FINE_LOCATION),
            cap("camera", "Cámara", "Fotos de productos + visión IA.",
                checkPerm(context, Manifest.permission.CAMERA), Manifest.permission.CAMERA),
            cap("mic", "Micrófono", "Voz: dicta pedidos, responde llamadas IA.",
                checkPerm(context, Manifest.permission.RECORD_AUDIO),
                Manifest.permission.RECORD_AUDIO),
            cap("sms_send", "Enviar SMS", "El agente inicia conversaciones, no solo responde.",
                checkPerm(context, Manifest.permission.SEND_SMS), Manifest.permission.SEND_SMS),
            cap("sms_read", "Leer SMS", "Historial real de mensajes, no solo notificaciones.",
                checkPerm(context, Manifest.permission.READ_SMS), Manifest.permission.READ_SMS),
            CapabilityItem("battery", "Sin límite de batería",
                "El agente corre 24/7. Sin esto Android lo mata y se pierden cobros.",
                (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .isIgnoringBatteryOptimizations(context.packageName),
                settingsAction = android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                needsPackageUri = true),
            CapabilityItem("install", "Instalar actualizaciones", "Canal oficial OTA.",
                pm.canRequestPackageInstalls(),
                settingsAction = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES else null,
                needsPackageUri = true),
        ).filter { it.permission == null || it.permission in declaredPermissions(context) }

        _state.update { it.copy(items = items, vpnPrepared = VpnService.prepare(context) == null) }
    }

    /**
     * What this build's manifest actually asks for. Requesting a permission the
     * manifest never declared is silently refused by the system, so Yaya.Cash —
     * which ships without camera, microphone, location or SMS — simply does not
     * show those rows. Read from the manifest rather than a flavour flag so the
     * two cannot drift apart.
     */
    private fun declaredPermissions(context: Context): Set<String> = try {
        context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.toSet().orEmpty()
    } catch (e: Exception) {
        emptySet()
    }

    private fun cap(id: String, t: String, d: String, g: Boolean, perm: String? = null) =
        CapabilityItem(id, t, d, g, perm)

    private fun checkPerm(ctx: Context, perm: String) =
        ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    /**
     * Both products share the namespace `com.yayacash.engine`, so the agent's
     * entry contains Yaya.Cash's package name verbatim. A substring test makes
     * each app read the other's grant as its own. Parse the component instead.
     */
    private fun isListenerEnabled(ctx: Context): Boolean {
        val flat = android.provider.Settings.Secure.getString(
            ctx.contentResolver, "enabled_notification_listeners"
        ) ?: return false
        return flat.split(':').any { entry ->
            android.content.ComponentName.unflattenFromString(entry)?.packageName == ctx.packageName
        }
    }
}