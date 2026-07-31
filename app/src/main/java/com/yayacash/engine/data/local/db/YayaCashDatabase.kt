package com.yayacash.engine.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.yayacash.engine.data.model.ApiKeyEntity
import com.yayacash.engine.data.model.PaymentIntentEntity
import com.yayacash.engine.data.model.WalletNotificationEntity
import com.yayacash.engine.data.model.WebhookDeliveryEntity
import com.yayacash.engine.data.model.WebhookEndpointEntity

@Database(
    entities = [
        PaymentIntentEntity::class,
        WalletNotificationEntity::class,
        WebhookEndpointEntity::class,
        WebhookDeliveryEntity::class,
        ApiKeyEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class YayaCashDatabase : RoomDatabase() {
    abstract fun paymentIntentDao(): PaymentIntentDao
    abstract fun walletNotificationDao(): WalletNotificationDao
    abstract fun webhookEndpointDao(): WebhookEndpointDao
    abstract fun webhookDeliveryDao(): WebhookDeliveryDao
    abstract fun apiKeyDao(): ApiKeyDao
}
