package com.yayacash.engine.ui.screens.capabilities

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CapabilitiesScreen(
    onBack: () -> Unit,
    viewModel: CapabilitiesViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    val requestPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refresh(context) }

    LaunchedEffect(Unit) { viewModel.refresh(context) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Permisos del Agente") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    "Estos son los sentidos de tu Yaya Agent. Cada permiso desbloquea una capacidad.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(12.dp))
            }
            items(state.items) { cap ->
                // Every ungranted capability leads somewhere: a runtime permission
                // opens the system dialog, special access opens its Settings page.
                // Otherwise it is a red cross with nowhere to go, and a merchant
                // whose listener got switched off has no way back.
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        when {
                            cap.permission != null -> requestPermission.launch(cap.permission)
                            cap.settingsAction != null -> openSettings(context, cap)
                        }
                    },
                    enabled = cap.actionable,
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            if (cap.granted) Icons.Default.Check else Icons.Default.Close,
                            contentDescription = null,
                            tint = if (cap.granted) Color(0xFF4CAF50) else Color(0xFFF44336)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(cap.title, style = MaterialTheme.typography.bodyLarge)
                            Text(cap.desc, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                        if (cap.granted) {
                            Text("✓", color = Color(0xFF4CAF50))
                        } else {
                            Text(
                                if (cap.actionable) "Activar" else "✗",
                                color = Color(0xFFF44336)
                            )
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(16.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("VPN Mesh (Yaya Mesh)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "El teléfono entra a la malla 10.0.0.0/24 como nodo. P2P con agentes y máquinas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )
                        Spacer(Modifier.height(8.dp))
                        if (state.vpnPrepared) {
                            Text("Listo para conectar ✓", color = Color(0xFF4CAF50))
                        } else {
                            Text("Requiere autorización del sistema", color = Color(0xFFF9A825))
                        }
                    }
                }
            }
        }
    }
}
/**
 * Special access cannot be granted by a dialog — it lives on a Settings screen.
 * Some of those screens land on a global list unless the intent carries our
 * package, so the merchant would have to find us in it themselves.
 */
private fun openSettings(context: android.content.Context, cap: CapabilityItem) {
    val action = cap.settingsAction ?: return
    val intent = android.content.Intent(action).apply {
        if (cap.needsPackageUri) data = android.net.Uri.parse("package:${context.packageName}")
        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        // Not every OEM ships every Settings screen. Fall back to the app's own
        // details page, which always exists and holds the same switches.
        try {
            context.startActivity(
                android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:${context.packageName}")
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            android.util.Log.e("Capabilities", "No Settings screen for ${cap.id}", e)
        }
    }
}
