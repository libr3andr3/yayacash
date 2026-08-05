package com.yayacash.engine.data.model.onboarding

import kotlinx.serialization.Serializable

// ── API DTOs (wire contract from ENTRY 009) ─────────────────────────────────

@Serializable
data class BusinessDto(
    val businessName: String,
    val businessType: String,
    val description: String? = null,
    val ownerName: String,
    val phone: String,
    val email: String? = null,
    val ruc: String? = null,
    val rucBusinessName: String? = null,
)

@Serializable
data class LocationDto(
    val district: String,
    val address: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

@Serializable
data class ProductDto(
    val name: String,
    val description: String? = null,
    val photoUrl: String? = null,
    val stockQuantity: Double,
    val price: Double,
    val priceUnit: String,
    val category: String? = null,
    val active: Boolean = true,
)

@Serializable
data class DeliveryPriceDto(val zone: String, val price: Double)

@Serializable
data class DeliveryDto(
    val deliveryEnabled: Boolean,
    val deliveryOptions: List<String>,
    val deliveryPrices: List<DeliveryPriceDto>,
    val yayaDeliveryOptIn: Boolean,
    val deliveryNotes: String? = null,
)

@Serializable
data class PlanActivateDto(
    val planSlug: String,
    val paymentMethod: String = "yape",
    val paymentReference: String,
)

@Serializable
data class PlanActivateResponse(
    val active: Boolean,
    val plan: String? = null,
    val expiresAt: Long? = null,
)

@Serializable
data class OnboardingStatusDto(
    val business: BusinessDto? = null,
    val location: LocationDto? = null,
    val products: List<ProductDto> = emptyList(),
    val delivery: DeliveryDto? = null,
    val plan: PlanInfoDto? = null,
    val whatsapp: String? = null,
)

@Serializable
data class PlanInfoDto(
    val slug: String,
    val name: String,
    val price: Double,
)

@Serializable
data class ApiError(val error: String? = null)

// ── Plan catalog (mirrors platform_plans) ──────────────────────────────────

data class PlanOption(
    val slug: String,
    val name: String,
    val pricePerWeek: Double,
    val description: String,
)

val PLAN_CATALOG = listOf(
    PlanOption("yaya-basic", "Yaya Agent Básico", 10.0, "1 semana · uso con límites"),
    PlanOption("yaya-pro", "Yaya Agent Pro", 50.0, "1 semana · 10x más uso"),
    PlanOption("yaya-enterprise", "Yaya Agent Enterprise", 100.0, "1 semana · uso alto, soporte"),
)
