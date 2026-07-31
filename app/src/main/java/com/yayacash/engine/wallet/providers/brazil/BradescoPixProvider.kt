package com.yayacash.engine.wallet.providers.brazil

import com.yayacash.engine.data.model.WalletType
import javax.inject.Inject

class BradescoPixProvider @Inject constructor() : PixProvider() {
    override val walletType = WalletType.PIX_BRADESCO
    override val packageNames = setOf("com.bradesco")
}
