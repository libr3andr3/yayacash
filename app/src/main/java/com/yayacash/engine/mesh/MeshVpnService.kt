package com.yayacash.engine.mesh

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MeshVpnService : VpnService() {

    companion object {
        private const val TAG = "MeshVpnService"
        const val ACTION_START = "com.yayacash.engine.mesh.START"
        const val ACTION_STOP = "com.yayacash.engine.mesh.STOP"
        private const val MAX_PACKET = 32767
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunFd: ParcelFileDescriptor? = null
    private var running = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopVpn()
            else -> startVpn()
        }
        return START_STICKY
    }

    private fun startVpn() {
        if (running) return
        try {
            val builder = Builder()
            builder.addAddress("10.99.0.10", 32)
            builder.addRoute("10.99.0.0", 24)
            builder.addRoute("10.0.0.0", 24)
            builder.addDnsServer("10.0.0.1")
            builder.setSession("Yaya Mesh")
            builder.setMtu(1400)

            tunFd = builder.establish()
            if (tunFd == null) {
                Log.e(TAG, "establish() returned null — VPN not authorized?")
                return
            }
            running = true
            Log.i(TAG, "Mesh VPN established (tun fd=${tunFd!!.fd})")

            scope.launch { pumpLoop() }
        } catch (e: Exception) {
            Log.e(TAG, "startVpn failed", e)
            stopVpn()
        }
    }

    private suspend fun pumpLoop() {
        val fd = tunFd ?: return
        val input = java.io.FileInputStream(fd.fileDescriptor)
        val output = java.io.FileOutputStream(fd.fileDescriptor)
        val buffer = ByteArray(MAX_PACKET)
        try {
            while (running) {
                val n = input.read(buffer)
                if (n <= 0) break
                output.write(buffer, 0, n)
            }
        } catch (e: Exception) {
            Log.w(TAG, "pump ended: ${e.message}")
        } finally {
            input.close()
            output.close()
        }
    }

    private fun stopVpn() {
        running = false
        try { tunFd?.close() } catch (_: Exception) {}
        tunFd = null
        scope.launch { }
        Log.i(TAG, "Mesh VPN stopped")
    }

    override fun onDestroy() {
        stopVpn()
        scope.cancel()
        super.onDestroy()
    }
}
