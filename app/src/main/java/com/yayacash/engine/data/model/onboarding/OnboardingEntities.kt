package com.yayacash.engine.data.model.onboarding

import androidx.room.Entity
import androidx.room.PrimaryKey


@Entity(tableName = "onboarding_business")
data class BusinessEntity(
    @PrimaryKey val id: Int = 1,
    val businessName: String = "",
    val businessType: String = "",
    val description: String = "",
    val ownerName: String = "",
    val phone: String = "",
    val email: String? = null,
    val ruc: String? = null,
    val rucBusinessName: String? = null,
    val completed: Boolean = false,
)

@Entity(tableName = "onboarding_location")
data class LocationEntity(
    @PrimaryKey val id: Int = 1,
    val district: String = "",
    val address: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val completed: Boolean = false,
)

@Entity(tableName = "onboarding_products")
data class ProductEntity(
    @PrimaryKey(autoGenerate = true) val localId: Long = 0,
    val serverId: String? = null,
    val name: String,
    val description: String? = null,
    val photoUri: String? = null,
    val photoUrl: String? = null,
    val stockQuantity: Double,
    val price: Double,
    val priceUnit: String,
    val category: String? = null,
    val active: Boolean = true,
    val syncState: String = "pending",
)

@Entity(tableName = "onboarding_delivery")
data class DeliveryEntity(
    @PrimaryKey val id: Int = 1,
    val deliveryEnabled: Boolean = false,
    val deliveryOptions: String = "[]",
    val deliveryPrices: String = "[]",
    val yayaDeliveryOptIn: Boolean = false,
    val deliveryNotes: String? = null,
    val completed: Boolean = false,
)
