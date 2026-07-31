package com.yayacash.engine.wallet.providers.brazil

import com.yayacash.engine.data.model.WalletType
import javax.inject.Inject

class NubankPixProvider @Inject constructor() : PixProvider() {
    override val walletType = WalletType.PIX_NUBANK
    override val packageNames = setOf("com.nu.production")
}
