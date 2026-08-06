package com.yayacash.engine.messaging

/**
 * The apps we treat as conversational. Membership only affects labelling and the
 * `?messaging=true` filter — replying works against any notification that carries
 * a free-form RemoteInput, known app or not.
 */
object MessagingApps {

    const val WHATSAPP = "com.whatsapp"
    const val WHATSAPP_BUSINESS = "com.whatsapp.w4b"
    const val INSTAGRAM = "com.instagram.android"
    const val MESSENGER = "com.facebook.orca"
    const val MESSENGER_LITE = "com.facebook.mlite"
    const val FACEBOOK = "com.facebook.katana"

    private val labels = mapOf(
        WHATSAPP to "WhatsApp",
        WHATSAPP_BUSINESS to "WhatsApp Business",
        INSTAGRAM to "Instagram",
        MESSENGER to "Messenger",
        MESSENGER_LITE to "Messenger Lite",
        FACEBOOK to "Facebook",
        "org.telegram.messenger" to "Telegram",
        "com.google.android.apps.messaging" to "Messages",
        "com.Slack" to "Slack",
        "com.discord" to "Discord",
        "com.microsoft.teams" to "Teams",
        "org.thoughtcrime.securesms" to "Signal",
    )

    val known: Set<String> = labels.keys

    fun label(packageName: String): String = labels[packageName] ?: packageName

    fun isMessaging(packageName: String): Boolean = packageName in labels
}
