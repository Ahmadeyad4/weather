package com.example.weatherwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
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

    /** Each rain class gets its own band of strength, so drizzle, rain, heavy rain and storm always look different. */
    private val bands = arrayOf(
        floatArrayOf(0.08f, 0.22f), // drizzle
        floatArrayOf(0.30f, 0.62f), // rain
        floatArrayOf(0.72f, 0.95f), // heavy rain
        floatArrayOf(0.80f, 1.00f)  // thunderstorm
    )

    /** Strength for a reading, or -1f when it is not precipitation. Inside its band the measured mm decides. */
    private fun readingLevel(code: Int, mm: Double): Float {
        val k = Weather.rainKind(code, mm)
        if (k > 0) {
            val b = bands[k - 1]
            val t = if (mm.isNaN() || mm <= 0.0) 0.5f else mmLevel(mm)
            return b[0] + (b[1] - b[0]) * t
        }
        val cl = codeLevel(code)
        return if (cl < 0f) -1f else maxOf(cl, mmLevel(mm)).coerceIn(0.08f, 1f)
    }

    /** Called with every fresh weather reading. Only precipitation updates the stored level. */
    fun save(c: Context, code: Int, mm: Double) {
        val v = readingLevel(code, mm)
        if (v < 0f) return
        Core.prefs(c).edit().putFloat("intensity", v).apply()
    }

    /** Level for a fresh reading; falls back to the last stored one when the code is not precipitation. */
    fun levelFor(c: Context, code: Int, mm: Double): Float {
        val v = readingLevel(code, mm)
        return if (v < 0f) intensity(c) else v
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

    // ---------------------------------------------------------------- switches

    fun flag(c: Context, key: String, def: Boolean) = Core.prefs(c).getBoolean(key, def)

    /** Changing a look setting clears "last" so the still wallpaper is redrawn on the next update. */
    fun setFlag(c: Context, key: String, on: Boolean) = Core.prefs(c).edit().putBoolean(key, on).putString("last", "").apply()

    fun dustOn(c: Context) = flag(c, "dust_on", true)
    fun lightningOn(c: Context) = flag(c, "lightning", true)
    /** Battery saver: half the particles and 15 frames per second in the live wallpaper. */
    fun farmOn(c: Context) = flag(c, "farm_on", false)

    /** The animated Earth-from-space wallpaper. */
    fun earthOn(c: Context) = flag(c, "earth_on", false)

    /** Picks one animated wallpaper: "farm" or "earth" (only one can be on). */
    fun chooseLive(c: Context, which: String) {
        Core.prefs(c).edit()
            .putBoolean("farm_on", which == "farm")
            .putBoolean("earth_on", which == "earth")
            .putString("last", "").apply()
    }

    fun saverOn(c: Context) = flag(c, "saver", false)

    /** Strength of the night darkening, 0..1 (0.5 = default). */
    fun dim(c: Context) = Core.prefs(c).getFloat("dim", 0.5f)

    fun setDim(c: Context, v: Float) = Core.prefs(c).edit().putFloat("dim", v).putString("last", "").apply()

    private fun scaled(c: Context, t: Tint) = Tint(t.dark * (0.4f + 1.2f * dim(c)), t.warm, t.dawn)

    // ---------------------------------------------------------------- dust

    /** Dust becomes the weather condition from this level up (about 100 µg/m³). */
    const val DUST_MIN = 0.35f

    /** Airborne dust (µg/m³) as 0..1: about 100 = light haze, 800 and more = full dust storm. */
    fun dustLevelOf(ugm3: Double): Float =
        if (ugm3.isNaN() || ugm3 <= 0.0) 0f else sqrt(ugm3 / 800.0).coerceIn(0.0, 1.0).toFloat()

    /** Last measured dust level; a reading older than 3 hours counts as no dust. */
    fun dust01(c: Context): Float {
        val p = Core.prefs(c)
        if (System.currentTimeMillis() - p.getLong("dust_time", 0L) > 3 * 3600_000L) return 0f
        return p.getFloat("dust01", 0f)
    }

    /** Reads the current dust from Open-Meteo's air-quality API. Call from a background thread. Silent on failure. */
    fun fetchDust(c: Context) {
        try {
            val p = Core.prefs(c)
            val lat = p.getFloat("lat", Core.DEF_LAT)
            val lon = p.getFloat("lon", Core.DEF_LON)
            val con = URL("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon&current=dust")
                .openConnection() as HttpURLConnection
            con.connectTimeout = 15000
            con.readTimeout = 15000
            val txt = con.inputStream.bufferedReader().use { it.readText() }
            val d = JSONObject(txt).getJSONObject("current").optDouble("dust", Double.NaN)
            if (!d.isNaN()) p.edit().putFloat("dust01", dustLevelOf(d)).putLong("dust_time", System.currentTimeMillis()).apply()
        } catch (e: Exception) {
        }
    }

    /** The condition to draw: dust replaces clear/fog when there is enough dust in the air (rain, snow and storm win). */
    fun condFor(c: Context, code: Int): String {
        val m = Core.map(code)
        return if ((m == "clear" || m == "fog") && dustOn(c) && dust01(c) >= DUST_MIN) "dust" else m
    }

    /** Strength to draw for [cond]: dust level for dust (a medium one when only previewing), rain intensity otherwise. */
    fun levelOf(c: Context, cond: String): Float {
        if (cond != "dust") return intensity(c)
        val d = dust01(c)
        return if (d >= DUST_MIN) d else 0.6f
    }

    fun dustName(k: Float) = when {
        k < 0.45f -> "غبار خفيف"
        k < 0.7f -> "غبار متوسط"
        else -> "عاصفة ترابية"
    }

    // ---------------------------------------------------------------- time of day

    /** [dark]: 0 day .. 1 night. [warm]: 0..1 glow around sunrise/sunset ([dawn] = pink morning, otherwise orange evening). */
    class Tint(val dark: Float, val warm: Float, val dawn: Boolean)

    fun todOn(c: Context) = Core.prefs(c).getBoolean("tod", true)

    fun setTodOn(c: Context, on: Boolean) = Core.prefs(c).edit().putBoolean("tod", on).putString("last", "").apply()

    private fun minutesOf(iso: String): Int = iso.substring(11, 13).toInt() * 60 + iso.substring(14, 16).toInt()

    /** Stores today's sunrise/sunset (city local time) from a forecast response asked with daily=sunrise,sunset&timezone=auto. */
    fun saveSun(c: Context, j: JSONObject) {
        try {
            val d = j.getJSONObject("daily")
            val sr = minutesOf(d.getJSONArray("sunrise").getString(0))
            val ss = minutesOf(d.getJSONArray("sunset").getString(0))
            Core.prefs(c).edit().putInt("sunrise", sr).putInt("sunset", ss)
                .putInt("utc_off", j.optInt("utc_offset_seconds", 0)).apply()
        } catch (e: Exception) {
        }
    }

    fun tintAt(m: Int, sr: Int, ss: Int): Tint {
        fun ramp(x: Int, a: Int, b: Int) = ((x - a).toFloat() / (b - a)).coerceIn(0f, 1f)
        fun tri(x: Int, mid: Int) = (1f - abs(x - mid) / 50f).coerceAtLeast(0f)
        val dark = when {
            m < sr + 15 -> 1f - ramp(m, sr - 45, sr + 15)
            m < ss - 15 -> 0f
            else -> ramp(m, ss - 15, ss + 45)
        }
        return Tint(dark, maxOf(tri(m, sr), tri(m, ss)), abs(m - sr) < abs(m - ss))
    }

    /** The light right now in the chosen city. */
    fun timeTint(c: Context): Tint {
        val p = Core.prefs(c)
        if (!p.getBoolean("tod", true)) return Tint(0f, 0f, true)
        val now = System.currentTimeMillis()
        val off = if (p.contains("utc_off")) p.getInt("utc_off", 0) else java.util.TimeZone.getDefault().getOffset(now) / 1000
        val m = (((now / 1000 + off) % 86400 + 86400) % 86400 / 60).toInt()
        return scaled(c, tintAt(m, p.getInt("sunrise", 390), p.getInt("sunset", 1050)))
    }

    /** For the preview: a fixed moment of the day, or the real one for "auto". */
    fun tintFor(c: Context, mode: String): Tint = when (mode) {
        "dawn" -> scaled(c, Tint(0.35f, 1f, true))
        "day" -> Tint(0f, 0f, true)
        "dusk" -> scaled(c, Tint(0.3f, 1f, false))
        "night" -> scaled(c, Tint(1f, 0f, true))
        else -> timeTint(c)
    }

    /** What the still wallpaper was drawn for: the condition plus the rain class, so it repaints when drizzle becomes heavy rain. */
    fun key(c: Context, cond: String): String =
        if (cond == "rain" || cond == "storm") cond + ":" + levelName(intensity(c)) else cond

    fun levelName(k: Float) = when {
        k < 0.26f -> "رذاذ"
        k < 0.68f -> "مطر"
        else -> "مطر قوي"
    }

    /** Paints one still frame (used for the non-live wallpaper). */
    fun renderStatic(c: Context, src: Bitmap, cond: String): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val r = WeatherRenderer(c.resources.displayMetrics.density)
        r.resize(src.width, src.height)
        r.setBase(src)
        r.configure(cond, style(c), levelOf(c, cond), wind01(c), windEast(c))
        r.setTime(timeTint(c))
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
        return try { Scenes.render("city", 360, 640, c) } catch (e: Throwable) { null }
    }
}
