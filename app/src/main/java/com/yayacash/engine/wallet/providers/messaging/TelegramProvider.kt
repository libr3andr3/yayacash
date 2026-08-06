package com.yayacash.engine.wallet.providers.messaging

import com.yayacash.engine.data.model.WalletType
import javax.inject.Inject

class TelegramProvider @Inject constructor() : MessengerConfirmationProvider() {
    override val walletType = WalletType.TELEGRAM
    override val packageNames = setOf(
        "org.telegram.messenger",
        "org.telegram.messenger.business",
    )
}
