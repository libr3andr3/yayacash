package com.yayacash.engine.ui.screens.setup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.yayacash.engine.R
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

private const val TOTAL_STEPS = 6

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
        Text(stringResource(R.string.setup_step_counter, state.step + 1, TOTAL_STEPS), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(32.dp))

        when (state.step) {
            0 -> RuntimePermissionsStep(context, viewModel)
            1 -> NotificationAccessStep(context, viewModel)
            2 -> BatteryWhitelistStep(context, viewModel)
            3 -> ApiKeyStep(context, state, viewModel)
            4 -> YayaCashAuthStep(context, state, viewModel)
            5 -> ReadyStep(viewModel)
        }
    }
}


/**
 * First run asks for everything at once.
 *
 * Which permissions those are is read from the manifest, so each product asks
 * only for what it actually declares — Yaya.Cash never prompts for camera,
 * microphone, location or SMS because it does not ship them. Filtering on
 * "dangerous" leaves out the normal permissions the system grants silently, so
 * the merchant sees one batch of dialogs and nothing they were not going to be
 * asked anyway.
 */
@Composable
private fun RuntimePermissionsStep(context: Context, viewModel: SetupViewModel) {
    var pending by remember { mutableStateOf(dangerousUngranted(context)) }

    val request = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        pending = dangerousUngranted(context)
        if (pending.isEmpty()) viewModel.nextStep()
    }

    Text("Permisos de la app", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))

    if (pending.isEmpty()) {
        Text("Todos los permisos están concedidos.")
        Spacer(Modifier.height(16.dp))
        Button(onClick = { viewModel.nextStep() }) { Text(stringResource(R.string.common_next)) }
        return
    }

    Text(
        "Yaya necesita estos permisos para funcionar. Android los pedirá uno por uno.",
        style = MaterialTheme.typography.bodyMedium
    )
    Spacer(Modifier.height(8.dp))
    for (permission in pending) {
        Text("•  " + permissionLabel(permission), style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(16.dp))
    Button(onClick = { request.launch(pending.toTypedArray()) }) {
        Text("Conceder permisos")
    }
    Spacer(Modifier.height(8.dp))
    // Denying is allowed: the capabilities screen can grant them later, and the
    // steps that follow cover what the app genuinely cannot start without.
    OutlinedButton(onClick = { viewModel.nextStep() }) {
        Text("Ahora no")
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

/** Declared in this build's manifest, dangerous, and not yet granted. */
private fun dangerousUngranted(context: Context): List<String> {
    val pm = context.packageManager
    val declared = try {
        pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.toList().orEmpty()
    } catch (e: Exception) {
        return emptyList()
    }

    return declared.filter { permission ->
        if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            return@filter false
        }
        val info = try { pm.getPermissionInfo(permission, 0) } catch (e: Exception) { null }
            ?: return@filter false
        @Suppress("DEPRECATION")
        val level = info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE
        level == PermissionInfo.PROTECTION_DANGEROUS
    }
}

/**
 * The permission the whole product rests on: reading other apps' notifications.
 *
 * It cannot be granted by a dialog, only on a Settings screen, so the most this
 * can do is state plainly what it needs and land the merchant on the right toggle
 * — from API 30 that means deep-linking to our own entry instead of a list of
 * every app on the phone, where ours has to be hunted for.
 *
 * The granted state is live, re-read whenever the screen resumes, so coming back
 * from Settings shows the result instead of asking the user to confirm it.
 */
@Composable
private fun NotificationAccessStep(context: Context, viewModel: SetupViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(hasNotificationAccess(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = hasNotificationAccess(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Text(stringResource(R.string.setup_notif_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.setup_notif_body))
    Spacer(Modifier.height(12.dp))

    if (granted) {
        Text("✓  Acceso concedido", color = Color(0xFF2E7D32),
            style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(16.dp))
        Button(onClick = { viewModel.nextStep() }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.common_next))
        }
        return
    }

    Text(
        "Sin este permiso la app no detecta ningún pago. Busca «Yaya» en la lista y actívalo.",
        style = MaterialTheme.typography.bodySmall,
        color = Color(0xFFC62828)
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
    // keeps warning until it is granted.
    OutlinedButton(onClick = { viewModel.nextStep() }) {
        Text("Omitir por ahora")
    }
}

private fun hasNotificationAccess(context: Context): Boolean {
    val flat = Settings.Secure.getString(
        context.contentResolver, "enabled_notification_listeners"
    ) ?: return false
    return flat.split(':').any { entry ->
        android.content.ComponentName.unflattenFromString(entry)?.packageName == context.packageName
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
    Text(stringResource(R.string.setup_battery_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.setup_battery_body))
    Spacer(Modifier.height(16.dp))
    Button(onClick = {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(context.packageName)) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }) {
        Text(stringResource(R.string.setup_battery_whitelist))
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = {
        try {
            val intent = Intent().apply {
                component = android.content.ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) { }
    }) {
        Text(stringResource(R.string.setup_battery_miui))
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = { viewModel.nextStep() }) {
        Text(stringResource(R.string.common_continue))
    }
}

@Composable
private fun ApiKeyStep(context: Context, state: SetupUiState, viewModel: SetupViewModel) {
    Text(stringResource(R.string.setup_apikey_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.setup_apikey_body))
    Spacer(Modifier.height(16.dp))

    if (state.generatedApiKey.isNotEmpty()) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.setup_apikey_savenow), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                Text(state.generatedApiKey, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("API Key", state.generatedApiKey))
        }) {
            Text(stringResource(R.string.setup_apikey_copy))
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = { viewModel.nextStep() }) { Text(stringResource(R.string.common_next)) }
    } else {
        Button(onClick = { viewModel.generateApiKey() }) { Text(stringResource(R.string.setup_apikey_generate)) }
    }
}

@Composable
private fun YayaCashAuthStep(context: Context, state: SetupUiState, viewModel: SetupViewModel) {
    Text(stringResource(R.string.setup_yayacash_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.setup_yayacash_body))
    Spacer(Modifier.height(16.dp))

    if (state.yayaCashSuccess != null) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(state.yayaCashSuccess), style = MaterialTheme.typography.titleSmall, color = Color(0xFF4CAF50))
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = { viewModel.nextStep() }) { Text(stringResource(R.string.common_next)) }
        return
    }

    var url by remember { mutableStateOf(state.yayaCashUrl) }
    var userId by remember { mutableStateOf(state.yayaCashUserId) }
    var password by remember { mutableStateOf("") }

    OutlinedTextField(
        value = url,
        onValueChange = { viewModel.setYayaCashUrl(it); url = it },
        label = { Text(stringResource(R.string.setup_yayacash_server)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = userId,
        onValueChange = { viewModel.setYayaCashUserId(it); userId = it },
        label = { Text(stringResource(R.string.setup_yayacash_user)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = password,
        onValueChange = { viewModel.setYayaCashPassword(it); password = it },
        label = { Text(stringResource(R.string.setup_yayacash_password)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(16.dp))

    if (state.yayaCashLoading) {
        CircularProgressIndicator()
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.setup_yayacash_connecting))
    } else {
        val deviceId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.registerAndEnroll(deviceId, "YayaCash Android") },
                enabled = url.isNotBlank() && userId.isNotBlank() && password.length >= 6,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.setup_yayacash_register))
            }
            OutlinedButton(
                onClick = { viewModel.loginAndEnroll(deviceId, "YayaCash Android") },
                enabled = url.isNotBlank() && userId.isNotBlank() && password.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.setup_yayacash_login))
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { viewModel.skipYayaCash() }) {
            Text(stringResource(R.string.setup_yayacash_skip))
        }
    }

    if (state.yayaCashError != null) {
        Spacer(Modifier.height(8.dp))
        Text(state.yayaCashError, color = Color.Red, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ReadyStep(viewModel: SetupViewModel) {
    Text(stringResource(R.string.setup_ready_title), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.setup_ready_body))
    Spacer(Modifier.height(16.dp))
    Button(onClick = { viewModel.completeSetup() }) {
        Text(stringResource(R.string.setup_ready_start))
    }
}
