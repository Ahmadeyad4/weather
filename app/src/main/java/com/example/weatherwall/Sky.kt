package com.example.weatherwall

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

/** Eclipses, meteor showers and the International Space Station (ISS). */
object Sky {
    private const val API = "https://api.wheretheiss.at/v1/satellites/25544"

    fun eventsOn(c: Context) = Core.prefs(c).getBoolean("sky_on", false)
    fun issOn(c: Context) = Core.prefs(c).getBoolean("iss_on", false)

    // eclipses that can be seen from Iraq and the region (month is 1..12)
    private val eclipses = listOf(
        Triple(2027, 221, "خسوف شبه ظلي خافت للقمر بعد منتصف الليل"),
        Triple(2027, 802, "كسوف الشمس (جزئي بالعراق). لا تباوع للشمس بدون نظارة كسوف"),
        Triple(2028, 706, "خسوف جزئي للقمر بالليل"),
        Triple(2028, 1231, "خسوف كلي للقمر بالمساء، القمر يصير أحمر"),
        Triple(2029, 626, "خسوف كلي للقمر فجراً، القمر يصير أحمر"),
        Triple(2029, 1221, "خسوف كلي للقمر بعد منتصف الليل، القمر يصير أحمر")
    )

    // meteor showers come back on about the same nights every year
    private val showers = mapOf(
        103 to "الرباعيات", 422 to "القيثاريات", 506 to "إيتا الدلويات", 812 to "البرشاويات",
        1021 to "الجباريات", 1117 to "الأسديات", 1214 to "التوأميات"
    )

    private fun eventOn(cal: Calendar): String? {
        val y = cal.get(Calendar.YEAR)
        val md = (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)
        eclipses.firstOrNull { it.first == y && it.second == md }?.let { return it.third }
        return showers[md]?.let { "زخة شهب $it، أحسن وقت بعد منتصف الليل بمكان مظلم" }
    }

    /** One notice the evening before, and one on the day itself. */
    private fun events(c: Context) {
        val p = Core.prefs(c)
        val cal = Calendar.getInstance()
        val h = cal.get(Calendar.HOUR_OF_DAY)
        fun tell(key: String, title: String, text: String) {
            val k = "$key-${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
            if (p.getString(key, "") == k) return
            Daily.send(c, if (key == "sky_today") 4104 else 4105, title, text)
            p.edit().putString(key, k).apply()
        }
        if (h >= 9) eventOn(cal)?.let { tell("sky_today", "🔭 اليوم بالسماء", it) }
        if (h >= 18) {
            val next = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1) }
            eventOn(next)?.let { tell("sky_next", "🔭 باچر بالسماء", it) }
        }
    }

    private fun get(u: String): String {
        val con = URL(u).openConnection() as HttpURLConnection
        con.connectTimeout = 10000
        con.readTimeout = 10000
        return con.inputStream.bufferedReader().use { it.readText() }
    }

    /** Where the station is now: latitude, longitude. */
    fun issNow(): Pair<Double, Double> {
        val j = JSONObject(get(API))
        return Pair(j.getDouble("latitude"), j.getDouble("longitude"))
    }

    /** Angle between two places seen from the centre of the Earth, in degrees. */
    private fun angle(a: Double, b: Double, c: Double, d: Double): Double {
        val r = Math.PI / 180.0
        val v = Math.sin(a * r) * Math.sin(c * r) + Math.cos(a * r) * Math.cos(c * r) * Math.cos((d - b) * r)
        return Math.acos(v.coerceIn(-1.0, 1.0)) / r
    }

    /** Looks 18 minutes ahead for a pass that can be seen: close by, in the dark, with the station in sunlight. */
    private fun pass(c: Context) {
        val p = Core.prefs(c)
        val now = System.currentTimeMillis() / 1000
        if (System.currentTimeMillis() - p.getLong("iss_sent", 0L) < 45 * 60000L) return
        val times = (0..9).joinToString(",") { (now + it * 120).toString() }
        val a = JSONArray(get("$API/positions?timestamps=$times"))
        val lat = p.getFloat("lat", Core.DEF_LAT).toDouble()
        val lon = p.getFloat("lon", Core.DEF_LON).toDouble()
        for (i in 0 until a.length()) {
            val s = a.getJSONObject(i)
            if (angle(lat, lon, s.getDouble("latitude"), s.getDouble("longitude")) > 9.0) continue
            if (s.optString("visibility") == "eclipsed") continue
            val cal = Calendar.getInstance().apply { timeInMillis = s.getLong("timestamp") * 1000 }
            val h = cal.get(Calendar.HOUR_OF_DAY)
            if (h in 6..17) continue
            val at = String.format("%d:%02d", h, cal.get(Calendar.MINUTE))
            Daily.send(c, 4106, "🛰️ محطة الفضاء راح تمر فوقك", "تقريباً الساعة $at. اطلع وباوع للسماء، تبين مثل نجمة لامعة تتحرك.")
            p.edit().putLong("iss_sent", System.currentTimeMillis()).apply()
            return
        }
    }

    fun check(c: Context) {
        if (eventsOn(c)) events(c)
        if (issOn(c)) pass(c)
    }
}
