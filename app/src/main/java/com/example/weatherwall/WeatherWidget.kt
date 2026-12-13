package com.example.weatherwall

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Home-screen weather widget. Tap it to open the app, tap ↻ to refresh. */
class WeatherWidget : AppWidgetProvider() {

    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        draw(c, m, ids, Weather.cached(c))
        refreshAsync(c, goAsync())
    }

    override fun onReceive(c: Context, i: Intent) {
        if (i.action == ACTION_REFRESH) {
            refreshAsync(c, goAsync())
            return
        }
        super.onReceive(c, i)
    }

    companion object {
        const val ACTION_REFRESH = "com.example.weatherwall.WIDGET_REFRESH"

        private fun ids(c: Context): IntArray =
            AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, WeatherWidget::class.java))

        /** Redraws every placed widget from the saved forecast (cheap, no network). */
        fun updateCached(c: Context) {
            val ids = ids(c)
            if (ids.isNotEmpty()) draw(c, AppWidgetManager.getInstance(c), ids, Weather.cached(c))
        }

        private fun refreshAsync(c: Context, pending: BroadcastReceiver.PendingResult) {
            Thread {
                try {
                    val f = try { Weather.load(c) } catch (e: Exception) { Weather.cached(c) }
                    val ids = ids(c)
                    if (ids.isNotEmpty()) draw(c, AppWidgetManager.getInstance(c), ids, f)
                } finally {
                    pending.finish()
                }
            }.start()
        }

        private fun deg(c: Context, x: Double): String {
            if (x.isNaN()) return "--"
            val f = Core.prefs(c).getString("unit", "c") == "f"
            return Math.round(if (f) x * 9 / 5 + 32 else x).toString() + "°"
        }

        private fun draw(c: Context, m: AppWidgetManager, ids: IntArray, f: Forecast?) {
            if (ids.isEmpty()) return
            val v = RemoteViews(c.packageName, R.layout.widget_weather)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            v.setOnClickPendingIntent(
                R.id.w_root,
                PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), flags)
            )
            v.setOnClickPendingIntent(
                R.id.w_refresh,
                PendingIntent.getBroadcast(
                    c, 1, Intent(c, WeatherWidget::class.java).setAction(ACTION_REFRESH), flags
                )
            )
            v.setTextViewText(R.id.w_city, "📍 " + Core.city(c))
            if (f == null) {
                v.setTextViewText(R.id.w_emoji, "🌡️")
                v.setTextViewText(R.id.w_temp, "--")
                v.setTextViewText(R.id.w_desc, "اضغط ↻ لتحميل الطقس")
                v.setTextViewText(R.id.w_range, "")
                v.setTextViewText(R.id.w_time, "")
            } else {
                v.setTextViewText(R.id.w_emoji, Weather.emoji(f.code, f.isDay))
                v.setTextViewText(R.id.w_temp, deg(c, f.temp))
                v.setTextViewText(R.id.w_desc, Weather.label(f.code, f.isDay))
                val d = f.days.firstOrNull()
                v.setTextViewText(R.id.w_range, if (d != null) "↑ " + deg(c, d.max) + "  ↓ " + deg(c, d.min) else "")
                val t = Core.prefs(c).getLong("cache_time", 0L)
                v.setTextViewText(
                    R.id.w_time,
                    if (t > 0) SimpleDateFormat("HH:mm", Locale.US).format(Date(t)) + " · " + Weather.sourceName(c) else ""
                )
            }
            m.updateAppWidget(ids, v)
        }
    }
}
