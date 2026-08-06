package com.yayacash.engine.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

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
    @PrimaryKey val id: String,
    val transactionId: String,
    val senderId: String,
    val receiverId: String,
    val amountCents: Long,
    val currency: Currency,
    val description: String? = null,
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
