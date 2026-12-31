package com.example.weatherwall

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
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
    private fun get(u: String, ua: String? = null): String {
        val con = URL(u).openConnection() as HttpURLConnection
        if (ua != null) con.setRequestProperty("User-Agent", ua)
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

    class Extra(val rain: Int, val uv: Double)

    /** Rain chance for the current hour (-1 if unknown) and today's max UV (NaN if unknown), read from the saved forecast. */
    fun extra(c: Context): Extra? {
        val s = Core.prefs(c).getString("cache", null) ?: return null
        return try {
            val j = JSONObject(s)
            val from = j.getJSONObject("current").getString("time").substring(0, 13) + ":00"
            val h = j.getJSONObject("hourly")
            val ht = h.getJSONArray("time")
            val hp = h.optJSONArray("precipitation_probability")
            var rain = -1
            if (hp != null) for (i in 0 until ht.length()) {
                if (ht.getString(i) >= from) { if (!hp.isNull(i)) rain = hp.getInt(i); break }
            }
            val ua = j.getJSONObject("daily").optJSONArray("uv_index_max")
            Extra(rain, if (ua != null && !ua.isNull(0)) ua.getDouble(0) else Double.NaN)
        } catch (e: Exception) { null }
    }

    class Source(val id: String, val name: String, val desc: String)

    val sources = listOf(
        Source("blend", "مزيج النماذج", "يدمج الأوروبي والأمريكي والألماني بمتوسط واحد، أقرب لطريقة گوگل"),
        Source("auto", "Open-Meteo (تلقائي)", "يختار تلقائياً أنسب نموذج لمنطقتك"),
        Source("ecmwf", "ECMWF", "النموذج الأوروبي، عادةً الأدق عالمياً"),
        Source("gfs", "GFS", "النموذج الأمريكي (NOAA)"),
        Source("icon", "ICON", "النموذج الألماني (DWD)"),
        Source("met", "MET Norway", "الأرصاد النرويجية، مصدر مستقل عن Open-Meteo")
    )

    fun source(c: Context): String = Core.prefs(c).getString("src", "blend") ?: "blend"

    fun sourceLabel(id: String): String = (sources.firstOrNull { it.id == id } ?: sources[0]).name

    /** Name of the source that produced the data on screen (may differ from the chosen one after a fallback). */
    fun sourceName(c: Context): String {
        val p = Core.prefs(c)
        return sourceLabel(p.getString("src_used", null) ?: source(c))
    }

    private fun fetchOm(model: String, lat: Float, lon: Float): String = get(
        "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day,precipitation,wind_direction_10m" +
            "&hourly=temperature_2m,weather_code,precipitation_probability" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max" +
            "&timezone=auto&forecast_days=6" +
            (when (model) {
                "ecmwf" -> "&models=ecmwf_ifs025"
                "gfs" -> "&models=gfs_seamless"
                "icon" -> "&models=icon_seamless"
                else -> ""
            })
    )

    private fun fetch(id: String, lat: Float, lon: Float): String = when (id) {
        "met" -> fetchMet(lat, lon)
        "blend" -> fetchBlend(lat, lon)
        else -> fetchOm(id, lat, lon)
    }

    /**
     * Google does not publish one model's numbers: it blends several agencies' models with
     * its own. This does the same with the three models Open-Meteo gives us for free, so
     * the numbers land nearer Google's than any single model does. Averages for the values,
     * majority vote for the weather code, circular mean for the wind direction.
     */
    private fun fetchBlend(lat: Float, lon: Float): String {
        val models = listOf("ecmwf", "gfs", "icon")
        val all = ArrayList<JSONObject>()
        for (m in models) try { all.add(JSONObject(fetchOm(m, lat, lon))) } catch (e: Exception) {}
        if (all.isEmpty()) throw IllegalStateException("no model answered")
        if (all.size == 1) return all[0].toString()

        fun avg(values: List<Double>): Double {
            val v = values.filter { !it.isNaN() }
            return if (v.isEmpty()) Double.NaN else v.average()
        }
        fun mode(values: List<Int>): Int =
            values.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: values[0]
        fun curNum(key: String) = avg(all.map { it.getJSONObject("current").optDouble(key, Double.NaN) })
        fun curCode() = mode(all.map { it.getJSONObject("current").optInt("weather_code") })
        fun hourNum(key: String, i: Int) =
            avg(all.map { it.getJSONObject("hourly").optJSONArray(key)?.optDouble(i, Double.NaN) ?: Double.NaN })
        fun hourCode(i: Int) = mode(all.map { it.getJSONObject("hourly").getJSONArray("weather_code").optInt(i) })
        fun dayNum(key: String, i: Int) =
            avg(all.map { it.getJSONObject("daily").optJSONArray(key)?.optDouble(i, Double.NaN) ?: Double.NaN })
        fun dayCode(i: Int) = mode(all.map { it.getJSONObject("daily").getJSONArray("weather_code").optInt(i) })

        // wind direction is a circle: average the arrows, not the degrees
        var sx = 0.0; var sy = 0.0; var sn = 0
        for (j in all) {
            val d = j.getJSONObject("current").optDouble("wind_direction_10m", Double.NaN)
            if (!d.isNaN()) { sx += Math.sin(Math.toRadians(d)); sy += Math.cos(Math.toRadians(d)); sn++ }
        }
        val windDir = if (sn == 0) Double.NaN
            else (Math.toDegrees(Math.atan2(sx / sn, sy / sn)) + 360.0) % 360.0

        val base = all[0]
        val cur = JSONObject()
            .put("time", base.getJSONObject("current").getString("time"))
            .put("temperature_2m", curNum("temperature_2m"))
            .put("apparent_temperature", curNum("apparent_temperature"))
            .put("relative_humidity_2m", Math.round(curNum("relative_humidity_2m")).toInt())
            .put("weather_code", curCode())
            .put("wind_speed_10m", curNum("wind_speed_10m"))
            .put("is_day", base.getJSONObject("current").optInt("is_day", 1))
            .put("precipitation", curNum("precipitation"))
        if (!windDir.isNaN()) cur.put("wind_direction_10m", windDir)

        val bh = base.getJSONObject("hourly")
        val hTime = bh.getJSONArray("time")
        val hTemp = JSONArray(); val hCode = JSONArray(); val hProb = JSONArray()
        for (i in 0 until hTime.length()) {
            hTemp.put(hourNum("temperature_2m", i)); hCode.put(hourCode(i))
            val pr = hourNum("precipitation_probability", i)
            hProb.put(if (pr.isNaN()) JSONObject.NULL else Math.round(pr).toInt())
        }

        val bd = base.getJSONObject("daily")
        val dTime = bd.getJSONArray("time")
        val dCode = JSONArray(); val dMax = JSONArray(); val dMin = JSONArray(); val dUv = JSONArray()
        for (i in 0 until dTime.length()) {
            dCode.put(dayCode(i)); dMax.put(dayNum("temperature_2m_max", i))
            dMin.put(dayNum("temperature_2m_min", i)); dUv.put(dayNum("uv_index_max", i))
        }

        return JSONObject()
            .put("utc_offset_seconds", base.optInt("utc_offset_seconds", 0))
            .put("current", cur)
            .put("hourly", JSONObject().put("time", hTime).put("temperature_2m", hTemp)
                .put("weather_code", hCode).put("precipitation_probability", hProb))
            .put("daily", JSONObject().put("time", dTime).put("weather_code", dCode)
                .put("temperature_2m_max", dMax).put("temperature_2m_min", dMin)
                .put("sunrise", bd.getJSONArray("sunrise")).put("sunset", bd.getJSONArray("sunset"))
                .put("uv_index_max", dUv))
            .toString()
    }

    fun load(c: Context): Forecast {
        val p = Core.prefs(c)
        val lat = p.getFloat("lat", Core.DEF_LAT)
        val lon = p.getFloat("lon", Core.DEF_LON)
        val want = source(c)
        var used = want
        var txt: String
        var f: Forecast
        try {
            txt = fetch(want, lat, lon)
            f = parse(txt)
            if (f.temp.isNaN()) throw IllegalStateException("empty data")
        } catch (e: Exception) {
            if (want == "auto") throw e
            used = "auto"
            txt = fetchOm("auto", lat, lon)
            f = parse(txt)
        }
        try { Fx.saveSun(c, JSONObject(txt)) } catch (e: Exception) {}
        if (p.getFloat("lat", Core.DEF_LAT) == lat && p.getFloat("lon", Core.DEF_LON) == lon)
            p.edit().putString("cache", txt).putLong("cache_time", System.currentTimeMillis())
                .putString("src_used", used).apply()
        return f
    }

    // ---- MET Norway (api.met.no) converted into the same JSON shape Open-Meteo returns ----

    private class MetPoint(
        val t: LocalDateTime, val temp: Double, val hum: Double, val ws: Double, val wd: Double,
        val sym: String, val sym6: String, val pr: Double
    )

    private fun symbolToCode(s: String): Int {
        val n = s.substringBefore("_")
        val heavy = n.startsWith("heavy")
        val light = n.startsWith("light")
        return when {
            n.contains("thunder") -> if (heavy) 99 else 95
            n.contains("snow") -> when {
                n.contains("showers") -> if (heavy) 86 else 85
                heavy -> 75
                light -> 71
                else -> 73
            }
            n.contains("sleet") -> 66
            n.contains("rainshowers") -> if (heavy) 82 else if (light) 80 else 81
            n.contains("rain") -> if (heavy) 65 else if (light) 61 else 63
            n == "clearsky" -> 0
            n == "fair" -> 1
            n == "partlycloudy" -> 2
            n == "cloudy" -> 3
            n == "fog" -> 45
            else -> 3
        }
    }

    private fun fetchMet(lat: Float, lon: Float): String {
        // Open-Meteo is only used here for the city's time zone and sunrise/sunset.
        val om = JSONObject(get(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&daily=sunrise,sunset&timezone=auto&forecast_days=6"
        ))
        val off = om.optInt("utc_offset_seconds", 0)
        val zone = ZoneOffset.ofTotalSeconds(off)
        val od = om.getJSONObject("daily")
        val dates = od.getJSONArray("time")
        val sunrise = od.getJSONArray("sunrise")
        val sunset = od.getJSONArray("sunset")

        val met = JSONObject(get(
            "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=" +
                String.format(Locale.US, "%.4f", lat.toDouble()) + "&lon=" + String.format(Locale.US, "%.4f", lon.toDouble()),
            "WeatherWall/1.0 (Android weather wallpaper app)"
        ))
        val ts = met.getJSONObject("properties").getJSONArray("timeseries")
        val pts = ArrayList<MetPoint>()
        for (i in 0 until ts.length()) {
            val o = ts.getJSONObject(i)
            val data = o.getJSONObject("data")
            val det = data.getJSONObject("instant").getJSONObject("details")
            val n1 = data.optJSONObject("next_1_hours")
            val n6 = data.optJSONObject("next_6_hours")
            val s1 = n1?.optJSONObject("summary")?.optString("symbol_code") ?: ""
            val s6 = n6?.optJSONObject("summary")?.optString("symbol_code") ?: ""
            pts.add(MetPoint(
                LocalDateTime.ofInstant(Instant.parse(o.getString("time")), zone),
                det.optDouble("air_temperature"), det.optDouble("relative_humidity", 0.0),
                det.optDouble("wind_speed", 0.0), det.optDouble("wind_from_direction", Double.NaN),
                s1.ifEmpty { s6 }, s6.ifEmpty { s1 },
                n1?.optJSONObject("details")?.optDouble("precipitation_amount", 0.0) ?: 0.0
            ))
        }
        if (pts.isEmpty()) throw IllegalStateException("no MET data")

        val tf = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", Locale.US)
        val first = pts[0]
        val today = first.t.toLocalDate().toString()
        var di = 0
        for (i in 0 until dates.length()) if (dates.getString(i) == today) di = i
        fun mins(iso: String) = iso.substring(11, 13).toInt() * 60 + iso.substring(14, 16).toInt()
        val nowMin = first.t.hour * 60 + first.t.minute
        val isDay = nowMin >= mins(sunrise.getString(di)) && nowMin < mins(sunset.getString(di))

        // Apparent temperature (Australian BoM formula), since MET gives none.
        val e = first.hum / 100.0 * 6.105 * Math.exp(17.27 * first.temp / (237.7 + first.temp))
        val feels = first.temp + 0.33 * e - 0.70 * first.ws - 4.0

        val cur = JSONObject()
            .put("time", first.t.format(tf))
            .put("temperature_2m", first.temp)
            .put("apparent_temperature", feels)
            .put("relative_humidity_2m", Math.round(first.hum).toInt())
            .put("weather_code", symbolToCode(first.sym))
            .put("wind_speed_10m", first.ws * 3.6)
            .put("is_day", if (isDay) 1 else 0)
            .put("precipitation", first.pr)
        if (!first.wd.isNaN()) cur.put("wind_direction_10m", first.wd)

        val hTime = JSONArray(); val hTemp = JSONArray(); val hCode = JSONArray()
        for (pt in pts) {
            hTime.put(pt.t.format(tf)); hTemp.put(pt.temp); hCode.put(symbolToCode(pt.sym))
        }

        val dCode = JSONArray(); val dMax = JSONArray(); val dMin = JSONArray()
        for (i in 0 until dates.length()) {
            val d = dates.getString(i)
            val day = pts.filter { it.t.toLocalDate().toString() == d }
            if (day.isEmpty()) {
                dCode.put(JSONObject.NULL); dMax.put(JSONObject.NULL); dMin.put(JSONObject.NULL)
            } else {
                val mid = day.minByOrNull { Math.abs(it.t.hour - 12) }!!
                dCode.put(symbolToCode(mid.sym6))
                dMax.put(day.maxOf { it.temp }); dMin.put(day.minOf { it.temp })
            }
        }

        return JSONObject()
            .put("utc_offset_seconds", off)
            .put("current", cur)
            .put("hourly", JSONObject().put("time", hTime).put("temperature_2m", hTemp).put("weather_code", hCode))
            .put("daily", JSONObject().put("time", dates).put("weather_code", dCode)
                .put("temperature_2m_max", dMax).put("temperature_2m_min", dMin)
                .put("sunrise", sunrise).put("sunset", sunset))
            .toString()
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

    /**
     * Rain classes: 0 none, 1 drizzle, 2 rain, 3 heavy rain, 4 thunderstorm.
     * Decided by the WMO code and refined by the measured precipitation [mm] (about mm per hour, NaN if unknown).
     */
    fun rainKind(code: Int, mm: Double = Double.NaN): Int {
        if (code in 95..99) return 4
        val base = when (code) {
            51, 53, 55, 56, 57 -> 1
            61, 63, 66, 80, 81 -> 2
            65, 67, 82 -> 3
            else -> return 0
        }
        if (mm.isNaN() || mm <= 0.0) return base
        return when {
            mm >= 7.6 -> 3
            mm >= 2.5 -> maxOf(base, 2)
            mm < 0.3 && (code == 61 || code == 80) -> 1
            else -> base
        }
    }

    fun label(code: Int, day: Boolean = true, mm: Double = Double.NaN): String {
        when (rainKind(code, mm)) {
            1 -> return if (code == 56 || code == 57) "رذاذ متجمد" else "رذاذ"
            2 -> return if (code == 66) "مطر متجمد" else if (code in 80..82) "زخات مطر" else "مطر"
            3 -> return if (code == 67) "مطر متجمد قوي" else if (code in 80..82) "زخات مطر قوية" else "مطر قوي"
            4 -> return if (code == 96 || code == 99) "عاصفة رعدية مع برد" else "عاصفة رعدية"
        }
        return when (code) {
            0 -> if (day) "صحو" else "سماء صافية"
            1 -> "غائم جزئياً قليلاً"
            2 -> "غائم جزئياً"
            3 -> "غائم"
            45, 48 -> "ضباب"
            in 71..77 -> "ثلج"
            85, 86 -> "زخات ثلج"
            else -> "—"
        }
    }

    fun emoji(code: Int, day: Boolean = true, mm: Double = Double.NaN): String {
        when (rainKind(code, mm)) {
            1 -> return "🌦️"
            2, 3 -> return "🌧️"
            4 -> return "⛈️"
        }
        return when (code) {
            0 -> if (day) "☀️" else "🌙"
            1, 2 -> if (day) "⛅" else "☁️"
            3 -> "☁️"
            45, 48 -> "🌫️"
            in 71..77, 85, 86 -> "❄️"
            else -> "🌡️"
        }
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
