package com.yayacash.engine.messaging

import kotlinx.serialization.Serializable

/** One message inside a chat, as the app chose to expose it on the notification. */
@Serializable
data class ChatMessage(
    val sender: String?,
    val text: String,
    val timestamp: Long,
    val fromMe: Boolean = false,
)

/** A live conversation notification, listed. */
@Serializable
data class ConversationSummary(
    val id: String,
    val app: String,
    val appLabel: String,
    val title: String?,
    val isGroup: Boolean,
    val canReply: Boolean,
    val actions: List<String>,
    val lastMessage: String?,
    val postedAt: Long,
    val messageCount: Int,
)

/** A live conversation notification, with everything the app exposed. */
@Serializable
data class ConversationDetail(
    val id: String,
    val app: String,
    val appLabel: String,
    val title: String?,
    val isGroup: Boolean,
    val canReply: Boolean,
    val actions: List<String>,
    val postedAt: Long,
    val messages: List<ChatMessage>,
)

@Serializable
data class SmsMessage(
    val id: Long,
    val address: String?,
    val text: String,
    val timestamp: Long,
    val fromMe: Boolean,
)

@Serializable
data class SmsSendResult(
    val ok: Boolean,
    val to: String? = null,
    val parts: Int = 0,
    val error: String? = null,
)

@Serializable
data class ReplyResult(
    val ok: Boolean,
    val id: String,
    val app: String? = null,
    val sent: String? = null,
    val error: String? = null,
)
