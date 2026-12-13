package com.example.weatherwall

import android.Manifest
import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.work.*
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)
        root.addView(TextView(this).apply { text = "خلفية الطقس"; textSize = 26f })
        status = TextView(this).apply {
            textSize = 16f
            text = if (Core.hasBase(this@MainActivity)) "الصورة جاهزة." else "اختر صورتك الأصلية أولاً."
            setPadding(0, 24, 0, 24)
        }
        root.addView(status)
        add(root, "1) اختيار صورة الخلفية") { pick() }
        val cb = CheckBox(this).apply {
            text = "طبّق على الشاشة الرئيسية أيضاً"
            isChecked = Core.prefs(this@MainActivity).getBoolean("home", false)
            setOnCheckedChangeListener { _, v -> Core.prefs(this@MainActivity).edit().putBoolean("home", v).apply() }
        }
        root.addView(cb)
        add(root, "2) تفعيل الخلفية المتحركة (مطر يتساقط)") { enableLive() }
        add(root, "3) تفعيل التحديث التلقائي") { enableAuto() }
        add(root, "البحث عن تحديث للتطبيق") { updateApp() }
        add(root, "العودة إلى خلفية ثابتة") {
            Core.prefs(this).edit().putBoolean("live", false).apply()
            status.text = "رجعت للخلفية الثابتة. اختر أي خلفية عادية من الإعدادات."
        }
        add(root, "تحديث الآن حسب الطقس") {
            bg {
                if (!Core.hasBase(this)) "اختر صورة أولاً."
                else {
                    val c = Core.update(this, true)
                    if (c == null) "تعذّر جلب الطقس، تأكد من الإنترنت." else "الحالة الآن: " + Core.name(c)
                }
            }
        }
        add(root, "إيقاف التحديث التلقائي") {
            WorkManager.getInstance(this).cancelUniqueWork("weather")
            status.text = "تم إيقاف التحديث التلقائي."
        }
        add(root, "تجربة: مطر") { test("rain") }
        add(root, "تجربة: ثلج") { test("snow") }
        add(root, "تجربة: عاصفة") { test("storm") }
        add(root, "تجربة: ضباب") { test("fog") }
        add(root, "تجربة: صحو (الصورة الأصلية)") { test("clear") }
        saveLocation()
    }

    private fun add(root: LinearLayout, t: String, f: () -> Unit) {
        root.addView(Button(this).apply { text = t; setOnClickListener { f() } })
    }

    private fun bg(work: () -> String) {
        status.text = "جارٍ التنفيذ..."
        Thread {
            val m = try { work() } catch (e: Throwable) { "تعذّر: " + e.message }
            runOnUiThread { status.text = m }
        }.start()
    }

    private fun test(cond: String) = bg {
        if (!Core.hasBase(this)) "اختر صورة أولاً."
        else { Core.show(this, cond); "تم تطبيق: " + Core.name(cond) }
    }

    private fun pick() {
        val i = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
        startActivityForResult(i, 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == 1 && resultCode == RESULT_OK && uri != null) {
            bg { Core.saveBase(this, uri); "تم حفظ الصورة. جرّب أحد أزرار التجربة." }
        }
    }

    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) saveLocation()
    }

    private fun updateApp() {
        status.text = "جارٍ البحث عن تحديث..."
        Thread {
            try {
                val info = Updater.check(this)
                if (info == null) {
                    runOnUiThread { status.text = "أنت على آخر إصدار." }
                } else {
                    runOnUiThread { status.text = "جارٍ تنزيل الإصدار ${info.code}..." }
                    val f = Updater.download(this, info)
                    runOnUiThread {
                        status.text = "تم التنزيل. اضغط «تثبيت» في الشاشة الجاية."
                        Updater.install(this, f)
                    }
                }
            } catch (e: Throwable) {
                runOnUiThread { status.text = "تعذّر التحديث: " + e.message }
            }
        }.start()
    }

    private fun enableLive() {
        if (!Core.hasBase(this)) { status.text = "اختر صورة أولاً."; return }
        Core.prefs(this).edit().putBoolean("live", true).apply()
        bg { Core.update(this, true); "جارٍ فتح شاشة تعيين الخلفية، اضغط «تعيين»." }
        try {
            startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(this, RainWallpaperService::class.java)))
        } catch (e: Exception) {
            startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        }
    }

    private fun enableAuto() {
        val req = PeriodicWorkRequestBuilder<WeatherWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("weather", ExistingPeriodicWorkPolicy.UPDATE, req)
        status.text = "تم تفعيل التحديث التلقائي (كل 15 دقيقة تقريباً)."
    }

    private fun saveLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            return
        }
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val l = lm.getProviders(true)
                .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.time }
            if (l != null) {
                Core.prefs(this).edit()
                    .putFloat("lat", l.latitude.toFloat())
                    .putFloat("lon", l.longitude.toFloat()).apply()
            }
        } catch (e: SecurityException) {
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) saveLocation()
    }
}
