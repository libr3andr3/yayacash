package com.yayacash.engine.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * TransferEntity — records peer-to-peer transfers between users.
 * 
 * Each transfer has one sender and one receiver, both identified by userId.
 * Status flows: PENDING → COMPLETED | FAILED | REFUNDED.
 */
@Entity(
    tableName = "transfers",
    indices = [
        Index(value = ["senderId", "status"]),
        Index(value = ["receiverId", "status"]),
        Index(value = ["transactionId"], unique = true),
        Index(value = ["createdAt"])
    ]
)
data class TransferEntity(
    @PrimaryKey val id: String,                    // local DB primary key
    val transactionId: String,                     // server-side unique ID (txn_xxx)
    val senderId: String,                          // who sent money
    val receiverId: String,                        // who received money
    val amountCents: Long,                         // amount in sender's currency smallest units
    val currency: Currency,                        // original currency
    val description: String? = null,               // optional note from sender
    val status: TransferStatus = TransferStatus.PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val failedReason: String? = null
)

@kotlinx.serialization.Serializable
enum class TransferStatus {
    PENDING,
    COMPLETED,
    FAILED,
    REFUNDED,
    CANCELLED
}
