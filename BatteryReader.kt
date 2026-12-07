package com.chargeguard

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlin.math.abs

/** One real snapshot of the battery. Any value the device doesn't report is null. */
data class Reading(
    val time: Long, val percent: Int, val charging: Boolean, val plugged: Boolean, val status: String,
    val tempC: Float?, val voltMv: Int?, val currentMa: Int?, val powerW: Float?,
    val source: String?, val health: String?, val cycles: Int?,
    val etaMs: Long?, val remainMs: Long?
)

fun readBattery(c: Context): Reading {
    val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val bm = c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val sc = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val pct = if (lvl >= 0 && sc > 0) lvl * 100 / sc else bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val plugged = i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    val charging = st == BatteryManager.BATTERY_STATUS_CHARGING
    val status = when (st) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
        BatteryManager.BATTERY_STATUS_FULL -> "Full"
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
        else -> "Not available"
    }
    val tempC = i?.takeIf { it.hasExtra(BatteryManager.EXTRA_TEMPERATURE) }
        ?.let { it.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f }
    val volt = i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)?.takeIf { it > 0 }
    // CURRENT_NOW is in microamps on most devices, milliamps on a few; values this large can only be microamps.
    val raw = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
    val ma = if (raw == Int.MIN_VALUE || (raw == 0 && charging)) null else if (abs(raw) >= 20000) raw / 1000 else raw
    val power = if (charging && volt != null && ma != null) volt / 1000f * abs(ma) / 1000f else null
    val counter = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) // microamp-hours
    // Prefer the system's own estimate; otherwise derive one from the charge counter and current (an approximation).
    val sysEta = if (charging) bm.computeChargeTimeRemaining().takeIf { it > 0 } else null
    val eta = sysEta ?: if (charging && counter > 0 && ma != null && ma != 0 && pct in 1..99) {
        val fullUah = counter * 100f / pct
        ((fullUah - counter) / 1000f / abs(ma) * 3_600_000f).toLong().takeIf { it > 0 }
    } else null
    val remain = if (!charging && st == BatteryManager.BATTERY_STATUS_DISCHARGING && counter > 0 && ma != null && ma != 0)
        (counter / 1000f / abs(ma) * 3_600_000f).toLong() else null
    val health = when (i?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheated"
        BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
        BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
        else -> null
    }
    val source = when {
        plugged and BatteryManager.BATTERY_PLUGGED_AC != 0 -> "AC"
        plugged and BatteryManager.BATTERY_PLUGGED_USB != 0 -> "USB"
        plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0 -> "Wireless"
        plugged and 8 != 0 -> "Dock"
        else -> null
    }
    val cycles = i?.getIntExtra("android.os.extra.CYCLE_COUNT", -1)?.takeIf { it > 0 }
    return Reading(System.currentTimeMillis(), pct, charging, plugged != 0, status, tempC, volt, ma, power, source, health, cycles, eta, remain)
}
