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
import java.util.concurrent.TimeUnit

/**
 * Looks for a new version in the background (every few hours) and, while an update is waiting,
 * shows a notification and repeats it from time to time until the user installs it.
 */
object UpdateReminder {
    private const val CH = "app_update"
    private const val ID = 4102
    private const val CHECK_HOURS = 6L
    private const val REMIND_HOURS = 12L

    /** Safe to call on every launch: the existing schedule is kept. */
    fun schedule(c: Context) {
        val req = PeriodicWorkRequestBuilder<UpdateCheckWorker>(CHECK_HOURS, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("updatecheck", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Checks GitHub; notifies on a new version, and again every [REMIND_HOURS] hours while it is not installed. */
    fun check(c: Context) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val info = Updater.check(c)
        if (info == null) {
            nm.cancel(ID)
            return
        }
        if (!Alerts.canNotify(c) || Alerts.inQuiet(c)) return
        val p = Core.prefs(c)
        val now = System.currentTimeMillis()
        val sameVersion = p.getInt("upd_nag_code", 0) == info.code
        if (sameVersion && now - p.getLong("upd_nag_time", 0L) < TimeUnit.HOURS.toMillis(REMIND_HOURS)) return
        notifyUpdate(c, nm, info.code)
        p.edit().putInt("upd_nag_code", info.code).putLong("upd_nag_time", now).apply()
    }

    private fun notifyUpdate(c: Context, nm: NotificationManager, code: Int) {
        nm.createNotificationChannel(NotificationChannel(CH, "تحديث التطبيق", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            c, 1,
            Intent(c, SettingsActivity::class.java)
                .putExtra("do_update", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = "الإصدار 1.$code جاهز. اضغط هنا لتنزيله وتثبيته."
        val n = Notification.Builder(c, CH)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("🔄 يوجد تحديث جديد")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(ID, n)
    }
}

class UpdateCheckWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        return try {
            UpdateReminder.check(applicationContext)
            Result.success()
        } catch (e: Throwable) {
            Result.retry()
        }
    }
}
