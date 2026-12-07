package com.chargeguard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val CH_STATUS = "charge_status"
private const val CH_DISPLAY = "charge_display"
private const val ID_STATUS = 1
private const val ID_DISPLAY = 2

fun setService(c: Context, on: Boolean) {
    val i = Intent(c, ChargeService::class.java)
    try { if (on) ContextCompat.startForegroundService(c, i) else c.stopService(i) } catch (e: Exception) { }
}

/**
 * Foreground service: the only way Android lets an app hear "charger connected" and keep a live notification.
 * It registers receivers at runtime (manifest registration of these broadcasts is not allowed), updates the
 * notification and widgets, records history, and launches the charging display.
 */
class ChargeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var s = Settings()
    private var started = false
    private var lastNotif = 0L
    private var lastWidget = 0L
    private lateinit var nm: NotificationManager

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> { if (s.autoDisplay) launchDisplay(); scope.launch { refresh(true) } }
                Intent.ACTION_POWER_DISCONNECTED -> { nm.cancel(ID_DISPLAY); scope.launch { refresh(true) } }
                else -> scope.launch { refresh(false) }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_STATUS, "Charging status", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(CH_DISPLAY, "Charging display", NotificationManager.IMPORTANCE_HIGH))
        val n = buildNotif(readBattery(this))
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID_STATUS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID_STATUS, n)
        if (!started) {
            started = true
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED); addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED)
            scope.launch { settingsFlow().collect { s = it; refresh(true) } }
            // current_now changes without a broadcast, so poll while charging only.
            scope.launch {
                while (isActive) {
                    delay(maxOf(2, s.refreshSec) * 1000L)
                    if (readBattery(this@ChargeService).charging) refresh(false)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (started) try { unregisterReceiver(rx) } catch (e: Exception) { }
        scope.cancel()
        super.onDestroy()
    }

    private fun refresh(force: Boolean) {
        val r = readBattery(this)
        History.sample(this, r)
        val now = SystemClock.elapsedRealtime()
        if (force || now - lastNotif > 4000) { lastNotif = now; nm.notify(ID_STATUS, buildNotif(r)) }
        if (force || now - lastWidget > 30000) { lastWidget = now; BatteryWidget.updateAll(this, r) }
    }

    private fun buildNotif(r: Reading): Notification {
        val lines = readingLines(r, s, s.notifTemp, s.notifVolt, false, s.notifPower, s.notifEta, false)
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, CH_STATUS)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("${r.percent}% · ${r.status}")
            .setContentText(if (lines.isEmpty()) "ChargeGuard is monitoring your battery" else lines.joinToString(" · "))
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(pi)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (lines.isNotEmpty()) b.setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n")))
        return b.build()
    }

    /** Overlay permission lets Android start the activity directly; otherwise use a full-screen-intent notification. */
    private fun launchDisplay() {
        val i = Intent(this, ChargeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("auto", true)
        if (android.provider.Settings.canDrawOverlays(this)) {
            try { startActivity(i); return } catch (e: Exception) { }
        }
        val pi = PendingIntent.getActivity(this, 1, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(this, CH_DISPLAY)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Charging").setContentText("Tap to open the ChargeGuard charging display")
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(pi).setFullScreenIntent(pi, true)
            .setAutoCancel(true).setTimeoutAfter(60_000).build()
        nm.notify(ID_DISPLAY, n)
    }
}
