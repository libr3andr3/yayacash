package com.yayacash.engine.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val serviceIntent = Intent(context, YayaCashForegroundService::class.java)
            // startForegroundService only exists from API 26; ContextCompat
            // falls back to startService on older devices.
            ContextCompat.startForegroundService(context, serviceIntent)
        }
    }
}
