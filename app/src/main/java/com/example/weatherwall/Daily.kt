package com.example.weatherwall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** Morning summary, and the dust / air quality warning. */
object Daily {
    class Air(val aqi: Int, val pm10: Int, val dust: Int) {
        val bad get() = aqi >= 151 || pm10 >= 150 || dust >= 150
        fun label() = when {
            bad -> "غير صحي"
            aqi > 100 -> "مؤذي للحساسين"
            aqi > 50 -> "متوسط"
            else -> "جيد"
        }
        fun text() = "جودة الهواء: ${label()} (AQI $aqi) · غبار $dust · PM10 $pm10"
    }

    fun morningOn(c: Context) = Core.prefs(c).getBoolean("morning_on", false)
    fun dustOn(c: Context) = Core.prefs(c).getBoolean("dust_alert", false)
    fun morningHour(c: Context) = Core.prefs(c).getInt("morning_hour", 7)

    fun set(c: Context, key: String, on: Boolean) {
        Core.prefs(c).edit().putBoolean(key, on).apply()
        val wm = WorkManager.getInstance(c)
        if (morningOn(c) || dustOn(c) || Sky.eventsOn(c) || Sky.issOn(c)) {
            val req = PeriodicWorkRequestBuilder<DailyWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm.cancelUniqueWork("daily")
        }
    }

    private fun get(u: String): JSONObject {
        val con = URL(u).openConnection() as HttpURLConnection
        con.connectTimeout = 15000
        con.readTimeout = 15000
        return JSONObject(con.inputStream.bufferedReader().use { it.readText() })
    }

    private fun place(c: Context): String {
        val p = Core.prefs(c)
        return "latitude=${p.getFloat("lat", Core.DEF_LAT)}&longitude=${p.getFloat("lon", Core.DEF_LON)}&timezone=auto"
    }

    /** The worst values of the current and the next few hours, so the warning comes before the dust does. */
    fun air(c: Context): Air {
        val h = get(
            "https://air-quality-api.open-meteo.com/v1/air-quality?${place(c)}" +
                "&hourly=us_aqi,pm10,dust&forecast_hours=4"
        ).getJSONObject("hourly")
        fun top(k: String): Int {
            val a = h.getJSONArray(k)
            var m = 0.0
            for (i in 0 until a.length()) m = maxOf(m, a.optDouble(i, 0.0))
            return m.toInt()
        }
        return Air(top("us_aqi"), top("pm10"), top("dust"))
    }

    fun send(c: Context, id: Int, title: String, text: String) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("daily", "الصبح والغبار", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        nm.notify(id, Notification.Builder(c, "daily")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }

    private fun morning(c: Context) {
        val p = Core.prefs(c)
        val cal = Calendar.getInstance()
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val today = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
        // within three hours of the chosen time, once a day
        if (h < morningHour(c) || h >= morningHour(c) + 3 || p.getString("morning_day", "") == today) return
        val d = get(
            "https://api.open-meteo.com/v1/forecast?${place(c)}&forecast_days=1" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
        ).getJSONObject("daily")
        val f = p.getString("unit", "c") == "f"
        fun deg(k: String): Int {
            val v = d.getJSONArray(k).getDouble(0)
            return Math.round(if (f) v * 9 / 5 + 32 else v).toInt()
        }
        val rain = d.getJSONArray("precipitation_probability_max").optInt(0)
        var text = Weather.label(d.getJSONArray("weather_code").getInt(0)) +
            " · العظمى ${deg("temperature_2m_max")}° والصغرى ${deg("temperature_2m_min")}°"
        if (rain >= 40) text += " · احتمال المطر $rain%، أخذ مظلة ☂️"
        try { text += "\n" + air(c).text() } catch (e: Throwable) {}
        send(c, 4102, "☀️ صباح الخير · ${Core.city(c)}", text)
        p.edit().putString("morning_day", today).apply()
    }

    private fun dust(c: Context) {
        val p = Core.prefs(c)
        val now = System.currentTimeMillis()
        // at most one warning every six hours
        if (now - p.getLong("dust_sent", 0L) < 6 * 3600000L) return
        val a = air(c)
        if (!a.bad) return
        send(c, 4103, "🌫️ تنبيه غبار وهواء ملوث", a.text() + "\nسد الشبابيك والبس كمامة إذا طلعت.")
        p.edit().putLong("dust_sent", now).apply()
    }

    fun check(c: Context) {
        if (!Alerts.canNotify(c) || Alerts.inQuiet(c)) return
        if (dustOn(c)) dust(c)
        if (morningOn(c)) morning(c)
        Sky.check(c)
    }
}

class DailyWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result = try {
        Daily.check(applicationContext)
        Result.success()
    } catch (e: Throwable) {
        Result.retry()
    }
}
