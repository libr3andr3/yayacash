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
    companion object {
        /**
         * Look back over everything ever recorded, not a window. Used when
         * replaying the shade on listener connect: a notification can sit there
         * for hours and be replayed on every rebind, so "did we already handle
         * this exact text" has to be asked without a time limit or we would
         * charge the same payment twice.
         */
        const val FOREVER = Long.MAX_VALUE
    }

    suspend fun isDuplicate(rawText: String, windowMs: Long): Boolean {
        val hash = computeHash(rawText)
        // Not `now - FOREVER`: that overflows into the future and matches nothing.
        val since = if (windowMs == FOREVER) 0L else System.currentTimeMillis() - windowMs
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
