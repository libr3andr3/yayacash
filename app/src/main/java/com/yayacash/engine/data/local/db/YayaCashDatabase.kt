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

@Database(
    entities = [
        PaymentIntentEntity::class,
        WalletNotificationEntity::class,
        WebhookEndpointEntity::class,
        WebhookDeliveryEntity::class,
        ApiKeyEntity::class,
        WalletEntity::class,
        TransferEntity::class
    ],
    // 5: the wallet list dropped to Yape, Plin and Zelle. Rows written by an
    // older build still name PIX_NUBANK or WHATSAPP, and Room turns an enum
    // column back into a value with valueOf — which throws on a name that no
    // longer exists, taking the dashboard down on read. The version bump lets
    // fallbackToDestructiveMigration clear them. Local history is lost; the
    // backend keeps every payment it was told about.
    //
    // 6: the auto_hooks table left with the agent, and the dead business-
    // onboarding tables (business/location/product/delivery) were dropped. The
    // same destructive migration clears them from phones upgrading in place.
    version = 6,
    exportSchema = true
)
abstract class YayaCashDatabase : RoomDatabase() {
    abstract fun paymentIntentDao(): PaymentIntentDao
    abstract fun walletNotificationDao(): WalletNotificationDao
    abstract fun webhookEndpointDao(): WebhookEndpointDao
    abstract fun webhookDeliveryDao(): WebhookDeliveryDao
    abstract fun apiKeyDao(): ApiKeyDao
}
