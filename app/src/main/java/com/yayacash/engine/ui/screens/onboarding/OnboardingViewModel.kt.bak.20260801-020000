package com.yayacash.engine.ui.screens.onboarding

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yayacash.engine.data.local.db.OnboardingDao
import com.yayacash.engine.data.model.onboarding.BusinessEntity
import com.yayacash.engine.data.model.onboarding.DeliveryEntity
import com.yayacash.engine.data.model.onboarding.LocationEntity
import com.yayacash.engine.data.model.onboarding.PLAN_CATALOG
import com.yayacash.engine.data.model.onboarding.PlanOption
import com.yayacash.engine.data.model.onboarding.ProductEntity
import com.yayacash.engine.data.datastore.SettingsRepository
import com.yayacash.engine.yayacash.AgenteClient
import com.yayacash.engine.yayacash.OnboardingClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class OnboardingStep { PLAN, AUTH, PROFILE, BUSINESS, RUC, LOCATION, PRODUCTS, DELIVERY, WHATSAPP, DONE }

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.PLAN,
    val plan: PlanOption = PLAN_CATALOG.first(),
    val isBusy: Boolean = false,
    val error: String? = null,
    val phone: String = "",
    val password: String = "",
    // OTC (one-time code via WhatsApp)
    val otcCode: String = "",
    val otcRequested: Boolean = false,
    val otcDevCode: String? = null,
    val otcCooldownSec: Int = 0,
    // Post-verify profile (name, business, optional password)
    val name: String = "",
    val passwordOptional: String = "",
    // Business
    val business: BusinessEntity = BusinessEntity(),
    // Location
    val location: LocationEntity = LocationEntity(),
    // Products
    val products: List<ProductEntity> = emptyList(),
    // Delivery
    val delivery: DeliveryEntity = DeliveryEntity(),
    // Flags
    val authDone: Boolean = false,
    val whatsappConnected: Boolean = false,
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val onboardingDao: OnboardingDao,
    private val settingsRepository: SettingsRepository,
    private val agenteClient: AgenteClient,
    private val onboardingClient: OnboardingClient,
) : ViewModel() {

    companion object {
        private const val TAG = "OnboardingViewModel"
    }

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            // Resume from local drafts if present
            val biz = onboardingDao.getBusiness()
            val loc = onboardingDao.getLocation()
            val prods = onboardingDao.getProducts()
            val del = onboardingDao.getDelivery()
            val ag = settingsRepository.currentAgenteConfig()
            _uiState.update {
                it.copy(
                    business = biz ?: it.business,
                    location = loc ?: it.location,
                    products = prods,
                    delivery = del ?: it.delivery,
                    authDone = ag.isAuthenticated,
                    whatsappConnected = false,
                    step = when {
                        ag.isAuthenticated && biz?.completed == true && loc?.completed == true &&
                            del?.completed == true && prods.isNotEmpty() -> OnboardingStep.WHATSAPP
                        ag.isAuthenticated && biz?.completed == true && loc?.completed == true &&
                            del?.completed == true -> OnboardingStep.PRODUCTS
                        ag.isAuthenticated && biz?.completed == true && loc?.completed == true ->
                            OnboardingStep.DELIVERY
                        ag.isAuthenticated && biz?.completed == true -> OnboardingStep.LOCATION
                        ag.isAuthenticated -> OnboardingStep.BUSINESS
                        else -> OnboardingStep.PLAN
                    }
                )
            }
        }
    }

    // ── Navigation ──────────────────────────────────────────────────────────
    fun selectPlan(slug: String) {
        val plan = PLAN_CATALOG.firstOrNull { it.slug == slug } ?: return
        _uiState.update { it.copy(plan = plan) }
    }

    fun continueFromPlan() {
        _uiState.update { it.copy(step = OnboardingStep.AUTH) }
    }

    fun continueAfterAuth() {
        _uiState.update { it.copy(step = OnboardingStep.BUSINESS) }
    }

    fun nextStep() {
        _uiState.update { st ->
            val next = when (st.step) {
                OnboardingStep.PLAN -> OnboardingStep.AUTH
                OnboardingStep.AUTH -> OnboardingStep.AUTH // OTC flow controls its own transitions
                OnboardingStep.PROFILE -> OnboardingStep.BUSINESS
                OnboardingStep.BUSINESS -> OnboardingStep.RUC
                OnboardingStep.RUC -> OnboardingStep.LOCATION
                OnboardingStep.LOCATION -> OnboardingStep.PRODUCTS
                OnboardingStep.PRODUCTS -> OnboardingStep.DELIVERY
                OnboardingStep.DELIVERY -> OnboardingStep.WHATSAPP
                OnboardingStep.WHATSAPP -> OnboardingStep.DONE
                else -> st.step
            }
            st.copy(step = next)
        }
    }

    fun backStep() {
        _uiState.update { st ->
            val prev = when (st.step) {
                OnboardingStep.PROFILE -> OnboardingStep.AUTH
                OnboardingStep.BUSINESS -> OnboardingStep.PROFILE
                OnboardingStep.RUC -> OnboardingStep.BUSINESS
                OnboardingStep.LOCATION -> OnboardingStep.RUC
                OnboardingStep.PRODUCTS -> OnboardingStep.LOCATION
                OnboardingStep.DELIVERY -> OnboardingStep.PRODUCTS
                OnboardingStep.WHATSAPP -> OnboardingStep.DELIVERY
                else -> st.step
            }
            st.copy(step = prev)
        }
    }

    // ── Auth (OTC via WhatsApp) ─────────────────────────────────────────────
    fun onPhoneChange(v: String) = _uiState.update { it.copy(phone = v) }
    fun onOtcCodeChange(v: String) = _uiState.update { it.copy(otcCode = v) }
    fun onNameChange(v: String) = _uiState.update { it.copy(name = v) }
    fun onPasswordOptionalChange(v: String) = _uiState.update { it.copy(passwordOptional = v) }

    /** Step 1: ask the agent to send a code to this phone (arrives in WhatsApp). */
    fun requestOtcCode() {
        val st = _uiState.value
        if (st.phone.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null, otcDevCode = null) }
            val base = AgenteClient.DEFAULT_BASE_URL
            onboardingClient.otcRequest(base, st.phone)
                .onSuccess { resp ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            otcRequested = true,
                            otcDevCode = resp.devCode,
                            otcCooldownSec = 30,
                        )
                    }
                    startCooldown()
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            error = e.message ?: "No se pudo enviar el código. Intenta de nuevo.",
                        )
                    }
                }
        }
    }

    private fun startCooldown() {
        viewModelScope.launch {
            while (_uiState.value.otcCooldownSec > 0) {
                kotlinx.coroutines.delay(1000)
                _uiState.update { it.copy(otcCooldownSec = it.otcCooldownSec - 1) }
            }
        }
    }

    /** Step 2: verify the code → account created, token stored. */
    fun verifyOtcCode() {
        val st = _uiState.value
        if (st.phone.isBlank() || st.otcCode.length != 6) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            val base = AgenteClient.DEFAULT_BASE_URL
            onboardingClient.otcVerify(base, st.phone, st.otcCode)
                .onSuccess { auth ->
                    if (auth.token.isBlank()) {
                        _uiState.update { it.copy(isBusy = false, error = "No se pudo verificar. Intenta de nuevo.") }
                        return@onSuccess
                    }
                    settingsRepository.setAgenteAuth(base, auth.token, auth.tenant?.id.orEmpty(), st.phone)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            authDone = true,
                            otcRequested = false,
                            otcDevCode = null,
                            password = "",
                        )
                    }
                    // Account created — now collect name, business name, optional password.
                    _uiState.update { it.copy(step = OnboardingStep.PROFILE) }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(isBusy = false, error = e.message ?: "Código incorrecto.")
                    }
                }
        }
    }

    /** Step 3: save name + business name + optional password, then continue. */
    fun saveProfile() {
        val st = _uiState.value
        if (st.name.isBlank() || st.business.businessName.isBlank()) {
            _uiState.update { it.copy(error = "Tu nombre y el nombre del negocio son obligatorios") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            // Prefill business owner + name from the profile step.
            onBusinessChange { it.copy(ownerName = st.name) }
            // Optional password: persist via agente login path if set (server sets it later).
            // For v1 we keep it local; the auth token stays valid 7d.
            _uiState.update { it.copy(isBusy = false, passwordOptional = "") }
            continueAfterAuth()
        }
    }

    // ── Business ────────────────────────────────────────────────────────────
    fun onBusinessChange(transform: (BusinessEntity) -> BusinessEntity) {
        val updated = transform(_uiState.value.business)
        _uiState.update { it.copy(business = updated) }
        viewModelScope.launch { onboardingDao.upsertBusiness(updated) }
    }

    fun saveBusiness() {
        val st = _uiState.value
        if (st.business.businessName.isBlank() || st.business.ownerName.isBlank()) {
            _uiState.update { it.copy(error = "Nombre del negocio y dueño son obligatorios") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            onboardingDao.upsertBusiness(st.business.copy(completed = true))
            onboardingDao.setBusinessCompleted(true)
            val cfg = settingsRepository.currentAgenteConfig()
            if (cfg.isAuthenticated) {
                onboardingClient.saveBusiness(
                    cfg.url, cfg.token,
                    st.business.run {
                        com.yayacash.engine.data.model.onboarding.BusinessDto(
                            businessName = businessName,
                            businessType = businessType,
                            description = description.ifBlank { null },
                            ownerName = ownerName,
                            phone = phone,
                            email = email,
                            ruc = ruc,
                            rucBusinessName = rucBusinessName,
                        )
                    }
                )
            }
            _uiState.update { it.copy(isBusy = false) }
            nextStep()
        }
    }

    // ── RUC ─────────────────────────────────────────────────────────────────
    fun onRucChange(ruc: String, rucName: String) {
        onBusinessChange { it.copy(ruc = ruc.ifBlank { null }, rucBusinessName = rucName.ifBlank { null }) }
    }

    fun skipRuc() = nextStep()

    // ── Location ────────────────────────────────────────────────────────────
    fun onLocationChange(transform: (LocationEntity) -> LocationEntity) {
        val updated = transform(_uiState.value.location)
        _uiState.update { it.copy(location = updated) }
        viewModelScope.launch { onboardingDao.upsertLocation(updated) }
    }

    fun saveLocation() {
        val st = _uiState.value
        if (st.location.district.isBlank() || st.location.address.isBlank()) {
            _uiState.update { it.copy(error = "Distrito y dirección son obligatorios") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            onboardingDao.upsertLocation(st.location.copy(completed = true))
            onboardingDao.setLocationCompleted(true)
            val cfg = settingsRepository.currentAgenteConfig()
            if (cfg.isAuthenticated) {
                onboardingClient.saveLocation(
                    cfg.url, cfg.token,
                    com.yayacash.engine.data.model.onboarding.LocationDto(
                        district = st.location.district,
                        address = st.location.address,
                        latitude = st.location.latitude,
                        longitude = st.location.longitude,
                    )
                )
            }
            _uiState.update { it.copy(isBusy = false) }
            nextStep()
        }
    }

    // ── Products ────────────────────────────────────────────────────────────
    fun addProduct(p: ProductEntity) {
        viewModelScope.launch {
            onboardingDao.upsertProduct(p)
            refreshProducts()
            val cfg = settingsRepository.currentAgenteConfig()
            if (cfg.isAuthenticated) {
                onboardingClient.saveProduct(
                    cfg.url, cfg.token,
                    p.run {
                        com.yayacash.engine.data.model.onboarding.ProductDto(
                            name = name, description = description, photoUrl = photoUrl,
                            stockQuantity = stockQuantity, price = price, priceUnit = priceUnit,
                            category = category, active = active,
                        )
                    }
                )
            }
        }
    }

    fun removeProduct(localId: Long) {
        viewModelScope.launch {
            onboardingDao.deleteProductById(localId)
            refreshProducts()
        }
    }

    private suspend fun refreshProducts() {
        _uiState.update { it.copy(products = onboardingDao.getProducts()) }
    }

    fun finishProducts() {
        viewModelScope.launch {
            refreshProducts()
            if (_uiState.value.products.isEmpty()) {
                _uiState.update { it.copy(error = "Agrega al menos un producto") }
                return@launch
            }
            nextStep()
        }
    }

    // ── Delivery ────────────────────────────────────────────────────────────
    fun onDeliveryChange(transform: (DeliveryEntity) -> DeliveryEntity) {
        val updated = transform(_uiState.value.delivery)
        _uiState.update { it.copy(delivery = updated) }
        viewModelScope.launch { onboardingDao.upsertDelivery(updated) }
    }

    fun saveDelivery() {
        val st = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            onboardingDao.upsertDelivery(st.delivery.copy(completed = true))
            onboardingDao.setDeliveryCompleted(true)
            val cfg = settingsRepository.currentAgenteConfig()
            if (cfg.isAuthenticated) {
                val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                val options = runCatching {
                    json.decodeFromString<List<String>>(st.delivery.deliveryOptions)
                }.getOrDefault(emptyList())
                val prices = runCatching {
                    json.decodeFromString<List<com.yayacash.engine.data.model.onboarding.DeliveryPriceDto>>(st.delivery.deliveryPrices)
                }.getOrDefault(emptyList())
                onboardingClient.saveDelivery(
                    cfg.url, cfg.token,
                    com.yayacash.engine.data.model.onboarding.DeliveryDto(
                        deliveryEnabled = st.delivery.deliveryEnabled,
                        deliveryOptions = options,
                        deliveryPrices = prices,
                        yayaDeliveryOptIn = st.delivery.yayaDeliveryOptIn,
                        deliveryNotes = st.delivery.deliveryNotes,
                    )
                )
            }
            _uiState.update { it.copy(isBusy = false) }
            nextStep()
        }
    }

    fun setWhatsappConnected(v: Boolean) {
        _uiState.update { it.copy(whatsappConnected = v) }
        if (v) {
            viewModelScope.launch {
                // small delay so the user sees the success state before DONE
                kotlinx.coroutines.delay(600)
                _uiState.update { it.copy(step = OnboardingStep.DONE) }
            }
        }
    }

    fun markComplete() {
        _uiState.update { it.copy(step = OnboardingStep.DONE) }
    }
}
