package com.yayacash.engine.data.local.db

import androidx.room.*
import com.yayacash.engine.data.model.TransferEntity

@Dao
interface TransferDao {

    @Query("SELECT * FROM transfers WHERE senderId = :userId ORDER BY createdAt DESC LIMIT :limit OFFSET :offset")
    suspend fun getSent(userId: String, limit: Int = 50, offset: Int = 0): List<TransferEntity>

    @Query("SELECT * FROM transfers WHERE receiverId = :userId ORDER BY createdAt DESC LIMIT :limit OFFSET :offset")
    suspend fun getReceived(userId: String, limit: Int = 50, offset: Int = 0): List<TransferEntity>

    @Query("SELECT * FROM transfers WHERE transactionId = :transactionId LIMIT 1")
    suspend fun getByTransactionId(transactionId: String): TransferEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(transfer: TransferEntity): Long

    @Update
    suspend fun update(transfer: TransferEntity): Int

    @Query("""
        UPDATE transfers 
        SET status = :status, completedAt = :completedAt, failedReason = :failedReason
        WHERE id = :id
    """)
    suspend fun setStatus(id: Long, status: String, completedAt: Long?, failedReason: String?): Int
}
