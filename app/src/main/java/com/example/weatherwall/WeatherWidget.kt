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
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/** Kept so Core.kt can ask every placed widget to redraw from the saved forecast. */
object WeatherWidget {
    fun updateCached(c: Context) = BaseWidget.drawAll(c, Weather.cached(c))
}

private object WU {
    fun flags() = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    fun refresh(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 1, Intent(c, WeatherWidgetSmall::class.java).setAction(BaseWidget.ACTION_REFRESH), flags()
    )

    fun settings(c: Context): PendingIntent =
        PendingIntent.getActivity(c, 2, Intent(c, SettingsActivity::class.java), flags())

    fun deg(c: Context, x: Double): String {
        if (x.isNaN()) return "--"
        val f = Core.prefs(c).getString("unit", "c") == "f"
        return Math.round(if (f) x * 9 / 5 + 32 else x).toString() + "°"
    }

    fun wind(c: Context, kmh: Double): String {
        if (kmh.isNaN()) return "--"
        val ms = Core.prefs(c).getString("wunit", "kmh") == "ms"
        return if (ms) Math.round(kmh / 3.6).toString() + " م/ث" else Math.round(kmh).toString() + " كم/س"
    }

    fun clock(min: Int): String {
        val h = min / 60
        val m = min % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return String.format(Locale.US, "%02d:%02d", h12, m) + (if (h < 12) " ص" else " م")
    }

    fun uvLabel(uv: Double): String = when {
        uv.isNaN() -> "--"
        uv < 3 -> "منخفض"
        uv < 6 -> "متوسط"
        uv < 8 -> "مرتفع"
        uv < 11 -> "مرتفع جداً"
        else -> "شديد"
    }

    fun dayName(date: String, i: Int): String =
        if (i == 0) "اليوم" else try {
            LocalDate.parse(date).dayOfWeek.getDisplayName(TextStyle.FULL, Locale("ar"))
        } catch (e: Exception) { date }

    fun updated(c: Context): String {
        val t = Core.prefs(c).getLong("cache_time", 0L)
        return if (t > 0) SimpleDateFormat("HH:mm", Locale.US).format(Date(t)) + " · " + Weather.sourceName(c) else ""
    }
}

abstract class BaseWidget : AppWidgetProvider() {
    abstract val layoutId: Int
    abstract fun fill(c: Context, v: RemoteViews, f: Forecast?)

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

    fun draw(c: Context, m: AppWidgetManager, ids: IntArray, f: Forecast?) {
        if (ids.isEmpty()) return
        val v = RemoteViews(c.packageName, layoutId)
        v.setOnClickPendingIntent(
            R.id.w_root,
            PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), WU.flags())
        )
        fill(c, v, f)
        m.updateAppWidget(ids, v)
    }

    companion object {
        const val ACTION_REFRESH = "com.example.weatherwall.WIDGET_REFRESH"

        private val all: List<BaseWidget> by lazy {
            listOf(WeatherWidgetSmall(), WeatherWidgetWide(), WeatherWidgetDetail(), WeatherWidgetForecast())
        }

        fun drawAll(c: Context, f: Forecast?) {
            val m = AppWidgetManager.getInstance(c)
            for (w in all) {
                val ids = m.getAppWidgetIds(ComponentName(c, w.javaClass))
                if (ids.isNotEmpty()) w.draw(c, m, ids, f)
            }
        }

        fun refreshAsync(c: Context, pending: BroadcastReceiver.PendingResult) {
            Thread {
                try {
                    val f = try { Weather.load(c) } catch (e: Exception) { Weather.cached(c) }
                    drawAll(c, f)
                } finally {
                    pending.finish()
                }
            }.start()
        }
    }
}

/** 2x2: temperature, clock and date. */
class WeatherWidgetSmall : BaseWidget() {
    override val layoutId = R.layout.widget_small
    override fun fill(c: Context, v: RemoteViews, f: Forecast?) {
        v.setOnClickPendingIntent(R.id.w_refresh, WU.refresh(c))
        v.setTextViewText(R.id.w_city, "📍 " + Core.city(c))
        if (f == null) {
            v.setTextViewText(R.id.w_emoji, "🌡️")
            v.setTextViewText(R.id.w_temp, "--")
            v.setTextViewText(R.id.w_desc, "اضغط ↻")
        } else {
            v.setTextViewText(R.id.w_emoji, Weather.emoji(f.code, f.isDay, f.precip))
            v.setTextViewText(R.id.w_temp, WU.deg(c, f.temp))
            v.setTextViewText(R.id.w_desc, Weather.label(f.code, f.isDay, f.precip))
        }
    }
}

/** 4x1: clock and date on one side, weather on the other. */
class WeatherWidgetWide : BaseWidget() {
    override val layoutId = R.layout.widget_wide
    override fun fill(c: Context, v: RemoteViews, f: Forecast?) {
        v.setOnClickPendingIntent(R.id.w_refresh, WU.refresh(c))
        v.setTextViewText(R.id.w_city, "📍 " + Core.city(c))
        if (f == null) {
            v.setTextViewText(R.id.w_emoji, "🌡️")
            v.setTextViewText(R.id.w_temp, "--")
        } else {
            v.setTextViewText(R.id.w_emoji, Weather.emoji(f.code, f.isDay, f.precip))
            v.setTextViewText(R.id.w_temp, WU.deg(c, f.temp))
        }
    }
}

/** 4x2: everything at a glance. */
class WeatherWidgetDetail : BaseWidget() {
    override val layoutId = R.layout.widget_detail
    override fun fill(c: Context, v: RemoteViews, f: Forecast?) {
        v.setOnClickPendingIntent(R.id.w_refresh, WU.refresh(c))
        v.setOnClickPendingIntent(R.id.w_settings, WU.settings(c))
        v.setTextViewText(R.id.w_city, "📍 " + Core.city(c))
        val p = Core.prefs(c)
        val sr = p.getInt("sunrise", -1)
        val ss = p.getInt("sunset", -1)
        v.setTextViewText(R.id.w_sunrise, "🌅 " + (if (sr >= 0) WU.clock(sr) else "--"))
        v.setTextViewText(R.id.w_sunset, "🌇 " + (if (ss >= 0) WU.clock(ss) else "--"))
        val ex = Weather.extra(c)
        val rain = ex?.rain ?: -1
        v.setTextViewText(R.id.w_rain, "☔ " + (if (rain >= 0) "$rain%" else "--"))
        val uv = ex?.uv ?: Double.NaN
        v.setTextViewText(
            R.id.w_uv,
            "☀️ UV " + (if (uv.isNaN()) "--" else Math.round(uv).toString() + " (" + WU.uvLabel(uv) + ")")
        )
        if (f == null) {
            v.setTextViewText(R.id.w_emoji, "🌡️")
            v.setTextViewText(R.id.w_temp, "--")
            v.setTextViewText(R.id.w_desc, "اضغط ↻ لتحميل الطقس")
            v.setTextViewText(R.id.w_range, "")
            v.setTextViewText(R.id.w_wind, "💨 --")
            v.setTextViewText(R.id.w_hum, "💧 --")
        } else {
            v.setTextViewText(R.id.w_emoji, Weather.emoji(f.code, f.isDay, f.precip))
            v.setTextViewText(R.id.w_temp, WU.deg(c, f.temp))
            v.setTextViewText(R.id.w_desc, Weather.label(f.code, f.isDay, f.precip))
            val d = f.days.firstOrNull()
            v.setTextViewText(R.id.w_range, if (d != null) "↑ " + WU.deg(c, d.max) + "  ↓ " + WU.deg(c, d.min) else "")
            v.setTextViewText(R.id.w_wind, "💨 " + WU.wind(c, f.wind))
            v.setTextViewText(R.id.w_hum, "💧 " + f.humidity + "%")
        }
    }
}

/** 4x4: current weather, next hours and next days. */
class WeatherWidgetForecast : BaseWidget() {
    override val layoutId = R.layout.widget_forecast

    private val hT = intArrayOf(R.id.h0_t, R.id.h1_t, R.id.h2_t, R.id.h3_t, R.id.h4_t)
    private val hE = intArrayOf(R.id.h0_e, R.id.h1_e, R.id.h2_e, R.id.h3_e, R.id.h4_e)
    private val hV = intArrayOf(R.id.h0_v, R.id.h1_v, R.id.h2_v, R.id.h3_v, R.id.h4_v)
    private val dN = intArrayOf(R.id.d0_n, R.id.d1_n, R.id.d2_n, R.id.d3_n)
    private val dE = intArrayOf(R.id.d0_e, R.id.d1_e, R.id.d2_e, R.id.d3_e)
    private val dV = intArrayOf(R.id.d0_v, R.id.d1_v, R.id.d2_v, R.id.d3_v)

    override fun fill(c: Context, v: RemoteViews, f: Forecast?) {
        v.setOnClickPendingIntent(R.id.w_refresh, WU.refresh(c))
        v.setTextViewText(R.id.w_city, "📍 " + Core.city(c))
        if (f == null) {
            v.setTextViewText(R.id.w_emoji, "🌡️")
            v.setTextViewText(R.id.w_temp, "--")
            v.setTextViewText(R.id.w_desc, "اضغط ↻ لتحميل الطقس")
            v.setTextViewText(R.id.w_range, "")
            for (i in hT.indices) { v.setTextViewText(hT[i], ""); v.setTextViewText(hE[i], ""); v.setTextViewText(hV[i], "") }
            for (i in dN.indices) { v.setTextViewText(dN[i], ""); v.setTextViewText(dE[i], ""); v.setTextViewText(dV[i], "") }
            return
        }
        v.setTextViewText(R.id.w_emoji, Weather.emoji(f.code, f.isDay, f.precip))
        v.setTextViewText(R.id.w_temp, WU.deg(c, f.temp))
        v.setTextViewText(R.id.w_desc, Weather.label(f.code, f.isDay, f.precip))
        val d0 = f.days.firstOrNull()
        v.setTextViewText(R.id.w_range, if (d0 != null) "↑ " + WU.deg(c, d0.max) + "  ↓ " + WU.deg(c, d0.min) else "")
        for (i in hT.indices) {
            val h = f.hours.getOrNull(i)
            v.setTextViewText(hT[i], if (h == null) "" else if (i == 0) "الآن" else h.time.substring(11, 16))
            v.setTextViewText(hE[i], if (h == null) "" else Weather.emoji(h.code, h.day))
            v.setTextViewText(hV[i], if (h == null) "" else WU.deg(c, h.temp))
        }
        for (i in dN.indices) {
            val d = f.days.getOrNull(i)
            v.setTextViewText(dN[i], if (d == null) "" else WU.dayName(d.date, i))
            v.setTextViewText(dE[i], if (d == null) "" else Weather.emoji(d.code))
            v.setTextViewText(dV[i], if (d == null) "" else WU.deg(c, d.max) + " / " + WU.deg(c, d.min))
        }
    }
}
