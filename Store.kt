package com.chargeguard

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

val Context.ds by preferencesDataStore("settings")

val K_F = booleanPreferencesKey("f"); val K_MW = booleanPreferencesKey("mw"); val K_PS = booleanPreferencesKey("ps")
val K_AC = longPreferencesKey("ac"); val K_RF = intPreferencesKey("rf"); val K_CA = booleanPreferencesKey("ca")
val K_BG = intPreferencesKey("bg"); val K_ST = booleanPreferencesKey("st"); val K_SP = booleanPreferencesKey("sp")
val K_SE = booleanPreferencesKey("se"); val K_AU = booleanPreferencesKey("au")
// Added in v1.1
val K_SVC = booleanPreferencesKey("svc"); val K_AD = booleanPreferencesKey("ad"); val K_SL = booleanPreferencesKey("sl")
val K_WK = booleanPreferencesKey("wk"); val K_KA = booleanPreferencesKey("ka"); val K_SV = booleanPreferencesKey("sv")
val K_SC = booleanPreferencesKey("sc"); val K_SO = booleanPreferencesKey("so"); val K_AS = intPreferencesKey("as")
val K_NT = booleanPreferencesKey("nt"); val K_NV = booleanPreferencesKey("nv"); val K_NP = booleanPreferencesKey("np")
val K_NE = booleanPreferencesKey("ne")

data class Settings(
    val fahrenheit: Boolean = false, val milliwatts: Boolean = false, val percentSign: Boolean = true,
    val accent: Long = 0xFFDC143C, val refreshSec: Int = 5, val chargeAnim: Boolean = true,
    val chargeBg: Int = 0, val showTemp: Boolean = true, val showPower: Boolean = true,
    val showEta: Boolean = true, val autoCharge: Boolean = false,
    // Background service, automatic display and extra charging-screen / notification options
    val bgService: Boolean = false, val autoDisplay: Boolean = false, val showOverLock: Boolean = true,
    val wakeScreen: Boolean = true, val keepAwake: Boolean = false, val showVolt: Boolean = true,
    val showCurrent: Boolean = true, val showSource: Boolean = true, val animStyle: Int = 0,
    val notifTemp: Boolean = true, val notifVolt: Boolean = false, val notifPower: Boolean = true,
    val notifEta: Boolean = true
)

fun Context.settingsFlow(): Flow<Settings> = ds.data.map { p ->
    Settings(
        fahrenheit = p[K_F] ?: false, milliwatts = p[K_MW] ?: false, percentSign = p[K_PS] ?: true,
        accent = p[K_AC] ?: 0xFFDC143C, refreshSec = p[K_RF] ?: 5, chargeAnim = p[K_CA] ?: true,
        chargeBg = p[K_BG] ?: 0, showTemp = p[K_ST] ?: true, showPower = p[K_SP] ?: true,
        showEta = p[K_SE] ?: true, autoCharge = p[K_AU] ?: false,
        bgService = p[K_SVC] ?: false, autoDisplay = p[K_AD] ?: false, showOverLock = p[K_SL] ?: true,
        wakeScreen = p[K_WK] ?: true, keepAwake = p[K_KA] ?: false, showVolt = p[K_SV] ?: true,
        showCurrent = p[K_SC] ?: true, showSource = p[K_SO] ?: true, animStyle = p[K_AS] ?: 0,
        notifTemp = p[K_NT] ?: true, notifVolt = p[K_NV] ?: false, notifPower = p[K_NP] ?: true,
        notifEta = p[K_NE] ?: true)
}

data class Session(
    val start: Long, var end: Long, val startPct: Int, var endPct: Int,
    val startTemp: Float?, var endTemp: Float?, var maxTemp: Float?, var minTemp: Float?,
    var pSum: Double, var pN: Int, var pMax: Float, var active: Boolean
)

private fun toJson(x: Session): JSONObject {
    val o = JSONObject()
    o.put("s", x.start); o.put("e", x.end); o.put("sp", x.startPct); o.put("ep", x.endPct)
    x.startTemp?.let { o.put("st", it.toDouble()) }; x.endTemp?.let { o.put("et", it.toDouble()) }
    x.maxTemp?.let { o.put("mx", it.toDouble()) }; x.minTemp?.let { o.put("mn", it.toDouble()) }
    o.put("ps", x.pSum); o.put("pn", x.pN); o.put("pm", x.pMax.toDouble()); o.put("a", x.active)
    return o
}
private fun JSONObject.ft(k: String): Float? = if (has(k)) getDouble(k).toFloat() else null
private fun fromJson(o: JSONObject) = Session(o.getLong("s"), o.getLong("e"), o.getInt("sp"), o.getInt("ep"),
    o.ft("st"), o.ft("et"), o.ft("mx"), o.ft("mn"), o.getDouble("ps"), o.getInt("pn"), o.getDouble("pm").toFloat(), o.getBoolean("a"))

/** Charging sessions stored in filesDir/history.json (survives app close and reboot). */
object History {
    private val lock = Any()
    private var cache: MutableList<Session>? = null
    private fun file(c: Context) = File(c.filesDir, "history.json")

    private fun items(c: Context): MutableList<Session> {
        cache?.let { return it }
        val l: MutableList<Session> = try {
            val a = JSONArray(file(c).readText())
            MutableList(a.length()) { fromJson(a.getJSONObject(it)) }
        } catch (e: Exception) { mutableListOf() }
        cache = l
        return l
    }

    private fun save(c: Context, l: List<Session>) {
        val a = JSONArray()
        l.takeLast(300).forEach { a.put(toJson(it)) }
        val t = File(c.filesDir, "history.tmp")
        t.writeText(a.toString()); t.renameTo(file(c))
    }

    fun load(c: Context): List<Session> = synchronized(lock) { items(c).map { it.copy() } }
    fun clear(c: Context) { synchronized(lock) { cache = mutableListOf(); file(c).delete() } }

    fun sample(c: Context, r: Reading) {
        synchronized(lock) {
            val l = items(c)
            val last = l.lastOrNull()
            if (r.charging) {
                val s: Session = if (last != null && last.active && r.time - last.end < 60 * 60_000L) last else {
                    if (last != null && last.active) last.active = false
                    Session(r.time, r.time, r.percent, r.percent, r.tempC, r.tempC, r.tempC, r.tempC, 0.0, 0, 0f, true).also { l.add(it) }
                }
                s.end = r.time; s.endPct = r.percent; s.endTemp = r.tempC ?: s.endTemp
                r.tempC?.let { s.maxTemp = maxOf(s.maxTemp ?: it, it); s.minTemp = minOf(s.minTemp ?: it, it) }
                r.powerW?.let { s.pSum += it; s.pN++; s.pMax = maxOf(s.pMax, it) }
            } else if (last != null && last.active) {
                // Close the session. If we haven't seen it recently, keep the last values we did record.
                if (r.time - last.end < 20 * 60_000L) { last.end = r.time; last.endPct = r.percent; last.endTemp = r.tempC ?: last.endTemp }
                last.active = false
            } else return@synchronized
            save(c, l)
        }
    }
}
