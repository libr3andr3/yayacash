package com.yayacash.engine.messaging

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification

/**
 * What we could read off one posted notification. Everything here is derived from
 * `Notification.extras`; the live [android.app.PendingIntent]s stay on the
 * StatusBarNotification held by [ConversationStore].
 */
data class NotificationSnapshot(
    val key: String,
    val packageName: String,
    val postedAt: Long,
    val title: String?,
    val text: String?,
    val isGroup: Boolean,
    val isSummary: Boolean,
    val messages: List<ChatMessage>,
    val actions: List<String>,
    val replyActionIndex: Int?,
) {
    val canReply: Boolean get() = replyActionIndex != null
}

object NotificationParser {

    fun parse(sbn: StatusBarNotification): NotificationSnapshot {
        val notification = sbn.notification
        val extras: Bundle? = notification.extras

        val conversationTitle = extras.charSequence(Notification.EXTRA_CONVERSATION_TITLE)
        val title = conversationTitle ?: extras.charSequence(Notification.EXTRA_TITLE)
        val text = extras.charSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.charSequence(Notification.EXTRA_TEXT)

        val isGroup = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                extras?.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) == true
            // Before P, a separate conversation title is the only hint a chat has
            // a name of its own rather than being a one-to-one thread.
            else -> conversationTitle != null
        }

        val isSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0

        return NotificationSnapshot(
            key = sbn.key,
            packageName = sbn.packageName,
            postedAt = sbn.postTime,
            title = title,
            text = text,
            isGroup = isGroup,
            isSummary = isSummary,
            messages = extractMessages(extras),
            actions = notification.actions.orEmpty().map { it.title?.toString().orEmpty() },
            replyActionIndex = findReplyActionIndex(notification),
        )
    }

    /**
     * The action we would drive to answer this chat: something that takes typed
     * text. Android tags a real reply action from API 28 on; before that — and on
     * apps that never set it — the first free-form RemoteInput is the reply box.
     */
    fun findReplyActionIndex(notification: Notification): Int? {
        val actions = notification.actions ?: return null

        fun Notification.Action.takesText(): Boolean =
            remoteInputs?.any { it.allowFreeFormInput } == true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val semantic = actions.indexOfFirst {
                it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY && it.takesText()
            }
            if (semantic >= 0) return semantic
        }

        return actions.indexOfFirst { it.takesText() }.takeIf { it >= 0 }
    }

    /**
     * MessagingStyle history. Each entry is a Bundle with `text`, `time` and a
     * sender.
     *
     * Identifying our own messages matters more than it looks: an agent that
     * mistakes its own reply for an incoming message will answer itself, and
     * WhatsApp echoes every reply straight back into the thread. A null sender
     * is the documented marker, but WhatsApp does not use it — it names the
     * sender "You" and declares that name in `EXTRA_SELF_DISPLAY_NAME`. Check
     * both, plus the Person the style was built with.
     */
    @Suppress("DEPRECATION")
    private fun extractMessages(extras: Bundle?): List<ChatMessage> {
        if (extras == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return emptyList()
        val raw = extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return emptyList()

        val selfNames = selfNames(extras)

        return raw.filterIsInstance<Bundle>().mapNotNull { message ->
            val text = message.getCharSequence("text")?.toString() ?: return@mapNotNull null
            val sender = message.getCharSequence("sender")?.toString() ?: personName(message)
            ChatMessage(
                sender = sender,
                text = text,
                timestamp = message.getLong("time"),
                fromMe = sender == null || selfNames.any { it.equals(sender, ignoreCase = true) },
            )
        }
    }

    /** Every name this notification uses for the phone's own user. */
    @Suppress("DEPRECATION")
    private fun selfNames(extras: Bundle): List<String> = buildList {
        extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)
            ?.toString()?.takeIf { it.isNotBlank() }?.let { add(it) }

        // The key is public in the wire format but @hide in the SDK, so it has to
        // be named literally. Confirmed against a live WhatsApp notification.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val user = extras.getParcelable("android.messagingStyleUser") as? android.app.Person
            user?.name?.toString()?.takeIf { it.isNotBlank() }?.let { add(it) }
        }
    }

    @Suppress("DEPRECATION")
    private fun personName(message: Bundle): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val person = message.getParcelable("sender_person") as? android.app.Person ?: return null
        return person.name?.toString()
    }

    private fun Bundle?.charSequence(key: String): String? =
        this?.getCharSequence(key)?.toString()?.takeIf { it.isNotBlank() }
}
