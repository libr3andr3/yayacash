package com.yayacash.engine.wallet.providers.messaging

import com.yayacash.engine.data.model.WalletType
import javax.inject.Inject

class WhatsAppProvider @Inject constructor() : MessengerConfirmationProvider() {
    override val walletType = WalletType.WHATSAPP
    override val packageNames = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.whatsapp.business",
    )
}
