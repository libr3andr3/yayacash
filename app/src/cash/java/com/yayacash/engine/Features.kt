package com.yayacash.engine

/**
 * Yaya.Cash — payments only.
 *
 * The notification listener still runs, because reading wallet notifications is
 * how payments are captured at all. What it will not do is retain chat history
 * or expose anything that can answer a message: a payment terminal has no
 * business holding the merchant's conversations.
 */
object Features {
    const val MESSAGING = false
    const val MESH = false
    const val SMS = false
}
