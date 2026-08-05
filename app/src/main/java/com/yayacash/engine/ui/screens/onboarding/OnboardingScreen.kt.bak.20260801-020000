package com.yayacash.engine.ui.screens.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.yayacash.engine.data.model.onboarding.BusinessEntity
import com.yayacash.engine.data.model.onboarding.DeliveryEntity
import com.yayacash.engine.data.model.onboarding.LocationEntity
import com.yayacash.engine.data.model.onboarding.PLAN_CATALOG
import com.yayacash.engine.data.model.onboarding.ProductEntity
import kotlinx.serialization.serializer

private val STEP_LABELS = mapOf(
    OnboardingStep.PLAN to "1/9 · Tu plan",
    OnboardingStep.AUTH to "2/9 · Tu número",
    OnboardingStep.PROFILE to "3/9 · Tú y tu negocio",
    OnboardingStep.BUSINESS to "4/9 · Tu negocio",
    OnboardingStep.RUC to "5/9 · RUC (opcional)",
    OnboardingStep.LOCATION to "6/9 · Ubicación",
    OnboardingStep.PRODUCTS to "7/9 · Productos",
    OnboardingStep.DELIVERY to "8/9 · Delivery",
    OnboardingStep.WHATSAPP to "9/9 · WhatsApp",
    OnboardingStep.DONE to "Listo",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Yaya Agent") },
                navigationIcon = {
                    if (state.step != OnboardingStep.PLAN && state.step != OnboardingStep.AUTH) {
                        androidx.compose.material3.IconButton(onClick = viewModel::backStep) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
        ) {
            Text(
                STEP_LABELS[state.step] ?: "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))

            when (state.step) {
                OnboardingStep.PLAN -> PlanStep(state, viewModel)
                OnboardingStep.AUTH -> AuthStep(state, viewModel)
                OnboardingStep.PROFILE -> ProfileStep(state, viewModel)
                OnboardingStep.BUSINESS -> BusinessStep(state, viewModel)
                OnboardingStep.RUC -> RucStep(state, viewModel)
                OnboardingStep.LOCATION -> LocationStep(state, viewModel)
                OnboardingStep.PRODUCTS -> ProductsStep(state, viewModel)
                OnboardingStep.DELIVERY -> DeliveryStep(state, viewModel)
                OnboardingStep.WHATSAPP -> WhatsAppStep(state, viewModel)
                OnboardingStep.DONE -> DoneStep(onComplete)
            }
        }
    }
}

@Composable
private fun StepError(error: String?) {
    error?.let {
        Spacer(Modifier.height(8.dp))
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PlanStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(
            "Tu agente de IA para WhatsApp",
            style = MaterialTheme.typography.headlineSmall
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Yaya Agent atiende a tus clientes, cobra por Yape/Plin y organiza tu negocio — 24/7, en tu mismo número. Pagas por semana. Tus datos quedan en tu dispositivo.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(16.dp))

        PLAN_CATALOG.forEach { plan ->
            val selected = state.plan.slug == plan.slug
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable { viewModel.selectPlan(plan.slug) },
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    RadioButton(selected = selected, onClick = { viewModel.selectPlan(plan.slug) })
                    Column(Modifier.weight(1f)) {
                        Text(plan.name, style = MaterialTheme.typography.titleMedium)
                        Text(plan.description, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                    Text(
                        "S/${plan.pricePerWeek.toInt()}",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            "Cómo funciona: 1) Eliges tu plan. 2) Haces un Yape al número que te mostramos. 3) Creas tu cuenta con tu número. 4) Configuras tu negocio. 5) Conectas tu WhatsApp.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.Gray
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = viewModel::continueFromPlan, modifier = Modifier.fillMaxWidth()) {
            Text("Continuar")
        }
    }
}

@Composable
private fun AuthStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (!state.otcRequested) {
            Text("Tu número de WhatsApp", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Te enviaremos un código por WhatsApp. Escríbelo aquí y listo — sin contraseñas complicadas.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = state.phone,
                onValueChange = viewModel::onPhoneChange,
                label = { Text("Número (ej. +51999999999)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(16.dp))
            if (state.isBusy) {
                CircularProgressIndicator()
            } else {
                Button(
                    onClick = viewModel::requestOtcCode,
                    enabled = state.phone.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Enviar código por WhatsApp")
                }
            }
        } else {
            Text("Te enviamos un código", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Revisa tu chat con Yaya Agent en WhatsApp. El código llega ahí mismo.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = state.otcCode,
                onValueChange = viewModel::onOtcCodeChange,
                label = { Text("Código de 6 dígitos") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            state.otcDevCode?.let { dev ->
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1))) {
                    Text(
                        "Modo prueba: tu código es $dev (se enviará por WhatsApp cuando el número esté vinculado)",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            if (state.isBusy) {
                CircularProgressIndicator()
            } else {
                Button(
                    onClick = viewModel::verifyOtcCode,
                    enabled = state.otcCode.length == 6,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Verificar código")
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = viewModel::requestOtcCode,
                enabled = !state.isBusy && state.otcCooldownSec == 0,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.otcCooldownSec > 0) "Reenviar (${state.otcCooldownSec}s)" else "Reenviar código")
            }
        }
        StepError(state.error)
    }
}

@Composable
private fun ProfileStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("Tú y tu negocio", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Solo lo básico para crear tu cuenta.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = state.name,
            onValueChange = viewModel::onNameChange,
            label = { Text("Tu nombre *") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = state.business.businessName,
            onValueChange = { viewModel.onBusinessChange { cur -> cur.copy(businessName = it) } },
            label = { Text("Nombre de tu negocio *") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = state.passwordOptional,
            onValueChange = viewModel::onPasswordOptionalChange,
            label = { Text("Contraseña (opcional)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "La contraseña es opcional: con tu número de WhatsApp siempre puedes volver a entrar.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.Gray
        )
        Spacer(Modifier.height(16.dp))
        if (state.isBusy) {
            CircularProgressIndicator()
        } else {
            Button(onClick = viewModel::saveProfile, modifier = Modifier.fillMaxWidth()) {
                Text("Continuar")
            }
        }
        StepError(state.error)
    }
}

@Composable
private fun BusinessStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    val biz = state.business
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("Cuéntanos de tu negocio", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = biz.businessName,
            onValueChange = { viewModel.onBusinessChange { cur -> cur.copy(businessName = it) } },
            label = { Text("Nombre del negocio *") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = biz.businessType,
            onValueChange = { viewModel.onBusinessChange { cur -> cur.copy(businessType = it) } },
            label = { Text("Rubro (bodega, restaurante, tienda…)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = biz.description,
            onValueChange = { viewModel.onBusinessChange { cur -> cur.copy(description = it) } },
            label = { Text("Descripción (opcional)") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = biz.ownerName,
            onValueChange = { viewModel.onBusinessChange { cur -> cur.copy(ownerName = it) } },
            label = { Text("Tu nombre *") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = biz.phone,
            onValueChange = { viewModel.onBusinessChange { cur -> cur.copy(phone = it) } },
            label = { Text("Teléfono (el de tu WhatsApp)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = biz.email ?: "",
            onValueChange = { viewModel.onBusinessChange { cur -> cur.copy(email = it.ifBlank { null }) } },
            label = { Text("Email (opcional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        if (state.isBusy) {
            CircularProgressIndicator()
        } else {
            Button(onClick = viewModel::saveBusiness, modifier = Modifier.fillMaxWidth()) {
                Text("Continuar")
            }
        }
        StepError(state.error)
    }
}

@Composable
private fun RucStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    val biz = state.business
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("¿Tienes RUC?", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Opcional. Si lo agregas, tu agente podrá emitir boletas/facturas electrónicas (SUNAT) y manejar la parte fiscal de tus ventas.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = biz.ruc ?: "",
            onValueChange = { viewModel.onRucChange(it, biz.rucBusinessName ?: "") },
            label = { Text("RUC (11 dígitos, opcional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = biz.rucBusinessName ?: "",
            onValueChange = { viewModel.onRucChange(biz.ruc ?: "", it) },
            label = { Text("Razón social (si tienes RUC)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = viewModel::skipRuc, modifier = Modifier.weight(1f)) {
                Text("Omitir")
            }
            Button(onClick = viewModel::nextStep, modifier = Modifier.weight(1f)) {
                Text("Guardar")
            }
        }
    }
}

@Composable
private fun LocationStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    val loc = state.location
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("¿Dónde queda tu negocio?", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = loc.district,
            onValueChange = { viewModel.onLocationChange { cur -> cur.copy(district = it) } },
            label = { Text("Distrito * (ej. Surco, Miraflores…)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = loc.address,
            onValueChange = { viewModel.onLocationChange { cur -> cur.copy(address = it) } },
            label = { Text("Dirección *") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        if (state.isBusy) {
            CircularProgressIndicator()
        } else {
            Button(onClick = viewModel::saveLocation, modifier = Modifier.fillMaxWidth()) {
                Text("Continuar")
            }
        }
        StepError(state.error)
    }
}

@Composable
private fun ProductsStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Tus productos", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Lo que vendes: foto, precio (por unidad o medida), cantidad. Tu agente los muestra en el chat.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
            Spacer(Modifier.height(8.dp))
        }
        items(state.products, key = { it.localId }) { p ->
            ProductRow(p, onDelete = { viewModel.removeProduct(p.localId) })
        }
        item {
            AddProductCard(onAdd = viewModel::addProduct)
            Spacer(Modifier.height(8.dp))
            if (state.products.isNotEmpty()) {
                Button(onClick = viewModel::finishProducts, modifier = Modifier.fillMaxWidth()) {
                    Text("Continuar (${state.products.size} producto${if (state.products.size == 1) "" else "s"})")
                }
            }
            StepError(state.error)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ProductRow(p: ProductEntity, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Default.ShoppingCart, contentDescription = null, tint = Color(0xFF25D366))
            Column(Modifier.weight(1f)) {
                Text(p.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "S/${p.price} por ${p.priceUnit} · stock: ${p.stockQuantity}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
                p.category?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
            }
            Icon(
                Icons.Default.Delete,
                contentDescription = "Eliminar",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.clickable(onClick = onDelete)
            )
        }
    }
}

@Composable
private fun AddProductCard(onAdd: (ProductEntity) -> Unit) {
    var name by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("unit") }
    var qty by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }

    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Agregar producto", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nombre *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it },
                    label = { Text("Precio S/ *") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = qty,
                    onValueChange = { qty = it },
                    label = { Text("Cantidad") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Venta por:", style = MaterialTheme.typography.bodySmall)
                listOf("unit", "kg", "lb", "dozen", "medida").forEach { u ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = unit == u, onClick = { unit = u })
                        Text(if (u == "unit") "unidad" else u, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            OutlinedTextField(
                value = category,
                onValueChange = { category = it },
                label = { Text("Categoría (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    val priceV = price.toDoubleOrNull() ?: return@Button
                    if (name.isBlank()) return@Button
                    onAdd(
                        ProductEntity(
                            name = name.trim(),
                            price = priceV,
                            priceUnit = unit,
                            stockQuantity = qty.toDoubleOrNull() ?: 0.0,
                            category = category.ifBlank { null },
                        )
                    )
                    name = ""; price = ""; qty = ""; category = ""
                },
                enabled = name.isNotBlank() && price.toDoubleOrNull() != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Agregar")
            }
        }
    }
}

@Composable
private fun DeliveryStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    val del = state.delivery
    var ownChecked by remember { mutableStateOf(del.deliveryOptions.contains("own")) }
    var pickupChecked by remember { mutableStateOf(del.deliveryOptions.contains("pickup")) }
    var yayaChecked by remember { mutableStateOf(del.deliveryOptions.contains("yaya")) }
    var zone by remember { mutableStateOf("") }
    var zonePrice by remember { mutableStateOf("") }
    val prices = remember {
        mutableStateOf(
            runCatching {
                kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                    .decodeFromString<List<com.yayacash.engine.data.model.onboarding.DeliveryPriceDto>>(del.deliveryPrices)
            }.getOrDefault(emptyList())
        )
    }

    fun persist() {
        val opts = buildList {
            if (pickupChecked) add("pickup")
            if (ownChecked) add("own")
            if (yayaChecked) add("yaya")
        }
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        viewModel.onDeliveryChange {
            it.copy(
                deliveryEnabled = opts.isNotEmpty(),
                deliveryOptions = json.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(serializer<String>()),
                    opts
                ),
                deliveryPrices = kotlinx.serialization.json.Json.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(
                        serializer<com.yayacash.engine.data.model.onboarding.DeliveryPriceDto>()
                    ),
                    prices.value
                ),
            )
        }
    }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("¿Cómo entregas?", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Elige tus opciones de entrega. Puedes usar el servicio de delivery de Yaya: agentes de confianza que llevan tus productos.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(16.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = pickupChecked, onCheckedChange = { pickupChecked = it; persist() })
            Text("Recojo en tienda (pickup)")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = ownChecked, onCheckedChange = { ownChecked = it; persist() })
            Text("Delivery propio")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = yayaChecked, onCheckedChange = { yayaChecked = it; persist() })
            Text("Delivery Yaya (agentes de confianza) 🚀")
        }

        Spacer(Modifier.height(12.dp))
        Text("Precios por zona", style = MaterialTheme.typography.titleSmall)
        prices.value.forEach { pz ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(pz.zone, style = MaterialTheme.typography.bodyMedium)
                Text("S/${pz.price}", style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = zone,
                onValueChange = { zone = it },
                label = { Text("Zona") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = zonePrice,
                onValueChange = { zonePrice = it },
                label = { Text("S/") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                val p = zonePrice.toDoubleOrNull() ?: return@Button
                if (zone.isBlank()) return@Button
                prices.value = prices.value + com.yayacash.engine.data.model.onboarding.DeliveryPriceDto(zone.trim(), p)
                zone = ""; zonePrice = ""
                persist()
            }) {
                Text("Agregar")
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = del.deliveryNotes ?: "",
            onValueChange = { viewModel.onDeliveryChange { cur -> cur.copy(deliveryNotes = it) } },
            label = { Text("Notas de delivery (opcional)") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        if (state.isBusy) {
            CircularProgressIndicator()
        } else {
            Button(onClick = viewModel::saveDelivery, modifier = Modifier.fillMaxWidth()) {
                Text("Continuar")
            }
        }
        StepError(state.error)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun WhatsAppStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Conecta tu WhatsApp", style = MaterialTheme.typography.titleMedium)
        Text(
            "Tu agente responde desde TU número. Toca el botón y escanea el código QR con WhatsApp (Ajustes > Dispositivos vinculados > Vincular).",
            style = MaterialTheme.typography.bodyMedium
        )
        Button(
            onClick = {
                // Reuse the existing WhatsApp screen flow: mark connected after link.
                viewModel.setWhatsappConnected(true)
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Conectar WhatsApp")
        }
        Text(
            "Vas a salir de la app solo para el permiso de notificaciones y para vincular WhatsApp. Todo lo demás se configura aquí.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.Gray
        )
        StepError(state.error)
    }
}

@Composable
private fun DoneStep(onComplete: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF4CAF50), modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text("¡Tu Yaya Agent está listo!", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Tu agente ya atiende por WhatsApp, cobra por Yape y tiene tu catálogo configurado. Bienvenido al negocio automático.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onComplete, modifier = Modifier.fillMaxWidth()) {
            Text("Ir al panel")
        }
    }
}
