package com.yayacash.engine.wallet.providers.messaging

import com.yayacash.engine.data.model.WalletType
import javax.inject.Inject

class InstagramProvider @Inject constructor() : MessengerConfirmationProvider() {
    override val walletType = WalletType.INSTAGRAM
    override val packageNames = setOf("com.instagram.android")
}
