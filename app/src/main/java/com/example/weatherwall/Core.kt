package com.example.weatherwall

import android.app.WallpaperManager
import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

object Core {
    fun prefs(c: Context) = c.getSharedPreferences("p", Context.MODE_PRIVATE)

    fun isLive(c: Context) = prefs(c).getBoolean("live", false)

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
        else -> "صحو"
    }

    private fun map(code: Int) = when (code) {
        in 51..67, in 80..82 -> "rain"
        in 71..77, 85, 86 -> "snow"
        in 95..99 -> "storm"
        45, 48 -> "fog"
        else -> "clear"
    }

    private fun fetch(c: Context): String {
        val p = prefs(c)
        val lat = p.getFloat("lat", 32.48f)
        val lon = p.getFloat("lon", 44.42f)
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=weather_code")
        val con = url.openConnection() as HttpURLConnection
        con.connectTimeout = 15000
        con.readTimeout = 15000
        val txt = con.inputStream.bufferedReader().use { it.readText() }
        return map(JSONObject(txt).getJSONObject("current").getInt("weather_code"))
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
        val out = if (cond == "clear") base else draw(base, cond)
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

    private fun draw(src: Bitmap, cond: String): Bitmap {
        val b = src.copy(Bitmap.Config.ARGB_8888, true)
        val cv = Canvas(b)
        val w = b.width.toFloat()
        val h = b.height.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (cond == "fog") {
            p.color = Color.argb(120, 200, 205, 212)
            cv.drawRect(0f, 0f, w, h, p)
        } else if (cond == "snow") {
            p.color = Color.argb(45, 255, 255, 255)
            cv.drawRect(0f, 0f, w, h, p)
            repeat(170) {
                p.color = Color.argb(120 + Random.nextInt(110), 255, 255, 255)
                cv.drawCircle(Random.nextFloat() * w, Random.nextFloat() * h, 3f + Random.nextFloat() * 9f, p)
            }
        } else {
            val storm = cond == "storm"
            p.color = Color.argb(if (storm) 110 else 70, 10, 20, 40)
            cv.drawRect(0f, 0f, w, h, p)
            p.strokeCap = Paint.Cap.ROUND
            repeat(if (storm) 320 else 220) {
                val x = Random.nextFloat() * w
                val y = Random.nextFloat() * h
                val len = 40f + Random.nextFloat() * 60f
                p.strokeWidth = 2f + Random.nextFloat() * 3f
                p.color = Color.argb(90 + Random.nextInt(100), 200, 225, 255)
                cv.drawLine(x, y, x - len * 0.25f, y + len, p)
            }
        }
        return b
    }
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
