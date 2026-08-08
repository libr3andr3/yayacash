package com.yayacash.engine.ui.screens.setup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yayacash.engine.R
import com.yayacash.engine.provisioning.PermissionInventory

private val OK_GREEN = Color(0xFF2E7D32)
private val ALERT_RED = Color(0xFFC62828)

/**
 * First run, in order of what the terminal cannot work without.
 *
 * Permissions come first and the account comes last, because the account needs
 * nothing from the merchant — the phone registers itself. The old flow put a
 * plan chooser and a login in front of all of this, and a merchant who bounced
 * off the login never reached the notification-access toggle at all.
 */
@Composable
fun SetupScreen(
    onSetupComplete: () -> Unit,
    viewModel: SetupViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(state.isComplete) {
        if (state.isComplete) onSetupComplete()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.setup_step_counter, state.step + 1, SetupViewModel.TOTAL_STEPS),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(32.dp))

        when (state.step) {
            0 -> RuntimePermissionsStep(context, viewModel)
            1 -> NotificationAccessStep(context, viewModel)
            2 -> BatteryWhitelistStep(context, viewModel)
            3 -> ConnectStep(state, viewModel)
            4 -> ReadyStep(context, viewModel)
        }
    }
}

/**
 * Everything the manifest declares, asked for in one batch.
 *
 * Denying is allowed — the capabilities screen can grant them later, and the
 * steps that follow cover what the app genuinely cannot start without.
 */
@Composable
private fun RuntimePermissionsStep(context: Context, viewModel: SetupViewModel) {
    var pending by remember { mutableStateOf(PermissionInventory.ungrantedRuntimePermissions(context)) }

    val request = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        pending = PermissionInventory.ungrantedRuntimePermissions(context)
        if (pending.isEmpty()) viewModel.nextStep()
    }

    Text(stringResource(R.string.setup_perms_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))

    if (pending.isEmpty()) {
        Text("✓  " + stringResource(R.string.setup_perms_all_granted), color = OK_GREEN)
        Spacer(Modifier.height(16.dp))
        Button(onClick = { viewModel.nextStep() }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.common_next))
        }
        return
    }

    Text(stringResource(R.string.setup_perms_body), style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(8.dp))
    for (permission in pending) {
        Text("•  " + permissionLabel(permission), style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(16.dp))
    Button(onClick = { request.launch(pending.toTypedArray()) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.setup_perms_grant))
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = { viewModel.nextStep() }) {
        Text(stringResource(R.string.common_later))
    }
}

private fun permissionLabel(permission: String): String = when (permission) {
    android.Manifest.permission.POST_NOTIFICATIONS -> "Mostrar notificaciones"
    android.Manifest.permission.CAMERA -> "Cámara"
    android.Manifest.permission.RECORD_AUDIO -> "Micrófono"
    android.Manifest.permission.ACCESS_FINE_LOCATION -> "Ubicación precisa"
    android.Manifest.permission.ACCESS_COARSE_LOCATION -> "Ubicación aproximada"
    android.Manifest.permission.SEND_SMS -> "Enviar SMS"
    android.Manifest.permission.READ_SMS -> "Leer SMS"
    else -> permission.substringAfterLast('.')
}

/**
 * The permission the whole product rests on: reading other apps' notifications.
 *
 * It cannot be granted by a dialog, only on a Settings screen, so the most this
 * can do is state plainly what it needs and land the merchant on the right
 * toggle — from API 30 that means deep-linking to our own entry instead of a
 * list of every app on the phone.
 *
 * The granted state is live, re-read whenever the screen resumes, so coming back
 * from Settings shows the result instead of asking the user to confirm it.
 */
@Composable
private fun NotificationAccessStep(context: Context, viewModel: SetupViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(PermissionInventory.hasNotificationAccess(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = PermissionInventory.hasNotificationAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Text(stringResource(R.string.setup_notif_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.setup_notif_body))
    Spacer(Modifier.height(12.dp))

    if (granted) {
        Text(
            "✓  " + stringResource(R.string.setup_notif_granted),
            color = OK_GREEN,
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = { viewModel.nextStep() }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.common_next))
        }
        return
    }

    Text(
        stringResource(R.string.setup_notif_required),
        style = MaterialTheme.typography.bodySmall,
        color = ALERT_RED
    )
    Spacer(Modifier.height(16.dp))
    Button(
        onClick = { openNotificationAccessSettings(context) },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.setup_notif_open))
    }
    Spacer(Modifier.height(8.dp))
    // Skippable on purpose: a merchant stuck behind an OEM Settings screen we
    // cannot open should not be locked out of the rest of setup. The dashboard
    // keeps warning, and the capability report tells the backend it is deaf.
    OutlinedButton(onClick = { viewModel.nextStep() }) {
        Text(stringResource(R.string.common_later))
    }
}

/** Deep-link to our own toggle where the platform allows it. */
private fun openNotificationAccessSettings(context: Context) {
    val component = android.content.ComponentName(
        context, com.yayacash.engine.notification.UniversalNotificationListener::class.java
    )
    if (android.os.Build.VERSION.SDK_INT >= 30) {
        val direct = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(direct)
            return
        } catch (_: Exception) {
            // Falls through to the list below on OEMs without the detail screen.
        }
    }
    try {
        context.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: Exception) {
        android.util.Log.e("Setup", "No notification-access Settings screen", e)
    }
}

@Composable
private fun BatteryWhitelistStep(context: Context, viewModel: SetupViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var exempt by remember { mutableStateOf(PermissionInventory.hasBatteryExemption(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                exempt = PermissionInventory.hasBatteryExemption(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Text(stringResource(R.string.setup_battery_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.setup_battery_body))
    Spacer(Modifier.height(16.dp))

    if (exempt) {
        Text("✓  " + stringResource(R.string.setup_battery_granted), color = OK_GREEN)
        Spacer(Modifier.height(16.dp))
    } else {
        Button(
            onClick = { requestBatteryExemption(context) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.setup_battery_whitelist))
        }
        Spacer(Modifier.height(8.dp))
    }

    OutlinedButton(onClick = { openMiuiAutostart(context) }) {
        Text(stringResource(R.string.setup_battery_miui))
    }
    Spacer(Modifier.height(8.dp))
    Button(onClick = { viewModel.nextStep() }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.common_next))
    }
}

private fun requestBatteryExemption(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (e: Exception) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e2: Exception) {
            android.util.Log.e("Setup", "No battery-optimization screen", e2)
        }
    }
}

private fun openMiuiAutostart(context: Context) {
    try {
        context.startActivity(
            Intent().apply {
                component = android.content.ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (e: Exception) {
        android.util.Log.d("Setup", "Not a MIUI device")
    }
}

/**
 * The account step, with nothing to fill in.
 *
 * Fires on entry and reports what it did. A failure here is not fatal: the
 * foreground service retries on every start, so the merchant can carry on and
 * the phone will enroll itself when the network comes back.
 */
@Composable
private fun ConnectStep(state: SetupUiState, viewModel: SetupViewModel) {
    LaunchedEffect(Unit) {
        if (!state.connected) viewModel.connect()
    }

    Text(stringResource(R.string.setup_connect_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.setup_connect_body))
    Spacer(Modifier.height(16.dp))

    when {
        state.connecting -> {
            CircularProgressIndicator()
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.setup_connect_working))
        }

        state.connected -> {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        stringResource(R.string.setup_connect_ok),
                        style = MaterialTheme.typography.titleSmall,
                        color = OK_GREEN
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        state.tenantId,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = { viewModel.nextStep() }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.common_next))
            }
        }

        else -> {
            state.connectError?.let { error ->
                Text(error, color = ALERT_RED, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
            }
            Button(onClick = { viewModel.connect() }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.setup_connect_retry))
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { viewModel.nextStep() }) {
                Text(stringResource(R.string.common_later))
            }
        }
    }
}

/**
 * The last screen states what is still missing rather than claiming success,
 * so a terminal that skipped notification access says so while the merchant is
 * still holding the phone.
 */
@Composable
private fun ReadyStep(context: Context, viewModel: SetupViewModel) {
    val missing = remember { PermissionInventory.missing(context) }
    val operational = remember { PermissionInventory.isOperational(context) }

    Text(stringResource(R.string.setup_ready_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.setup_ready_body))
    Spacer(Modifier.height(16.dp))

    if (!operational) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.setup_ready_deaf),
                    style = MaterialTheme.typography.titleSmall,
                    color = ALERT_RED
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.setup_ready_deaf_body),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { openNotificationAccessSettings(context) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.setup_notif_open))
        }
        Spacer(Modifier.height(16.dp))
    } else if (missing.isNotEmpty()) {
        Text(
            stringResource(R.string.setup_ready_partial, missing.joinToString(", ")),
            style = MaterialTheme.typography.bodySmall
        )
        Spacer(Modifier.height(16.dp))
    }

    Button(onClick = { viewModel.completeSetup() }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.setup_ready_start))
    }
}
