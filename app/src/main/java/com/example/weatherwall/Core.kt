package com.example.weatherwall

import android.app.WallpaperManager
import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

object Core {
    fun prefs(c: Context) = c.getSharedPreferences("p", Context.MODE_PRIVATE)

    fun isLive(c: Context) = prefs(c).getBoolean("live", false)

    const val DEF_CITY = "الحلة"
    const val DEF_LAT = 32.4637f
    const val DEF_LON = 44.4196f

    fun city(c: Context): String = prefs(c).getString("city", DEF_CITY) ?: DEF_CITY

    /** ISO alpha-2 code of the chosen country, or "" when not set (e.g. GPS location). */
    fun countryCode(c: Context): String {
        val p = prefs(c)
        return p.getString("cc", null) ?: if (p.contains("city")) "" else "IQ"
    }

    fun countryName(c: Context): String {
        val p = prefs(c)
        return p.getString("country", null) ?: if (p.contains("city")) "" else "العراق"
    }

    fun setCountry(c: Context, cc: String, name: String) {
        prefs(c).edit().putString("cc", cc).putString("country", name).apply()
    }

    fun setCity(c: Context, name: String, lat: Double, lon: Double) {
        prefs(c).edit()
            .putString("city", name)
            .putFloat("lat", lat.toFloat())
            .putFloat("lon", lon.toFloat())
            .remove("cache")
            .putString("last", "")
            .apply()
    }

    /** Last known device location, or null when there is no permission or no fix. */
    @android.annotation.SuppressLint("MissingPermission")
    fun lastLocation(c: Context): android.location.Location? {
        if (c.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        return try {
            val lm = c.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
            lm.getProviders(true)
                .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.time }
        } catch (e: Exception) { null }
    }

    fun setAuto(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("auto", on).apply()
        val wm = WorkManager.getInstance(c)
        if (on) {
            val req = PeriodicWorkRequestBuilder<WeatherWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork("weather", ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm.cancelUniqueWork("weather")
        }
    }

    /** Called by the main screen after a fresh forecast: keeps the wallpaper in sync. */
    fun onWeather(c: Context, code: Int, mm: Double = 0.0, windKmh: Double = Double.NaN, windDir: Double = Double.NaN) {
        Fx.fetchDust(c)
        val cond = Fx.condFor(c, code)
        val p = prefs(c)
        Fx.save(c, code, mm)
        Fx.saveWind(c, windKmh, windDir)
        p.edit().putString("cond", cond).apply()
        if (!isLive(c) && p.getBoolean("auto", false) && cond != p.getString("last", "")) apply(c, cond)
    }

    /** Stores the condition for the live wallpaper and, in static mode, paints it as a still image. */
    fun show(c: Context, cond: String) {
        prefs(c).edit().putString("cond", cond).apply()
        if (!isLive(c)) apply(c, cond)
    }

    fun hasBase(c: Context) = File(c.filesDir, "base.jpg").exists()

    fun name(cond: String) = when (cond) {
        "rain" -> "مطر"
        "snow" -> "ثلج"
        "storm" -> "عاصفة"
        "fog" -> "ضباب"
        "dust" -> "غبار"
        else -> "صحو"
    }

    fun map(code: Int) = when (code) {
        in 51..67, in 80..82 -> "rain"
        in 71..77, 85, 86 -> "snow"
        in 95..99 -> "storm"
        45, 48 -> "fog"
        else -> "clear"
    }

    private fun fetch(c: Context): String {
        val p = prefs(c)
        val lat = p.getFloat("lat", DEF_LAT)
        val lon = p.getFloat("lon", DEF_LON)
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=weather_code,precipitation,wind_speed_10m,wind_direction_10m&daily=sunrise,sunset&timezone=auto&forecast_days=1")
        val con = url.openConnection() as HttpURLConnection
        con.connectTimeout = 15000
        con.readTimeout = 15000
        val txt = con.inputStream.bufferedReader().use { it.readText() }
        val root = JSONObject(txt)
        Fx.saveSun(c, root)
        val cur = root.getJSONObject("current")
        val code = cur.getInt("weather_code")
        Fx.save(c, code, cur.optDouble("precipitation", 0.0))
        Fx.saveWind(c, cur.optDouble("wind_speed_10m", Double.NaN), cur.optDouble("wind_direction_10m", Double.NaN))
        Fx.fetchDust(c)
        return Fx.condFor(c, code)
    }

    /** Returns the applied condition, or null if the weather could not be fetched. */
    fun update(c: Context, force: Boolean): String? {
        val cond = try { fetch(c) } catch (e: Exception) { return null }
        prefs(c).edit().putString("cond", cond).apply()
        if (!isLive(c) && (force || cond != prefs(c).getString("last", ""))) apply(c, cond)
        return cond
    }

    fun apply(c: Context, cond: String) {
        val f = File(c.filesDir, "base.jpg")
        if (!f.exists()) return
        val base = BitmapFactory.decodeFile(f.path) ?: return
        val t = Fx.timeTint(c)
        val out = if (cond == "clear" && t.dark < 0.02f && t.warm < 0.02f) base else Fx.renderStatic(c, base, cond)
        val p = prefs(c)
        val flags = if (p.getBoolean("home", false))
            WallpaperManager.FLAG_LOCK or WallpaperManager.FLAG_SYSTEM
        else WallpaperManager.FLAG_LOCK
        try {
            WallpaperManager.getInstance(c).setBitmap(out, null, true, flags)
        } finally {
            if (out !== base) out.recycle()
            base.recycle()
        }
        p.edit().putString("last", cond).apply()
    }

    fun saveBase(c: Context, uri: Uri) {
        val dm = c.resources.displayMetrics
        val tw = dm.widthPixels
        val th = dm.heightPixels
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (o.outWidth / (s * 2) >= tw && o.outHeight / (s * 2) >= th) s *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = s }
        val src0 = c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o2) }!!
        val ori = runCatching {
            c.contentResolver.openInputStream(uri)!!.use {
                android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
            }
        }.getOrDefault(1)
        val deg = when (ori) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
        val src = if (deg != 0f)
            Bitmap.createBitmap(src0, 0, 0, src0.width, src0.height, Matrix().apply { postRotate(deg) }, true)
                .also { src0.recycle() }
        else src0
        writeBase(c, src)
    }

    fun saveBitmap(c: Context, src: Bitmap) = writeBase(c, src)

    /** Scales/crops [src] to the screen size, stores it as the base image and recycles it. */
    private fun writeBase(c: Context, src: Bitmap) {
        val dm = c.resources.displayMetrics
        val tw = dm.widthPixels
        val th = dm.heightPixels
        val sc = maxOf(tw.toFloat() / src.width, th.toFloat() / src.height)
        val m = Matrix()
        m.postScale(sc, sc)
        m.postTranslate((tw - src.width * sc) / 2f, (th - src.height * sc) / 2f)
        val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        File(c.filesDir, "base.jpg").outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        src.recycle()
        out.recycle()
        prefs(c).edit().putString("last", "").apply()
    }

    /**
     * Copies the wallpaper the device is currently using (lock first, then home) as the base image.
     * Fails when a live wallpaper is active or when the system denies access.
     */
    @Suppress("DEPRECATION")
    fun captureCurrent(c: Context): Boolean {
        return try {
            val wm = WallpaperManager.getInstance(c)
            if (wm.wallpaperInfo != null) return false
            val tw = c.resources.displayMetrics.widthPixels
            val th = c.resources.displayMetrics.heightPixels
            var bmp: Bitmap? = null
            for (flag in intArrayOf(WallpaperManager.FLAG_LOCK, WallpaperManager.FLAG_SYSTEM)) {
                val pfd = wm.getWallpaperFile(flag) ?: continue
                try {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor, null, o)
                    var s = 1
                    while (o.outWidth / (s * 2) >= tw && o.outHeight / (s * 2) >= th) s *= 2
                    val pfd2 = wm.getWallpaperFile(flag) ?: continue
                    try {
                        val o2 = BitmapFactory.Options().apply { inSampleSize = s }
                        bmp = BitmapFactory.decodeFileDescriptor(pfd2.fileDescriptor, null, o2)
                    } finally { pfd2.close() }
                } finally { pfd.close() }
                if (bmp != null) break
            }
            if (bmp == null) {
                val d = wm.drawable
                if (d is android.graphics.drawable.BitmapDrawable) bmp = d.bitmap.copy(Bitmap.Config.ARGB_8888, false)
            }
            if (bmp == null) return false
            writeBase(c, bmp)
            true
        } catch (e: Throwable) { false }
    }

    /** True when a base image exists, grabbing the device wallpaper automatically if needed. */
    fun ensureBase(c: Context): Boolean = hasBase(c) || captureCurrent(c)
}

class WeatherWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        return try {
            if (Core.update(applicationContext, false) == null) Result.retry() else Result.success()
        } catch (e: Throwable) {
            Result.retry()
        }
    }
}
