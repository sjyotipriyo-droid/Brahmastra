package com.jyotipriyo.brahmastra.services

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor

class LocalFirewallVpnService : VpnService() {
    private var vpnInterface: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP_VPN") {
            vpnInterface?.close()
            vpnInterface = null
            stopSelf()
            return START_NOT_STICKY
        }

        if (vpnInterface == null) {
            val builder = Builder()
                .setSession("Brahmastra Offline Firewall")
                .addAddress("10.0.0.2", 32)
                .addRoute("0.0.0.0", 0)
            vpnInterface = builder.establish()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        vpnInterface?.close()
        vpnInterface = null
        super.onDestroy()
    }
}
