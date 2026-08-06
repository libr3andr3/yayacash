package com.yayacash.engine.messaging

import android.service.notification.StatusBarNotification
import android.util.Log
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The live notification shade, as the agent sees it.
 *
 * A reply can only be delivered while the notification that carries it is still
 * posted — the PendingIntent behind the reply box dies with it. So this store
 * holds the actual [StatusBarNotification] objects and drops them the moment the
 * platform says they are gone. [recentMessages] is the separate, longer-lived
 * record: text survives dismissal, the ability to answer it does not.
 */
@Singleton
class ConversationStore @Inject constructor() {

    companion object {
        private const val TAG = "ConversationStore"
        private const val MAX_HISTORY = 500
    }

    private class Entry(
        val id: String,
        val sbn: StatusBarNotification,
        val snapshot: NotificationSnapshot,
    )

    private val live = ConcurrentHashMap<String, Entry>()
    private val history = ArrayDeque<LoggedMessage>()
    private val historyLock = Any()

    data class LoggedMessage(
        val conversationId: String,
        val app: String,
        val title: String?,
        val message: ChatMessage,
    )

    @Volatile
    private var listener: android.service.notification.NotificationListenerService? = null

    fun attachListener(service: android.service.notification.NotificationListenerService) {
        listener = service
    }

    fun detachListener() {
        listener = null
    }

    fun listenerOrNull() = listener

    /** Re-read the shade from scratch — on connect, and after any rebind. */
    fun seed(active: Array<StatusBarNotification>?) {
        live.clear()
        active?.forEach { record(it) }
        Log.i(TAG, "Seeded ${live.size} live notifications")
    }

    fun record(sbn: StatusBarNotification) {
        val snapshot = NotificationParser.parse(sbn)
        val id = idFor(sbn.key)
        live[id] = Entry(id, sbn, snapshot)
        appendHistory(id, snapshot)
    }

    fun remove(sbn: StatusBarNotification) {
        live.remove(idFor(sbn.key))
    }

    fun list(messagingOnly: Boolean = false, includeSummaries: Boolean = false): List<ConversationSummary> =
        live.values
            .filter { includeSummaries || !it.snapshot.isSummary }
            .filter { !messagingOnly || MessagingApps.isMessaging(it.snapshot.packageName) }
            .sortedByDescending { it.snapshot.postedAt }
            .map { it.toSummary() }

    fun detail(id: String): ConversationDetail? = live[id]?.toDetail()

    fun resolve(id: String): Pair<StatusBarNotification, NotificationSnapshot>? =
        live[id]?.let { it.sbn to it.snapshot }

    /**
     * Newest first. `since` is a message timestamp, so a caller that polls can
     * pass back the newest one it has already handled and never see it twice.
     */
    fun recentMessages(limit: Int, since: Long = 0L): List<LoggedMessage> =
        synchronized(historyLock) {
            history.asReversed()
                .asSequence()
                .filter { it.message.timestamp > since }
                .take(limit)
                .toList()
        }

    /**
     * Messaging apps repost the whole thread on every new message, so the same
     * message arrives many times. Key on the text and its timestamp inside a
     * conversation to log each one once.
     */
    private fun appendHistory(id: String, snapshot: NotificationSnapshot) {
        val messages = snapshot.messages.ifEmpty {
            snapshot.text?.let {
                listOf(ChatMessage(snapshot.title, it, snapshot.postedAt))
            }.orEmpty()
        }
        if (messages.isEmpty()) return

        synchronized(historyLock) {
            val seen = history.mapTo(HashSet()) { it.conversationId to (it.message.timestamp to it.message.text) }
            for (message in messages) {
                if ((id to (message.timestamp to message.text)) in seen) continue
                history.addLast(LoggedMessage(id, snapshot.packageName, snapshot.title, message))
            }
            while (history.size > MAX_HISTORY) history.removeFirst()
        }
    }

    private fun Entry.toSummary() = ConversationSummary(
        id = id,
        app = snapshot.packageName,
        appLabel = MessagingApps.label(snapshot.packageName),
        title = snapshot.title,
        isGroup = snapshot.isGroup,
        canReply = snapshot.canReply,
        actions = snapshot.actions,
        lastMessage = snapshot.messages.lastOrNull()?.text ?: snapshot.text,
        postedAt = snapshot.postedAt,
        messageCount = snapshot.messages.size,
    )

    private fun Entry.toDetail() = ConversationDetail(
        id = id,
        app = snapshot.packageName,
        appLabel = MessagingApps.label(snapshot.packageName),
        title = snapshot.title,
        isGroup = snapshot.isGroup,
        canReply = snapshot.canReply,
        actions = snapshot.actions,
        postedAt = snapshot.postedAt,
        messages = snapshot.messages,
    )

    /**
     * A URL-safe handle for `sbn.key`, which is a pipe-separated string that would
     * have to be escaped in every path. Derived, not sequential, so the same chat
     * keeps the same id across reposts and across app restarts.
     */
    private fun idFor(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}
