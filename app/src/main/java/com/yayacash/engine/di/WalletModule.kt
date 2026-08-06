package com.yayacash.engine.di

import com.yayacash.engine.wallet.WalletProvider
import com.yayacash.engine.wallet.providers.argentina.MercadoPagoArProvider
import com.yayacash.engine.wallet.providers.brazil.BradescoPixProvider
import com.yayacash.engine.wallet.providers.brazil.InterPixProvider
import com.yayacash.engine.wallet.providers.brazil.ItauPixProvider
import com.yayacash.engine.wallet.providers.brazil.NubankPixProvider
import com.yayacash.engine.wallet.providers.chile.MercadoPagoClProvider
import com.yayacash.engine.wallet.providers.colombia.DaviplataProvider
import com.yayacash.engine.wallet.providers.colombia.NequiProvider
import com.yayacash.engine.wallet.providers.mexico.MercadoPagoMxProvider
import com.yayacash.engine.wallet.providers.messaging.InstagramProvider
import com.yayacash.engine.wallet.providers.messaging.TelegramProvider
import com.yayacash.engine.wallet.providers.messaging.WhatsAppProvider
import com.yayacash.engine.wallet.providers.peru.PlinProvider
import com.yayacash.engine.wallet.providers.peru.YapeProvider
import com.yayacash.engine.wallet.providers.usa.ZelleProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
abstract class WalletModule {

    @Binds @IntoSet abstract fun yape(impl: YapeProvider): WalletProvider
    @Binds @IntoSet abstract fun plin(impl: PlinProvider): WalletProvider
    @Binds @IntoSet abstract fun nequi(impl: NequiProvider): WalletProvider
    @Binds @IntoSet abstract fun daviplata(impl: DaviplataProvider): WalletProvider
    @Binds @IntoSet abstract fun mercadoPagoMx(impl: MercadoPagoMxProvider): WalletProvider
    @Binds @IntoSet abstract fun nubankPix(impl: NubankPixProvider): WalletProvider
    @Binds @IntoSet abstract fun itauPix(impl: ItauPixProvider): WalletProvider
    @Binds @IntoSet abstract fun bradescoPix(impl: BradescoPixProvider): WalletProvider
    @Binds @IntoSet abstract fun interPix(impl: InterPixProvider): WalletProvider
    @Binds @IntoSet abstract fun mercadoPagoAr(impl: MercadoPagoArProvider): WalletProvider
    @Binds @IntoSet abstract fun mercadoPagoCl(impl: MercadoPagoClProvider): WalletProvider
    @Binds @IntoSet abstract fun zelle(impl: ZelleProvider): WalletProvider
    @Binds @IntoSet abstract fun whatsapp(impl: WhatsAppProvider): WalletProvider
    @Binds @IntoSet abstract fun instagram(impl: InstagramProvider): WalletProvider
    @Binds @IntoSet abstract fun telegram(impl: TelegramProvider): WalletProvider
}
