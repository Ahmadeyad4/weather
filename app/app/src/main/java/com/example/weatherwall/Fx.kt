package com.example.weatherwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import java.io.File
import kotlin.math.sin
import kotlin.math.sqrt

/** Rain look (several styles) and rain intensity (follows the real weather). */
object Fx {
    class Style(val id: String, val name: String, val short: String, val desc: String)

    val styles = listOf(
        Style("glass", "زجاج النافذة", "🪟 زجاج", "قطرات صافية تنزلق على زجاج ضبابي"),
        Style("streaks", "خيوط المطر", "💧 خيوط", "خيوط مطر تتساقط بميلان الريح"),
        Style("mixed", "مطر وزجاج", "🌧️ مختلط", "خيوط تتساقط وقطرات على الزجاج معاً"),
        Style("splash", "مطر وتموّجات", "🌊 تموّج", "خيوط تتساقط وتتشكل تموّجات بالأسفل")
    )

    const val DEF_STYLE = "glass"

    fun style(c: Context): String {
        val s = Core.prefs(c).getString("rain_style", DEF_STYLE) ?: DEF_STYLE
        return if (styles.any { it.id == s }) s else DEF_STYLE
    }

    fun setStyle(c: Context, id: String) {
        // "last" is cleared so the static wallpaper is redrawn with the new look on the next update
        Core.prefs(c).edit().putString("rain_style", id).putString("last", "").apply()
    }

    fun styleName(id: String) = styles.firstOrNull { it.id == id }?.name ?: ""

    /** Strength implied by the WMO weather code, or -1 when the code is not precipitation. */
    private fun codeLevel(code: Int): Float = when (code) {
        51 -> 0.12f
        53 -> 0.25f
        55 -> 0.40f
        56 -> 0.20f
        57 -> 0.40f
        61 -> 0.30f
        63 -> 0.55f
        65 -> 0.85f
        66 -> 0.35f
        67 -> 0.80f
        80 -> 0.40f
        81 -> 0.65f
        82 -> 0.95f
        71 -> 0.30f
        73 -> 0.55f
        75 -> 0.90f
        77 -> 0.30f
        85 -> 0.40f
        86 -> 0.85f
        95 -> 0.70f
        96 -> 0.85f
        99 -> 1.00f
        else -> -1f
    }

    /** Strength implied by the measured precipitation in mm (0.5mm ≈ 0.2, 3mm ≈ 0.5, 12mm+ = 1). */
    private fun mmLevel(mm: Double): Float {
        if (mm.isNaN() || mm <= 0.0) return 0f
        return sqrt(mm / 12.0).coerceIn(0.0, 1.0).toFloat()
    }

    /** Called with every fresh weather reading. Only precipitation updates the stored level. */
    fun save(c: Context, code: Int, mm: Double) {
        val cl = codeLevel(code)
        if (cl < 0f) return
        val v = maxOf(cl, mmLevel(mm)).coerceIn(0.08f, 1f)
        Core.prefs(c).edit().putFloat("intensity", v).apply()
    }

    /** Level for a fresh reading; falls back to the last stored one when the code is not precipitation. */
    fun levelFor(c: Context, code: Int, mm: Double): Float {
        val cl = codeLevel(code)
        if (cl < 0f) return intensity(c)
        return maxOf(cl, mmLevel(mm)).coerceIn(0.08f, 1f)
    }

    /** Wind speed in km/h as 0..1 (50 km/h and more = 1). */
    fun wind01Of(kmh: Double): Float = if (kmh.isNaN()) 0.2f else (kmh / 50.0).coerceIn(0.0, 1.0).toFloat()

    /** Which way the wind blows: +1 toward the east (right on screen), -1 toward the west. [fromDeg] is where it comes from. */
    fun eastOf(fromDeg: Double): Float = if (fromDeg.isNaN()) 0f else sin(Math.toRadians(fromDeg + 180.0)).toFloat()

    fun saveWind(c: Context, kmh: Double, fromDeg: Double) {
        if (kmh.isNaN()) return
        Core.prefs(c).edit().putFloat("wind01", wind01Of(kmh)).putFloat("east", eastOf(fromDeg)).apply()
    }

    fun wind01(c: Context): Float = Core.prefs(c).getFloat("wind01", 0.2f)
    fun windEast(c: Context): Float = Core.prefs(c).getFloat("east", 0f)

    fun windName(w: Float) = when {
        w < 0.15f -> "هادئة"
        w < 0.4f -> "نسيم"
        w < 0.7f -> "قوية"
        else -> "شديدة"
    }

    fun intensity(c: Context): Float = Core.prefs(c).getFloat("intensity", 0.5f)

    fun levelName(k: Float) = when {
        k < 0.2f -> "رذاذ خفيف"
        k < 0.4f -> "خفيف"
        k < 0.65f -> "متوسط"
        k < 0.85f -> "غزير"
        else -> "غزير جداً"
    }

    /** Paints one still frame (used for the non-live wallpaper). */
    fun renderStatic(c: Context, src: Bitmap, cond: String): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val r = WeatherRenderer(c.resources.displayMetrics.density)
        r.resize(src.width, src.height)
        r.setBase(src)
        r.configure(cond, style(c), intensity(c), wind01(c), windEast(c))
        r.warmUp(150)
        r.draw(Canvas(out))
        r.release()
        return out
    }

    /** Small picture of the user's wallpaper for the preview card (a demo scene when none is saved). */
    fun loadThumb(c: Context, targetW: Int): Bitmap? {
        val f = File(c.filesDir, "base.jpg")
        if (f.exists()) {
            try {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, o)
                var s = 1
                while (o.outWidth / (s * 2) >= targetW) s *= 2
                val o2 = BitmapFactory.Options().apply { inSampleSize = s }
                val b = BitmapFactory.decodeFile(f.path, o2)
                if (b != null) return b
            } catch (e: Throwable) {
            }
        }
        return try { Scenes.render("city", 360, 640) } catch (e: Throwable) { null }
    }
}
