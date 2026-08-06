package com.yayacash.engine.messaging

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Answers chats by driving the reply box the app itself put on its notification.
 *
 * This is the same path the system UI uses for inline reply: fill the action's
 * RemoteInput and fire its PendingIntent. It needs no per-app integration and no
 * accessibility service — WhatsApp, Instagram and Messenger all ship a
 * RemoteInput reply action, so all three answer the same way.
 */
@Singleton
class NotificationReplyManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: ConversationStore,
) {
    companion object { private const val TAG = "NotificationReply" }

    fun reply(id: String, text: String): ReplyResult {
        if (text.isBlank()) return ReplyResult(false, id, error = "Reply text is empty")

        val (sbn, snapshot) = store.resolve(id)
            ?: return ReplyResult(false, id, error = "No live notification $id — it was dismissed or never seen")

        val index = snapshot.replyActionIndex
            ?: return ReplyResult(
                false, id, snapshot.packageName,
                error = "${MessagingApps.label(snapshot.packageName)} did not offer a reply box on this notification"
            )

        val action = sbn.notification.actions?.getOrNull(index)
            ?: return ReplyResult(false, id, snapshot.packageName, error = "Reply action disappeared")

        val remoteInputs = action.remoteInputs?.filter { it.allowFreeFormInput }
        if (remoteInputs.isNullOrEmpty()) {
            return ReplyResult(false, id, snapshot.packageName, error = "Reply action takes no free-form text")
        }

        return try {
            val fillIn = Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val results = Bundle().apply {
                remoteInputs.forEach { putCharSequence(it.resultKey, text) }
            }
            RemoteInput.addResultsToIntent(remoteInputs.toTypedArray(), fillIn, results)

            action.actionIntent.send(context, 0, fillIn)
            Log.i(TAG, "Replied on ${snapshot.packageName} (${snapshot.title}): ${text.take(60)}")
            ReplyResult(true, id, snapshot.packageName, sent = text)
        } catch (e: PendingIntent.CanceledException) {
            Log.e(TAG, "Reply PendingIntent canceled for $id", e)
            ReplyResult(false, id, snapshot.packageName, error = "Reply intent canceled — the chat notification went stale")
        } catch (e: Exception) {
            Log.e(TAG, "Reply failed for $id", e)
            ReplyResult(false, id, snapshot.packageName, error = "Reply failed: ${e.message}")
        }
    }

    /** Fire a non-text action by its visible label — "Mark as read", "Like", "Approve". */
    fun act(id: String, actionTitle: String): ReplyResult {
        val (sbn, snapshot) = store.resolve(id)
            ?: return ReplyResult(false, id, error = "No live notification $id")

        val action = sbn.notification.actions.orEmpty().firstOrNull {
            it.title?.toString().equals(actionTitle, ignoreCase = true)
        } ?: return ReplyResult(
            false, id, snapshot.packageName,
            error = "No action '$actionTitle'. Available: ${snapshot.actions.joinToString(", ")}"
        )

        // Firing a text action with an empty intent is how you send a blank
        // message to someone. Refuse, and point at the endpoint that carries text.
        if (action.remoteInputs?.isNotEmpty() == true) {
            return ReplyResult(
                false, id, snapshot.packageName,
                error = "'$actionTitle' expects text — use POST /messages/$id/reply instead"
            )
        }

        return try {
            action.actionIntent.send(context, 0, Intent())
            ReplyResult(true, id, snapshot.packageName, sent = actionTitle)
        } catch (e: Exception) {
            Log.e(TAG, "Action '$actionTitle' failed for $id", e)
            ReplyResult(false, id, snapshot.packageName, error = "Action failed: ${e.message}")
        }
    }

    fun dismiss(id: String): Boolean {
        val (sbn, _) = store.resolve(id) ?: return false
        val listener = store.listenerOrNull() ?: return false
        return try {
            listener.cancelNotification(sbn.key)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Dismiss failed for $id", e)
            false
        }
    }
}
