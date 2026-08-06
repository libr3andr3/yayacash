package com.yayacash.engine.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * WalletEntity — per-user balance store on-device and synced via yaya.cash server.
 * 
 * Each authenticated user gets exactly one wallet.  Balances are held in smallest
 * units of a currency (USD cents, PEN céntimos, etc.).  The wallet is created
 * automatically during onboarding once auth succeeds.
 */
@Entity(
    tableName = "wallets",
    indices = [Index(value = ["userId"], unique = true)]
)
data class WalletEntity(
    @PrimaryKey val id: String,           // same as userId (one-wallet-per-user)
    val userId: String,                   // owner
    val balanceCents: Long = 0L,          // current balance in smallest units
    val currency: Currency = Currency.USD, // primary display currency
    val lastSyncedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
)
