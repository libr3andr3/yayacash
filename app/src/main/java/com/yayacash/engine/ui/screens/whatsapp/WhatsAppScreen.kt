package com.yayacash.engine.ui.screens.whatsapp

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsAppScreen(
    onBack: () -> Unit,
    viewModel: WhatsAppViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("WhatsApp") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!state.isAuthenticated) {
                LoginForm(
                    phone = state.phone,
                    password = state.password,
                    businessName = state.businessName,
                    isBusy = state.isBusy,
                    error = state.error,
                    onPhoneChange = viewModel::onPhoneChange,
                    onPasswordChange = viewModel::onPasswordChange,
                    onBusinessNameChange = viewModel::onBusinessNameChange,
                    onConnect = {
                        viewModel.connect(state.phone, state.password, state.businessName)
                    }
                )
            } else {
                ConnectionStatus(
                    state = state,
                    onStartWorker = viewModel::startWorker,
                    onLogout = viewModel::logout,
                )
                state.error?.let { err ->
                    Text(
                        err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                state.message?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun LoginForm(
    phone: String,
    password: String,
    businessName: String,
    isBusy: Boolean,
    error: String?,
    onPhoneChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onBusinessNameChange: (String) -> Unit,
    onConnect: () -> Unit,
) {
    Text(
        "Conecta tu número de WhatsApp para atender pedidos con el agente.",
        style = MaterialTheme.typography.bodyLarge
    )
    OutlinedTextField(
        value = phone,
        onValueChange = onPhoneChange,
        label = { Text("Número (E.164, ej. +51999999999)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = password,
        onValueChange = onPasswordChange,
        label = { Text("Contraseña") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = businessName,
        onValueChange = onBusinessNameChange,
        label = { Text("Nombre del negocio (solo si es nuevo)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
    Button(
        onClick = onConnect,
        enabled = !isBusy && phone.isNotBlank() && password.isNotBlank(),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (isBusy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(8.dp))
        }
        Text(if (isBusy) "Conectando…" else "Conectar WhatsApp")
    }
}

@Composable
private fun ConnectionStatus(
    state: WhatsAppUiState,
    onStartWorker: () -> Unit,
    onLogout: () -> Unit,
) {
    val connected = state.connectionStatus == "connected"

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (connected) Color(0xFFE8F5E9) else Color(0xFFFFF8E1)
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = null,
                tint = if (connected) Color(0xFF4CAF50) else Color(0xFFF9A825),
                modifier = Modifier.size(28.dp)
            )
            Column {
                Text(
                    when {
                        connected -> "WhatsApp conectado"
                        state.qrStatus == "waiting" -> "Esperando escaneo…"
                        state.workerRunning -> "Conectando…"
                        else -> "Desconectado"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
                state.linkedPhone?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
                if (!connected) {
                    Text(
                        "Escanea el código QR con WhatsApp en tu teléfono.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }

    if (!connected) {
        state.qrBitmap?.let { bmp ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "WhatsApp QR",
                        modifier = Modifier
                            .size(280.dp)
                            .padding(8.dp)
                    )
                    Text(
                        "Abre WhatsApp > Ajustes > Dispositivos vinculados > Vincular un dispositivo",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } ?: run {
            if (state.workerRunning || state.qrStatus == "waiting") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    Text("Generando código QR…")
                }
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onStartWorker, enabled = !state.isBusy) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("Generar QR")
        }
        OutlinedButton(onClick = onLogout) {
            Text("Cerrar sesión")
        }
    }
}
