package com.yayacash.engine.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.yayacash.engine.R
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yayacash.engine.data.local.db.ApiKeyDao
import com.yayacash.engine.data.model.ApiKeyEntity
import com.yayacash.engine.data.datastore.SettingsRepository
import com.yayacash.engine.server.auth.ApiKeyAuth
import com.yayacash.engine.util.IdGenerator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class YayaCashAccount(
    val userId: String,
    val apiKey: String,
    val tenantId: String,
    val enrolled: Boolean,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val apiKeyDao: ApiKeyDao,
    private val idGenerator: IdGenerator,
    private val settings: SettingsRepository,
) : ViewModel() {

    val apiKeys = apiKeyDao.getAll()

    private val _newKey = MutableStateFlow<String?>(null)
    val newKey: StateFlow<String?> = _newKey

    /**
     * The yaya.cash account key, which is what enrolls a machine — distinct from
     * the local keys above, which only open this phone's own API.
     */
    private val _yayaCash = MutableStateFlow<YayaCashAccount?>(null)
    val yayaCash: StateFlow<YayaCashAccount?> = _yayaCash

    init { refreshYayaCash() }

    fun refreshYayaCash() {
        viewModelScope.launch {
            val cfg = settings.currentYayaCashConfig()
            _yayaCash.value = if (cfg.apiKey.isBlank()) null else YayaCashAccount(
                userId = cfg.userId,
                apiKey = cfg.apiKey,
                tenantId = cfg.tenantId,
                enrolled = cfg.isEnrolled,
            )
        }
    }

    fun createApiKey(name: String) {
        viewModelScope.launch {
            val rawKey = idGenerator.apiKeySecret()
            val hash = ApiKeyAuth.hashKey(rawKey)
            apiKeyDao.insert(ApiKeyEntity(
                id = idGenerator.apiKeyId(),
                name = name,
                keyHash = hash,
                keyPrefix = rawKey.take(12) + "..."
            ))
            _newKey.value = rawKey
        }
    }

    fun revokeKey(id: String) {
        viewModelScope.launch { apiKeyDao.revoke(id) }
    }

    fun clearNewKey() { _newKey.value = null }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val apiKeys by viewModel.apiKeys.collectAsState(initial = emptyList())
    val newKey by viewModel.newKey.collectAsState()
    val yayaCash by viewModel.yayaCash.collectAsState()
    var showYayaKey by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // Setup may have finished since this screen was last built.
    LaunchedEffect(Unit) { viewModel.refreshYayaCash() }
    var keyName by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.settings_back))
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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // The yaya.cash account key. This is the one that enrolls an ESP32,
            // so it has to be readable from the phone — a merchant cannot type in
            // a key they were never shown.
            yayaCash?.let { account ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Cuenta yaya.cash", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Usa esta API key para vincular una máquina (ESP32).",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                            Spacer(Modifier.height(8.dp))
                            Text("Usuario: ${account.userId}", style = MaterialTheme.typography.bodySmall)
                            if (account.tenantId.isNotBlank()) {
                                Text("Tenant: ${account.tenantId}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (!account.enrolled) {
                                Text(
                                    "Teléfono aún no vinculado — completa la configuración.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFF9A825)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                if (showYayaKey) account.apiKey
                                else account.apiKey.take(8) + "…".repeat(3) + account.apiKey.takeLast(4),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { showYayaKey = !showYayaKey }) {
                                    Text(if (showYayaKey) "Ocultar" else "Mostrar")
                                }
                                OutlinedButton(onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText("yaya.cash API Key", account.apiKey)
                                    )
                                }) {
                                    Text(stringResource(R.string.settings_copy))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            item {
                Text(stringResource(R.string.settings_apikeys), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
            }

            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("YayaCash v${com.yayacash.engine.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Canal oficial de actualizaciones: https://yaya.cash/updates",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = {
                            com.yayacash.engine.updates.UpdateCheckWorker.scheduleOnce(context)
                        }) {
                            Text("Buscar actualizaciones")
                        }
                    }
                }
            }

            newKey?.let { key ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(stringResource(R.string.settings_newkey_savenow), style = MaterialTheme.typography.labelMedium)
                            Text(key, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("API Key", key))
                                }) {
                                    Text(stringResource(R.string.settings_copy))
                                }
                                OutlinedButton(onClick = { viewModel.clearNewKey() }) {
                                    Text(stringResource(R.string.settings_dismiss))
                                }
                            }
                        }
                    }
                }
            }

            item {
                val keyName = stringResource(R.string.settings_key_default_name, apiKeys.size + 1)
                Button(onClick = { viewModel.createApiKey(keyName) }) {
                    Text(stringResource(R.string.settings_create_key))
                }
                Spacer(Modifier.height(8.dp))
            }

            items(apiKeys) { key ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(key.name, style = MaterialTheme.typography.bodyMedium)
                            Text(key.keyPrefix, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                            Text(
                                stringResource(if (key.active) R.string.settings_key_active else R.string.settings_key_revoked),
                                color = if (key.active) Color(0xFF4CAF50) else Color(0xFFF44336),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (key.active) {
                            OutlinedButton(onClick = { viewModel.revokeKey(key.id) }) {
                                Text(stringResource(R.string.settings_revoke))
                            }
                        }
                    }
                }
            }
        }
    }
}
