package com.yayacash.engine.hooks

import android.app.Notification
import android.app.PendingIntent
import android.service.notification.StatusBarNotification
import android.util.Log

object DuoPushHandler {
    private const val TAG = "DuoPushHandler"
    const val DUO_PACKAGE = "com.duosecurity.duomobile"

    private val APPROVE_LABELS = setOf(
        "approve", "aprove", "approuver", "genehmigen",
        "approvare", "aprobar", "承認", "승인"
    )

    private val DENY_LABELS = setOf(
        "deny", "denegar", "refuser", "ablehnen",
        "negare", "negar", "拒否", "거부"
    )

    fun tryAutoAccept(sbn: StatusBarNotification): DuoPushResult {
        if (sbn.packageName != DUO_PACKAGE) {
            return DuoPushResult(false, "failed", "Not a Duo notification: ${sbn.packageName}")
        }

        val notification = sbn.notification
        val actions = notification.actions ?: return DuoPushResult(
            false, "failed", "No notification actions available"
        )

        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: ""

        Log.i(TAG, "Duo push: title='$title' text='$text' actions=${actions.size}")

        var approveAction = actions.find { action ->
            val label = action.title?.toString()?.lowercase()?.trim() ?: ""
            APPROVE_LABELS.any { label.contains(it) }
        }

        if (approveAction == null && actions.size == 1) {
            val onlyAction = actions[0]
            val label = onlyAction.title?.toString()?.trim() ?: ""
            if (label.contains("Tap To View", ignoreCase = true) ||
                label.contains("View Actions", ignoreCase = true) ||
                label.contains("Show Actions", ignoreCase = true)) {
                Log.i(TAG, "Collapsed Duo notification — invoking '$label' to expand")
                return try {
                    onlyAction.actionIntent.send()
                    DuoPushResult(true, "pending", "Tapped to view — waiting for expanded actions")
                } catch (e: PendingIntent.CanceledException) {
                    DuoPushResult(false, "failed", "Tap-to-view PendingIntent canceled: ${e.message}")
                } catch (e: Exception) {
                    DuoPushResult(false, "failed", "Tap-to-view send failed: ${e.message}")
                }
            }
        }

        if (approveAction == null) {
            val labels = actions.map { it.title }.joinToString(", ")
            return DuoPushResult(false, "failed", "No Approve action found among: [$labels]")
        }

        return try {
            approveAction.actionIntent.send()
            Log.i(TAG, "Duo push AUTO-ACCEPTED: '$title'")
            DuoPushResult(true, "approved", "Approved: $title")
        } catch (e: PendingIntent.CanceledException) {
            Log.e(TAG, "PendingIntent canceled — Duo app state changed?", e)
            DuoPushResult(false, "failed", "PendingIntent canceled: ${e.message}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send Approve PendingIntent", e)
            DuoPushResult(false, "failed", "Send failed: ${e.message}")
        }
    }

    fun isDuoPush(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != DUO_PACKAGE) return false
        val text = sbn.notification.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: sbn.notification.extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: return false
        val lower = text.lowercase()
        return lower.contains("push") || lower.contains("login") ||
               lower.contains("request") || lower.contains("solicitud") ||
               lower.contains("authentication") || lower.contains("autenticación")
    }
}

data class DuoPushResult(
    val success: Boolean,
    val state: String,
    val message: String
)
