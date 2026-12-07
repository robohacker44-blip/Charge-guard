package com.chargeguard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Restarts the background service after a reboot or app update, if the user had turned it on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = c.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { if (app.settingsFlow().first().bgService) setService(app, true) } finally { pending.finish() }
        }
    }
}
