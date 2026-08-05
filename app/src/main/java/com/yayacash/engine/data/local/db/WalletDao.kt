package com.yayacash.engine.data.local.db

import androidx.room.*
import com.yayacash.engine.data.model.WalletEntity

@Dao
interface WalletDao {

    @Query("SELECT * FROM wallets WHERE userId = :userId LIMIT 1")
    suspend fun getWalletByUserId(userId: String): WalletEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(wallet: WalletEntity): Long

    @Query("""
        UPDATE wallets 
        SET balanceCents = balanceCents + :delta, lastSyncedAt = :updatedAt
        WHERE userId = :userId
    """)
    suspend fun updateBalance(userId: String, delta: Long, updatedAt: Long): Int

    @Query("SELECT * FROM wallets ORDER BY createdAt DESC")
    suspend fun getAll(): List<WalletEntity>
}
