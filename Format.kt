package com.chargeguard

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.math.abs

fun voltStr(mv: Int?) = if (mv == null) NA else "%.2f V".format(mv / 1000f)
fun curStr(ma: Int?) = if (ma == null) NA else "${abs(ma)} mA"

/** Label/value pairs for the readings a surface (charging screen, notification, widget) has chosen to show. */
fun readingPairs(r: Reading, s: Settings, temp: Boolean, volt: Boolean, cur: Boolean, pow: Boolean, time: Boolean, src: Boolean): List<Pair<String, String>> {
    val l = mutableListOf<Pair<String, String>>()
    if (temp) l += "Temperature" to tempStr(r.tempC, s.fahrenheit)
    if (volt) l += "Voltage" to voltStr(r.voltMv)
    if (cur) l += "Current" to curStr(r.currentMa)
    if (pow) l += "Charging power" to (if (r.charging) powerStr(r.powerW, s.milliwatts) else "Not charging")
    if (time) l += when {
        r.charging -> "Time to full" to (r.etaMs?.let { dur(it) } ?: NA)
        r.status == "Full" -> "Time to full" to "Fully charged"
        else -> "Time left" to (r.remainMs?.let { dur(it) } ?: NA)
    }
    if (src) l += "Source" to (r.source ?: if (r.plugged) NA else "Not connected")
    return l
}

fun readingLines(r: Reading, s: Settings, temp: Boolean, volt: Boolean, cur: Boolean, pow: Boolean, time: Boolean, src: Boolean) =
    readingPairs(r, s, temp, volt, cur, pow, time, src).map { "${it.first}: ${it.second}" }

/** For broadcast receivers and widgets, where a short blocking read of the settings file is acceptable. */
fun blockingSettings(c: Context): Settings = runBlocking(Dispatchers.IO) { c.applicationContext.settingsFlow().first() }
