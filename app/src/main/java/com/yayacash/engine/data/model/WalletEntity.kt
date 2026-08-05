package com.yayacash.engine.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "wallets",
    indices = [Index(value = ["userId"], unique = true)]
)
data class WalletEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val balanceCents: Long = 0L,
    val currency: Currency = Currency.USD,
    val lastSyncedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
)
