package com.yayacash.engine.wallet.providers.brazil

import com.yayacash.engine.data.model.WalletType
import javax.inject.Inject

class ItauPixProvider @Inject constructor() : PixProvider() {
    override val walletType = WalletType.PIX_ITAU
    override val packageNames = setOf("com.itau")
}
