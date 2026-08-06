package com.yayacash.engine.notification

import com.yayacash.engine.data.local.db.WalletNotificationDao
import com.yayacash.engine.data.model.WalletType
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeduplicationManager @Inject constructor(
    private val walletNotificationDao: WalletNotificationDao
) {
    suspend fun isDuplicate(rawText: String, windowMs: Long): Boolean {
        val hash = computeHash(rawText)
        val since = System.currentTimeMillis() - windowMs
        return walletNotificationDao.countByHashSince(hash, since) > 0
    }

    /**
     * Guards against the same person paying the same amount twice in quick
     * succession — but only for wallets whose notifications carry nothing unique
     * per payment. A window of 0 disables it, which is the right setting when the
     * text itself is already unique (see [WalletProvider.dedupSenderAmountWindowMs]):
     * two genuine payments would otherwise look identical and the second would be
     * thrown away.
     */
    suspend fun isDuplicatePayment(
        senderName: String,
        amount: Long,
        walletType: WalletType,
        windowMs: Long
    ): Boolean {
        if (windowMs <= 0) return false
        val since = System.currentTimeMillis() - windowMs
        return walletNotificationDao.countBySenderAmountWalletSince(senderName, amount, walletType, since) > 0
    }

    fun computeHash(rawText: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(rawText.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
