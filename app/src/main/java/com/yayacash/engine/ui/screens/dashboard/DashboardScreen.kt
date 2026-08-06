package com.yayacash.engine.ui.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.yayacash.engine.Features
import com.yayacash.engine.R
import com.yayacash.engine.ui.labelRes
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.yayacash.engine.data.model.PaymentIntentStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onNavigateToLogs: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToWhatsApp: () -> Unit,
    onNavigateToCapabilities: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel()
) {
    val intentCount by viewModel.todayIntentCount.collectAsState(initial = 0)
    val succeededCount by viewModel.todaySucceededCount.collectAsState(initial = 0)
    val revenue by viewModel.todayRevenue.collectAsState(initial = 0L)
    val notifCount by viewModel.todayNotificationCount.collectAsState(initial = 0)
    val recentIntents by viewModel.recentIntents.collectAsState(initial = emptyList())

    val serverRunning = viewModel.embeddedServer.isRunning()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("YayaCash") },
                actions = {
                    IconButton(onClick = onNavigateToLogs) {
                        Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.dashboard_logs))
                    }
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Default.Settings, stringResource(R.string.dashboard_settings))
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Spacer(Modifier.height(4.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (serverRunning) Color(0xFFE8F5E9) else Color(0xFFFFEBEE)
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
                            tint = if (serverRunning) Color(0xFF4CAF50) else Color(0xFFF44336),
                            modifier = Modifier.size(24.dp)
                        )
                        Column {
                            Text(
                                stringResource(if (serverRunning) R.string.dashboard_server_running else R.string.dashboard_server_stopped),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                stringResource(R.string.dashboard_port, viewModel.embeddedServer.getPort()),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            // Yaya.Cash is a payment terminal; chat linking belongs to the agent.
            if (Features.MESSAGING) item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onNavigateToWhatsApp,
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFFE8F5E9)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Default.Chat,
                            contentDescription = null,
                            tint = Color(0xFF25D366),
                            modifier = Modifier.size(28.dp)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                "WhatsApp",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "Conecta tu número y atiende pedidos con el agente",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatCard(stringResource(R.string.dashboard_stat_intents), "$intentCount", Modifier.weight(1f))
                    StatCard(stringResource(R.string.dashboard_stat_confirmed), "$succeededCount", Modifier.weight(1f))
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatCard(stringResource(R.string.dashboard_stat_revenue), "$revenue", Modifier.weight(1f))
                    StatCard(stringResource(R.string.dashboard_stat_notifications), "$notifCount", Modifier.weight(1f))
                }
            }

            item {
                Text(stringResource(R.string.dashboard_recent), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            }
            if (recentIntents.isEmpty()) {
                item {
                    Text(stringResource(R.string.dashboard_empty), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                }
            }
            items(recentIntents) { intent ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(intent.walletType.displayName, style = MaterialTheme.typography.bodyMedium)
                            Text(intent.id.take(20) + "...", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${intent.amount}", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                stringResource(intent.status.labelRes()),
                                style = MaterialTheme.typography.labelSmall,
                                color = when (intent.status) {
                                    PaymentIntentStatus.SUCCEEDED -> Color(0xFF4CAF50)
                                    PaymentIntentStatus.EXPIRED, PaymentIntentStatus.FAILED -> Color(0xFFF44336)
                                    PaymentIntentStatus.CANCELED -> Color(0xFFFF9800)
                                    else -> Color.Gray
                                }
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
    }
}
