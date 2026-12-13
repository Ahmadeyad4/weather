package com.example.weatherwall

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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
import java.util.concurrent.TimeUnit

/** "Rain soon" notification: checks the next hours about every 15 minutes and warns once per rain spell. */
object Alerts {
    private const val CH = "rain_alert"

    fun isOn(c: Context) = Core.prefs(c).getBoolean("alert", false)

    fun quietOn(c: Context) = Core.prefs(c).getBoolean("quiet_on", false)
    fun quietFrom(c: Context) = Core.prefs(c).getInt("quiet_from", 23)
    fun quietTo(c: Context) = Core.prefs(c).getInt("quiet_to", 7)

    /** True during the "quiet hours" chosen in the settings (no notifications then). */
    fun inQuiet(c: Context): Boolean {
        if (!quietOn(c)) return false
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val a = quietFrom(c)
        val b = quietTo(c)
        return if (a <= b) h in a until b else (h >= a || h < b)
    }

    fun setOn(c: Context, on: Boolean) {
        Core.prefs(c).edit().putBoolean("alert", on).putString("alert_key", "").apply()
        val wm = WorkManager.getInstance(c)
        if (on) {
            val req = PeriodicWorkRequestBuilder<RainAlertWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork("rainalert", ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm.cancelUniqueWork("rainalert")
        }
    }

    fun canNotify(c: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun isRain(code: Int) = code in 51..67 || code in 80..82 || code in 95..99

    fun notifyRain(c: Context, hours: Int, level: Float, city: String, name: String = "") {
        if (!canNotify(c)) return
        val whenTxt = when (hours) {
            1 -> "خلال ساعة"
            2 -> "خلال ساعتين"
            else -> "خلال $hours ساعات"
        }
        val what = if (name.isNotEmpty()) name else Fx.levelName(level)
        val text = "متوقع " + what + " " + whenTxt + " في " + city
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "تنبيه المطر", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            c, 0,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(c, CH)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("🌧️ مطر قريب")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(4101, n)
    }

    /** Looks at the next hours. Returns true when a new "rain soon" notification was sent. */
    fun check(c: Context): Boolean {
        if (inQuiet(c)) return false
        val p = Core.prefs(c)
        val lat = p.getFloat("lat", Core.DEF_LAT)
        val lon = p.getFloat("lon", Core.DEF_LON)
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=weather_code" +
                "&hourly=precipitation,precipitation_probability,weather_code&forecast_hours=4&timezone=auto"
        )
        val con = url.openConnection() as HttpURLConnection
        con.connectTimeout = 15000
        con.readTimeout = 15000
        val txt = con.inputStream.bufferedReader().use { it.readText() }
        val j = JSONObject(txt)
        if (isRain(j.getJSONObject("current").getInt("weather_code"))) return false // already raining
        val h = j.getJSONObject("hourly")
        val times = h.getJSONArray("time")
        val mm = h.getJSONArray("precipitation")
        val prob = h.getJSONArray("precipitation_probability")
        val codes = h.getJSONArray("weather_code")
        for (i in 1 until times.length()) {
            val code = codes.optInt(i)
            val amount = mm.optDouble(i, 0.0)
            if (isRain(code) && (prob.optInt(i, 0) >= 50 || amount >= 0.3)) {
                val key = times.getString(i)
                if (key == p.getString("alert_key", "")) return false
                p.edit().putString("alert_key", key).apply()
                notifyRain(c, i, Fx.levelFor(c, code, amount), Core.city(c), Weather.label(code, true, amount))
                return true
            }
        }
        return false
    }
}

class RainAlertWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        return try {
            Alerts.check(applicationContext)
            Result.success()
        } catch (e: Throwable) {
            Result.retry()
        }
    }
}
