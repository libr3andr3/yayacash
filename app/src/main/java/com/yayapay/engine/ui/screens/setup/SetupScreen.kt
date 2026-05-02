package com.yayapay.engine.ui.screens.setup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

private const val TOTAL_STEPS = 4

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
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("YayaPay Setup", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Text("Step ${state.step + 1} of $TOTAL_STEPS", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(32.dp))

        when (state.step) {
            0 -> NotificationAccessStep(context, viewModel)
            1 -> BatteryWhitelistStep(context, viewModel)
            2 -> ApiKeyStep(context, state, viewModel)
            3 -> ReadyStep(viewModel)
        }
    }
}

@Composable
private fun NotificationAccessStep(context: Context, viewModel: SetupViewModel) {
    Text("Grant Notification Access", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text("YayaPay needs to read wallet notifications to detect payments.")
    Spacer(Modifier.height(16.dp))
    Button(onClick = {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }) {
        Text("Open Settings")
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = { viewModel.nextStep() }) {
        Text("I've granted access")
    }
}

@Composable
private fun BatteryWhitelistStep(context: Context, viewModel: SetupViewModel) {
    Text("Disable Battery Optimization", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(
        "Without this, the OS will freeze YayaPay overnight and you will silently miss payments. " +
        "On Xiaomi/MIUI also enable Auto-start and lock the app in recents."
    )
    Spacer(Modifier.height(16.dp))
    Button(onClick = {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(context.packageName)) {
            // ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS shows the system dialog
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
        Text("Whitelist YayaPay")
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = {
        // MIUI Security center deep-link (best-effort, package may not exist on AOSP)
        try {
            val intent = Intent().apply {
                component = android.content.ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            // Not MIUI; user can ignore
        }
    }) {
        Text("MIUI Auto-start (if Xiaomi)")
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = { viewModel.nextStep() }) {
        Text("Continue")
    }
}

@Composable
private fun ApiKeyStep(context: Context, state: SetupUiState, viewModel: SetupViewModel) {
    Text("Generate API Key", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text("Create your first API key to authenticate requests.")
    Spacer(Modifier.height(16.dp))

    if (state.generatedApiKey != null) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Your API Key (save it now!):", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    state.generatedApiKey,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("API Key", state.generatedApiKey))
        }) {
            Text("Copy to Clipboard")
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = { viewModel.nextStep() }) {
            Text("Next")
        }
    } else {
        Button(onClick = { viewModel.generateApiKey() }) {
            Text("Generate API Key")
        }
    }
}

@Composable
private fun ReadyStep(viewModel: SetupViewModel) {
    Text("Ready!", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text("YayaPay will start the payment server and begin listening for wallet notifications.")
    Spacer(Modifier.height(16.dp))
    Button(onClick = { viewModel.completeSetup() }) {
        Text("Start YayaPay")
    }
}
