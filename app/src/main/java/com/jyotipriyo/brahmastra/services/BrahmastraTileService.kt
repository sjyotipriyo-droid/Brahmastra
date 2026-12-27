package com.jyotipriyo.brahmastra.services

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class BrahmastraTileService : TileService() {

    companion object {
        fun requestTileUpdate(context: Context) {
            try {
                requestListeningState(
                    context,
                    ComponentName(context, BrahmastraTileService::class.java)
                )
            } catch (_: Exception) {}
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val prefs = getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE)
        val current = prefs.getString("active_working_mode", "Normal") ?: "Normal"
        val modes = ModeRepository.getModes(this)
        if (modes.isEmpty()) return

        val idx = modes.indexOfFirst { it.name.equals(current, ignoreCase = true) }
        val next = modes[(idx + 1) % modes.size]
        ModeAutomationHelper.applyMode(this, next.name)
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val prefs = getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE)
        val current = prefs.getString("active_working_mode", "Normal") ?: "Normal"
        val expireAt = prefs.getLong("mode_expire_at", 0L)
        val minsLeft = ((expireAt - System.currentTimeMillis()) / 60_000L).toInt()

        tile.label = current
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (!current.equals("Normal", ignoreCase = true) && minsLeft > 0) {
                "Auto-off ${minsLeft}m"
            } else {
                "Brahmastra"
            }
        }
        tile.state = if (current.equals("Normal", ignoreCase = true)) {
            Tile.STATE_INACTIVE
        } else {
            Tile.STATE_ACTIVE
        }
        tile.updateTile()
    }
}
