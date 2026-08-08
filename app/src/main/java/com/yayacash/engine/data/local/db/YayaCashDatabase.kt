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
    // 5: the wallet list dropped to Yape, Plin and Zelle. Rows written by an
    // older build still name PIX_NUBANK or WHATSAPP, and Room turns an enum
    // column back into a value with valueOf — which throws on a name that no
    // longer exists, taking the dashboard down on read. The version bump lets
    // fallbackToDestructiveMigration clear them. Local history is lost; the
    // backend keeps every payment it was told about.
    version = 5,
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
