package com.jyotipriyo.brahmastra.services

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ModeExpireReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        ModeAutomationHelper.applyMode(context, "Normal")
    }
}
