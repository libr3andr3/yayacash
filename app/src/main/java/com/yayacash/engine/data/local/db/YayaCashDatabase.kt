package com.yayacash.engine.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.yayacash.engine.data.model.ApiKeyEntity
import com.yayacash.engine.data.model.PaymentIntentEntity
import com.yayacash.engine.data.model.TransferEntity
import com.yayacash.engine.data.model.WalletEntity
import com.yayacash.engine.data.model.WalletNotificationEntity
import com.yayacash.engine.data.model.WebhookDeliveryEntity
import com.yayacash.engine.data.model.WebhookEndpointEntity
import com.yayacash.engine.data.model.onboarding.BusinessEntity
import com.yayacash.engine.data.model.onboarding.DeliveryEntity
import com.yayacash.engine.data.model.onboarding.LocationEntity
import com.yayacash.engine.data.model.onboarding.ProductEntity
import com.yayacash.engine.hooks.AutoHookEntity

@Database(
    entities = [
        PaymentIntentEntity::class,
        WalletNotificationEntity::class,
        WebhookEndpointEntity::class,
        WebhookDeliveryEntity::class,
        ApiKeyEntity::class,
        BusinessEntity::class,
        LocationEntity::class,
        ProductEntity::class,
        DeliveryEntity::class,
        WalletEntity::class,
        TransferEntity::class,
        AutoHookEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class YayaCashDatabase : RoomDatabase() {
    abstract fun paymentIntentDao(): PaymentIntentDao
    abstract fun walletNotificationDao(): WalletNotificationDao
    abstract fun webhookEndpointDao(): WebhookEndpointDao
    abstract fun webhookDeliveryDao(): WebhookDeliveryDao
    abstract fun apiKeyDao(): ApiKeyDao
    abstract fun onboardingDao(): OnboardingDao
    abstract fun autoHookDao(): AutoHookDao
}
