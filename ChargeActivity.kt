package com.chargeguard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * The full-screen charging display. It can show over the lock screen (without unlocking the phone) and,
 * when started automatically, closes itself when the charger is unplugged.
 */
class ChargeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s0 = runBlocking(Dispatchers.IO) { applicationContext.settingsFlow().first() }
        if (s0.showOverLock) setShowWhenLocked(true)
        if (s0.wakeScreen) setTurnScreenOn(true)
        enableEdgeToEdge()
        val auto = intent.getBooleanExtra("auto", false)
        setContent {
            val ctx = LocalContext.current.applicationContext
            val s by remember { ctx.settingsFlow() }.collectAsStateWithLifecycle(s0)
            val r by remember(s.refreshSec) { batteryFlow(ctx, s.refreshSec * 1000L) }.collectAsStateWithLifecycle(null)
            LaunchedEffect(r?.plugged) { if (auto && r?.plugged == false) finish() }
            CGTheme(Color(s.accent)) { ChargeScreen(r, s) { finish() } }
        }
    }
}
