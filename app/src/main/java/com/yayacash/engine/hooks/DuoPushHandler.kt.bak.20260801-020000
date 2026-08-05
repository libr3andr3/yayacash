package com.yayacash.engine.hooks

import android.app.Notification
import android.app.PendingIntent
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Handles Duo Security push notifications — auto-accept via the notification action PendingIntent.
 *
 * Duo Mobile (com.duosecurity.duomobile) delivers push notifications with
 * Approve/Deny actions as broadcast PendingIntents (to support Android Wear).
 * Because they're broadcasts, we CAN invoke them from a different app context.
 *
 * The notify() / quick-action style pushes from Duo v4+ have:
 *   - Notification.Action with title "Approve" (or localized equivalent)
 *   - Notification.Action with title "Deny"
 *   - The Approve PendingIntent is a broadcast that the Duo app intercepts
 */
object DuoPushHandler {
    private const val TAG = "DuoPushHandler"
    const val DUO_PACKAGE = "com.duosecurity.duomobile"

    /** Known "Approve" button labels across locales Duo ships in. */
    private val APPROVE_LABELS = setOf(
        "approve", "aprove", "approuver", "genehmigen",
        "approvare", "aprobar", "承認", "승인"
    )

    /** Known "Deny" button labels — used to skip, not to invoke. */
    private val DENY_LABELS = setOf(
        "deny", "denegar", "refuser", "ablehnen",
        "negare", "negar", "拒否", "거부"
    )

    /**
     * Try to auto-accept a Duo push from the given notification.
     * Returns DuoPushResult with success/failure details.
     */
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

        // Find the Approve action
        var approveAction = actions.find { action ->
            val label = action.title?.toString()?.lowercase()?.trim() ?: ""
            APPROVE_LABELS.any { label.contains(it) }
        }

        if (approveAction == null && actions.size == 1) {
            // Android 14+ collapses Duo actions into a single "Tap To View Actions"
            // entry. Invoking it fires the Duo app which shows the Approve/Deny UI.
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

        // Try to invoke the Approve PendingIntent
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

    /**
     * Quick check: is this notification likely a Duo push (not a setup/config notif)?
     */
    fun isDuoPush(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != DUO_PACKAGE) return false
        val text = sbn.notification.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: sbn.notification.extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: return false
        // Heuristic: Duo push text typically contains "push" or "login" or "request"
        val lower = text.lowercase()
        return lower.contains("push") || lower.contains("login") ||
               lower.contains("request") || lower.contains("solicitud") ||
               lower.contains("authentication") || lower.contains("autenticación")
    }
}

data class DuoPushResult(
    val success: Boolean,
    val state: String,   // "approved" | "pending" | "failed"
    val message: String
)
