package com.yayacash.engine.messaging

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SMS in and out.
 *
 * This is the one channel where the phone can *start* a conversation. Everything
 * else we drive — WhatsApp, Instagram, Messenger — can only answer a notification
 * somebody else caused. SMS needs no session, no QR, no Meta approval: the SIM is
 * already provisioned.
 *
 * Reading goes through the SMS content provider rather than notifications, so it
 * sees the real thread history instead of whatever the last notification happened
 * to show, and it keeps working after the shade is cleared.
 */
@Singleton
class SmsGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    companion object {
        private const val TAG = "SmsGateway"
        private const val MAX_BODY = 4000
    }

    fun canSend(): Boolean = has(Manifest.permission.SEND_SMS)
    fun canRead(): Boolean = has(Manifest.permission.READ_SMS)

    fun send(to: String, text: String): SmsSendResult {
        val number = to.trim()
        if (number.isBlank()) return SmsSendResult(false, error = "Recipient is empty")
        if (text.isBlank()) return SmsSendResult(false, number, error = "Message is empty")
        if (text.length > MAX_BODY) {
            return SmsSendResult(false, number, error = "Message is longer than $MAX_BODY characters")
        }
        if (!canSend()) {
            return SmsSendResult(false, number, error = "SEND_SMS permission not granted — grant it in the app")
        }

        return try {
            val sms = smsManager()
            // Anything over one GSM segment has to go as a multipart message, or
            // the carrier silently truncates it.
            val parts = sms.divideMessage(text)
            if (parts.size > 1) {
                sms.sendMultipartTextMessage(number, null, parts, null, null)
            } else {
                sms.sendTextMessage(number, null, text, null, null)
            }
            Log.i(TAG, "Sent SMS to $number (${parts.size} part(s))")
            SmsSendResult(true, number, parts = parts.size)
        } catch (e: SecurityException) {
            SmsSendResult(false, number, error = "Denied by the system: ${e.message}")
        } catch (e: IllegalArgumentException) {
            SmsSendResult(false, number, error = "Rejected: ${e.message}")
        } catch (e: Exception) {
            Log.e(TAG, "SMS send failed", e)
            SmsSendResult(false, number, error = "Send failed: ${e.message}")
        }
    }

    /**
     * Thread history, newest first. `address` narrows to one correspondent;
     * `since` is a millisecond timestamp for polling without re-reading.
     */
    fun history(limit: Int, since: Long = 0L, address: String? = null): List<SmsMessage> {
        if (!canRead()) return emptyList()

        val selection = StringBuilder("${Telephony.Sms.DATE} > ?")
        val args = mutableListOf(since.toString())
        if (!address.isNullOrBlank()) {
            selection.append(" AND ${Telephony.Sms.ADDRESS} LIKE ?")
            args.add("%${address.trim()}%")
        }

        return try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(
                    Telephony.Sms._ID,
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.DATE,
                    Telephony.Sms.TYPE,
                ),
                selection.toString(),
                args.toTypedArray(),
                "${Telephony.Sms.DATE} DESC LIMIT $limit",
            )?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            SmsMessage(
                                id = cursor.getLong(0),
                                address = cursor.getString(1),
                                text = cursor.getString(2).orEmpty(),
                                timestamp = cursor.getLong(3),
                                fromMe = cursor.getInt(4) == Telephony.Sms.MESSAGE_TYPE_SENT,
                            )
                        )
                    }
                }
            }.orEmpty()
        } catch (e: Exception) {
            Log.e(TAG, "SMS history query failed", e)
            emptyList()
        }
    }

    @Suppress("DEPRECATION")
    private fun smsManager(): SmsManager =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            SmsManager.getDefault()
        }

    private fun has(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
