package com.yayacash.engine.di

import com.yayacash.engine.wallet.WalletProvider
import com.yayacash.engine.wallet.providers.peru.PlinProvider
import com.yayacash.engine.wallet.providers.peru.YapeProvider
import com.yayacash.engine.wallet.providers.usa.ZelleProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/**
 * The whole set of packages whose notifications this app will read.
 *
 * A provider bound here is what makes [com.yayacash.engine.notification.NotificationRouter]
 * look at a notification at all — anything from a package no provider claims is
 * dropped before its text is touched. Adding a provider is therefore a decision
 * about what the terminal is allowed to read, not only about what it can parse.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class WalletModule {

    @Binds @IntoSet abstract fun yape(impl: YapeProvider): WalletProvider
    @Binds @IntoSet abstract fun plin(impl: PlinProvider): WalletProvider
    @Binds @IntoSet abstract fun zelle(impl: ZelleProvider): WalletProvider
}
