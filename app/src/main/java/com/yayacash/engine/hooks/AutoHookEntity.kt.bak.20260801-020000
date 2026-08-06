package com.yayacash.engine.hooks

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * An async hook set by the AI agent — set-and-forget until triggered (time-bound)
 * or error dispatched to the backup reasoning agent.
 *
 * Hook types:
 *   DUO_PUSH       — auto-accept Duo Security 2FA pushes
 *   NOTIFICATION   — watch for a package + text pattern, fire action
 *   ACCESSIBILITY   — reserved for future UI automation
 *
 * Lifecycle: ACTIVE → EXECUTED | EXPIRED | ERROR
 */
@Entity(
    tableName = "auto_hooks",
    indices = [Index(value = ["status"])]
)
data class AutoHookEntity(
    @PrimaryKey val id: String,
    val hookType: String,           // "DUO_PUSH" | "NOTIFICATION" | "ACCESSIBILITY"
    val packageName: String?,       // target package to watch (null = any)
    val textPattern: String?,       // regex pattern to match against notification text
    val action: String,             // "AUTO_ACCEPT" | "NOTIFY" | "CUSTOM"
    val actionPayload: String?,     // JSON blob for custom actions
    val status: String,             // "ACTIVE" | "EXECUTED" | "EXPIRED" | "ERROR"
    val expiresAt: Long,            // epoch millis — auto-expired after this
    val executedAt: Long?,          // when the hook fired
    val errorMessage: String?,      // debug log for backup agent
    val retryCount: Int = 0,
    val maxRetries: Int = 0,        // 0 = no retry
    val createdAt: Long = System.currentTimeMillis(),
    // Agent routing — where results go
    val reportUrl: String?,         // webhook URL for success (null = agente.ceo default)
    val errorReportUrl: String?,    // webhook for errors → backup reasoning agent
    val metadata: String?           // arbitrary JSON passthrough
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
