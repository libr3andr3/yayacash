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

/**
 * MeshVpnService — the phone joins the yaya mesh as a first-class peer.
 *
 * Android's VpnService API creates a tun interface WITHOUT root. Traffic we
 * route here goes to the yaya rendezvous (VPS hub / node), which can then
 * P2P-punch to other nodes and agents. This is the transport layer of the
 * "AI agent on Android" moat: the phone is a node in the mesh, not a client.
 *
 * v1: establish the tun + protect the tunnel socket. The full WireGuard-style
 * handshake/punch lives on the node (verypowerful stack); this service is the
 * device side that plugs into it.
 */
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
            // Reserve a private subnet for the mesh.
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

            // Pump packets between the tun and the mesh socket. v1: read loop
            // that keeps the fd alive; the transport hookup goes in next.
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
                // v1: echo back so the tun stays alive; wire to mesh socket next.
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
