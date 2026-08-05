package com.yayacash.engine.hooks

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "auto_hooks",
    indices = [Index(value = ["status"])]
)
data class AutoHookEntity(
    @PrimaryKey val id: String,
    val hookType: String,
    val packageName: String?,
    val textPattern: String?,
    val action: String,
    val actionPayload: String?,
    val status: String,
    val expiresAt: Long,
    val executedAt: Long?,
    val errorMessage: String?,
    val retryCount: Int = 0,
    val maxRetries: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val reportUrl: String?,
    val errorReportUrl: String?,
    val metadata: String?
)

enum class HookType(val value: String) {
    DUO_PUSH("DUO_PUSH"),
    NOTIFICATION("NOTIFICATION"),
    ACCESSIBILITY("ACCESSIBILITY");

    companion object {
        fun from(value: String): HookType? = values().find { it.value == value }
    }
}

enum class HookStatus(val value: String) {
    ACTIVE("ACTIVE"),
    EXECUTED("EXECUTED"),
    EXPIRED("EXPIRED"),
    ERROR("ERROR");

    companion object {
        fun from(value: String): HookStatus? = values().find { it.value == value }
    }
}

enum class HookAction(val value: String) {
    AUTO_ACCEPT("AUTO_ACCEPT"),
    NOTIFY("NOTIFY"),
    CUSTOM("CUSTOM");

    companion object {
        fun from(value: String): HookAction? = values().find { it.value == value }
    }
}
