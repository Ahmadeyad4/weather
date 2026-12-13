package com.example.weatherwall

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class Hour(val time: String, val temp: Double, val code: Int, val day: Boolean)
class Day(val date: String, val code: Int, val max: Double, val min: Double)
class Forecast(
    val temp: Double, val feels: Double, val humidity: Int, val wind: Double,
    val code: Int, val isDay: Boolean, val hours: List<Hour>, val days: List<Day>,
    val precip: Double = 0.0, val windDir: Double = Double.NaN
)
class Place(
    val name: String, val sub: String, val lat: Double, val lon: Double,
    val cc: String = "", val country: String = ""
)

object Weather {
    private fun get(u: String): String {
        val con = URL(u).openConnection() as HttpURLConnection
        con.connectTimeout = 15000
        con.readTimeout = 15000
        return con.inputStream.bufferedReader().use { it.readText() }
    }

    fun parse(txt: String): Forecast {
        val j = JSONObject(txt)
        val cur = j.getJSONObject("current")
        val curTime = cur.getString("time")
        val h = j.getJSONObject("hourly")
        val ht = h.getJSONArray("time")
        val htemp = h.getJSONArray("temperature_2m")
        val hcode = h.getJSONArray("weather_code")
        val from = curTime.substring(0, 13) + ":00"
        val hours = ArrayList<Hour>()
        for (i in 0 until ht.length()) {
            val t = ht.getString(i)
            if (t >= from && hours.size < 24) {
                val hr = t.substring(11, 13).toInt()
                hours.add(Hour(t, hemp(htemp, i), hcode.optInt(i), hr in 6..18))
            }
        }
        val d = j.getJSONObject("daily")
        val dt = d.getJSONArray("time")
        val dc = d.getJSONArray("weather_code")
        val dmax = d.getJSONArray("temperature_2m_max")
        val dmin = d.getJSONArray("temperature_2m_min")
        val days = ArrayList<Day>()
        for (i in 0 until dt.length()) days.add(Day(dt.getString(i), dc.optInt(i), hemp(dmax, i), hemp(dmin, i)))
        return Forecast(
            cur.optDouble("temperature_2m"), cur.optDouble("apparent_temperature"),
            cur.optInt("relative_humidity_2m"), cur.optDouble("wind_speed_10m"),
            cur.optInt("weather_code"), cur.optInt("is_day", 1) == 1, hours, days,
            cur.optDouble("precipitation", 0.0), cur.optDouble("wind_direction_10m", Double.NaN)
        )
    }

    private fun hemp(a: org.json.JSONArray, i: Int) = a.optDouble(i)

    fun cached(c: Context): Forecast? {
        val s = Core.prefs(c).getString("cache", null) ?: return null
        return try { parse(s) } catch (e: Exception) { null }
    }

    fun load(c: Context): Forecast {
        val p = Core.prefs(c)
        val lat = p.getFloat("lat", Core.DEF_LAT)
        val lon = p.getFloat("lon", Core.DEF_LON)
        val txt = get(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day,precipitation,wind_direction_10m" +
                "&hourly=temperature_2m,weather_code" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset" +
                "&timezone=auto&forecast_days=6"
        )
        val f = parse(txt)
        try { Fx.saveSun(c, JSONObject(txt)) } catch (e: Exception) {}
        if (p.getFloat("lat", Core.DEF_LAT) == lat && p.getFloat("lon", Core.DEF_LON) == lon)
            p.edit().putString("cache", txt).putLong("cache_time", System.currentTimeMillis()).apply()
        return f
    }

    /** Search cities worldwide, or only inside one country when [cc] (ISO alpha-2) is given. */
    fun search(q: String, cc: String = ""): List<Place> {
        val txt = get(
            "https://geocoding-api.open-meteo.com/v1/search?name=" + URLEncoder.encode(q, "UTF-8") +
                "&count=10&language=ar&format=json" + (if (cc.isNotEmpty()) "&countryCode=$cc" else "")
        )
        val arr = JSONObject(txt).optJSONArray("results") ?: return emptyList()
        val out = ArrayList<Place>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val sub = listOf(o.optString("admin1"), o.optString("country")).filter { it.isNotEmpty() }.joinToString("، ")
            out.add(Place(
                o.getString("name"), sub, o.getDouble("latitude"), o.getDouble("longitude"),
                o.optString("country_code"), o.optString("country")
            ))
        }
        return out
    }

    fun label(code: Int, day: Boolean = true) = when (code) {
        0 -> if (day) "صحو" else "سماء صافية"
        1 -> "غائم جزئياً قليلاً"
        2 -> "غائم جزئياً"
        3 -> "غائم"
        45, 48 -> "ضباب"
        in 51..57 -> "رذاذ"
        in 61..67 -> "مطر"
        in 71..77 -> "ثلج"
        in 80..82 -> "زخات مطر"
        85, 86 -> "زخات ثلج"
        in 95..99 -> "عاصفة رعدية"
        else -> "—"
    }

    fun emoji(code: Int, day: Boolean = true) = when (code) {
        0 -> if (day) "☀️" else "🌙"
        1, 2 -> if (day) "⛅" else "☁️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        in 51..57 -> "🌦️"
        in 61..67, in 80..82 -> "🌧️"
        in 71..77, 85, 86 -> "❄️"
        in 95..99 -> "⛈️"
        else -> "🌡️"
    }

    val presets = listOf(
        Place("بغداد", "العراق", 33.3152, 44.3661, "IQ", "العراق"),
        Place("الحلة", "بابل، العراق", 32.4637, 44.4196, "IQ", "العراق"),
        Place("النجف", "العراق", 31.9961, 44.3361, "IQ", "العراق"),
        Place("كربلاء", "العراق", 32.616, 44.0249, "IQ", "العراق"),
        Place("البصرة", "العراق", 30.5085, 47.7804, "IQ", "العراق"),
        Place("الموصل", "نينوى، العراق", 36.335, 43.1189, "IQ", "العراق"),
        Place("أربيل", "إقليم كردستان، العراق", 36.1912, 44.0092, "IQ", "العراق"),
        Place("السليمانية", "إقليم كردستان، العراق", 35.5557, 45.4351, "IQ", "العراق"),
        Place("دهوك", "إقليم كردستان، العراق", 36.8679, 42.9887, "IQ", "العراق"),
        Place("كركوك", "العراق", 35.4681, 44.3922, "IQ", "العراق"),
        Place("الناصرية", "ذي قار، العراق", 31.0439, 46.2576, "IQ", "العراق"),
        Place("العمارة", "ميسان، العراق", 31.8356, 47.1443, "IQ", "العراق"),
        Place("الكوت", "واسط، العراق", 32.5128, 45.8182, "IQ", "العراق"),
        Place("الديوانية", "القادسية، العراق", 31.9886, 44.9254, "IQ", "العراق"),
        Place("السماوة", "المثنى، العراق", 31.3099, 45.2806, "IQ", "العراق"),
        Place("الرمادي", "الأنبار، العراق", 33.4258, 43.3069, "IQ", "العراق"),
        Place("بعقوبة", "ديالى، العراق", 33.7466, 44.6437, "IQ", "العراق"),
        Place("تكريت", "صلاح الدين، العراق", 34.6, 43.68, "IQ", "العراق")
    )
}
