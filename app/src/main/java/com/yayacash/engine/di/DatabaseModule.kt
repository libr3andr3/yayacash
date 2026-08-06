package com.yayacash.engine.di

import android.content.Context
import androidx.room.Room
import com.yayacash.engine.data.local.db.ApiKeyDao
import com.yayacash.engine.data.local.db.AutoHookDao
import com.yayacash.engine.data.local.db.OnboardingDao
import com.yayacash.engine.data.local.db.PaymentIntentDao
import com.yayacash.engine.data.local.db.WalletNotificationDao
import com.yayacash.engine.data.local.db.WebhookDeliveryDao
import com.yayacash.engine.data.local.db.WebhookEndpointDao
import com.yayacash.engine.data.local.db.YayaCashDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): YayaCashDatabase =
        Room.databaseBuilder(context, YayaCashDatabase::class.java, "yayacash.db")
            .fallbackToDestructiveMigration()
            .build()

    @Provides fun providePaymentIntentDao(db: YayaCashDatabase): PaymentIntentDao = db.paymentIntentDao()
    @Provides fun provideWalletNotificationDao(db: YayaCashDatabase): WalletNotificationDao = db.walletNotificationDao()
    @Provides fun provideWebhookEndpointDao(db: YayaCashDatabase): WebhookEndpointDao = db.webhookEndpointDao()
    @Provides fun provideWebhookDeliveryDao(db: YayaCashDatabase): WebhookDeliveryDao = db.webhookDeliveryDao()
    @Provides fun provideApiKeyDao(db: YayaCashDatabase): ApiKeyDao = db.apiKeyDao()
    @Provides fun provideOnboardingDao(db: YayaCashDatabase): OnboardingDao = db.onboardingDao()
    @Provides fun provideAutoHookDao(db: YayaCashDatabase): AutoHookDao = db.autoHookDao()
}
