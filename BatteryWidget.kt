package com.chargeguard

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

data class WidgetCfg(
    val temp: Boolean = true, val volt: Boolean = false, val cur: Boolean = false,
    val pow: Boolean = true, val time: Boolean = true, val src: Boolean = false,
    val accent: Long = 0xFFDC143C
)

/** Per-widget choices, stored in SharedPreferences so the widget can read them instantly. */
object WidgetPrefs {
    private fun sp(c: Context) = c.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    fun get(c: Context, id: Int): WidgetCfg {
        val p = sp(c)
        return WidgetCfg(p.getBoolean("${id}t", true), p.getBoolean("${id}v", false), p.getBoolean("${id}c", false),
            p.getBoolean("${id}p", true), p.getBoolean("${id}m", true), p.getBoolean("${id}s", false), p.getLong("${id}a", 0xFFDC143C))
    }
    fun put(c: Context, id: Int, w: WidgetCfg) {
        sp(c).edit().putBoolean("${id}t", w.temp).putBoolean("${id}v", w.volt).putBoolean("${id}c", w.cur)
            .putBoolean("${id}p", w.pow).putBoolean("${id}m", w.time).putBoolean("${id}s", w.src).putLong("${id}a", w.accent).apply()
    }
    fun remove(c: Context, ids: IntArray) {
        val e = sp(c).edit()
        ids.forEach { id -> listOf("t", "v", "c", "p", "m", "s", "a").forEach { e.remove("$id$it") } }
        e.apply()
    }
}

/** Home-screen widget. Android widgets cannot run on the lock screen; they live on the home screen. */
class BatteryWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val r = readBattery(c); val s = blockingSettings(c)
        ids.forEach { m.updateAppWidget(it, build(c, it, r, s)) }
    }

    override fun onDeleted(c: Context, ids: IntArray) { WidgetPrefs.remove(c, ids) }

    companion object {
        fun updateAll(c: Context, r: Reading = readBattery(c)) {
            val m = AppWidgetManager.getInstance(c)
            val ids = m.getAppWidgetIds(ComponentName(c, BatteryWidget::class.java))
            if (ids.isEmpty()) return
            val s = blockingSettings(c)
            ids.forEach { m.updateAppWidget(it, build(c, it, r, s)) }
        }

        private fun build(c: Context, id: Int, r: Reading, s: Settings): RemoteViews {
            val cfg = WidgetPrefs.get(c, id)
            val v = RemoteViews(c.packageName, R.layout.widget_battery)
            v.setTextViewText(R.id.w_pct, "${r.percent}%")
            v.setTextColor(R.id.w_pct, cfg.accent.toInt())
            v.setTextViewText(R.id.w_status, r.status + (r.source?.let { " · $it" } ?: ""))
            val lines = readingLines(r, s, cfg.temp, cfg.volt, cfg.cur, cfg.pow, cfg.time, false)
            listOf(R.id.w_l1, R.id.w_l2, R.id.w_l3, R.id.w_l4, R.id.w_l5, R.id.w_l6).forEachIndexed { i, vid ->
                if (i < lines.size) { v.setTextViewText(vid, lines[i]); v.setViewVisibility(vid, View.VISIBLE) }
                else v.setViewVisibility(vid, View.GONE)
            }
            v.setOnClickPendingIntent(R.id.w_root,
                PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            return v
        }
    }
}
