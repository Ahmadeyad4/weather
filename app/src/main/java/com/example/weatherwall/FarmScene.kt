package com.example.weatherwall

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * A little farm story drawn in code (no image files): a lone house in a big garden with an old couple,
 * their son and his wife, a cat, a dog and chickens. What they do depends on the season, the real
 * weather and the time of day: they work in the yard on a nice day, rest in the shade at noon in summer,
 * go inside when it rains or gets dark, and clear the snow in winter.
 *
 * The characters are simple chibi/anime-style figures, so they can be replaced later by artwork
 * without touching the schedule logic. Call [setWeather] / [setTint] / [sync], then [tick] and [draw] every frame.
 */
class FarmScene {

    private class Actor(val kind: Int) {
        var x = 0.5f
        var y = 0.66f
        var tx = 0.5f
        var ty = 0.66f
        var inside = true
        var wantHide = false
        var act = 0
        var timer = 0f
        var dir = 1f
        var phase = 0f
        var moving = false
        val speed = when {
            kind < 4 -> 20f
            kind == 4 -> 28f
            kind == 5 -> 42f
            else -> 11f
        }
    }

    private class Look(val skin: Int, val hair: Int, val top: Int, val bottom: Int, val iris: Int, val style: Int)

    // kinds: 0 grandpa, 1 grandma, 2 son, 3 son's wife, 4 cat, 5 dog, 6..8 chickens
    // activities: 0 idle, 1 water, 2 feed, 3 sweep, 4 play, 5 basket, 6 sit, 7 shade, 8 shovel, 11 chop, 12 cat sleep, 13 peck
    private val looks = arrayOf(
        Look(rgb(240, 200, 165), rgb(214, 214, 224), rgb(98, 128, 168), rgb(92, 84, 76), rgb(86, 112, 86), 0),
        Look(rgb(242, 206, 172), rgb(224, 224, 232), rgb(176, 116, 156), rgb(150, 96, 136), rgb(120, 90, 70), 1),
        Look(rgb(244, 208, 176), rgb(84, 56, 42), rgb(96, 170, 110), rgb(70, 92, 140), rgb(60, 92, 150), 2),
        Look(rgb(246, 212, 182), rgb(40, 34, 52), rgb(244, 196, 96), rgb(214, 104, 96), rgb(130, 70, 60), 3)
    )

    private val spots = arrayOf(
        arrayOf(floatArrayOf(0.78f, 0.78f, 2f), floatArrayOf(0.38f, 0.69f, 3f), floatArrayOf(0.24f, 0.745f, 6f), floatArrayOf(0.62f, 0.72f, 3f)),
        arrayOf(floatArrayOf(0.38f, 0.85f, 1f), floatArrayOf(0.60f, 0.88f, 5f), floatArrayOf(0.24f, 0.745f, 6f), floatArrayOf(0.30f, 0.85f, 1f)),
        arrayOf(floatArrayOf(0.50f, 0.88f, 4f), floatArrayOf(0.72f, 0.70f, 11f), floatArrayOf(0.62f, 0.80f, 0f), floatArrayOf(0.40f, 0.90f, 4f)),
        arrayOf(floatArrayOf(0.42f, 0.85f, 1f), floatArrayOf(0.60f, 0.88f, 5f), floatArrayOf(0.30f, 0.78f, 0f), floatArrayOf(0.70f, 0.84f, 5f))
    )
    private val catSpots = arrayOf(
        floatArrayOf(0.36f, 0.74f, 0f), floatArrayOf(0.66f, 0.78f, 12f), floatArrayOf(0.46f, 0.90f, 0f),
        floatArrayOf(0.82f, 0.74f, 12f), floatArrayOf(0.30f, 0.69f, 12f)
    )
    private val dogSpots = arrayOf(floatArrayOf(0.2f, 0.80f), floatArrayOf(0.4f, 0.90f), floatArrayOf(0.14f, 0.72f))

    private val doorX = 0.5f
    private val doorY = 0.655f
    private val houseY = 0.64f
    private val kennelX = 0.10f
    private val kennelY = 0.668f
    private val coopX = 0.865f
    private val coopY = 0.69f

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rf = RectF()
    private val path = Path()
    private val rnd = Random(11)
    private val actors = Array(9) { Actor(it) }
    private val order = ArrayList<Actor>(9)

    private var W = 0f
    private var H = 0f
    private var u = 1f
    private var clock = 0f
    private var last = 0L
    private var started = false

    private var minute = 720
    private var sunrise = 390
    private var sunset = 1050
    private var season = 1
    private var cond = "clear"
    private var lvl = 0.5f
    private var wind = 0.2f
    private var dark = 0f
    private var warm = 0f
    private var dawn = true

    private var mode = 0
    private var lastMode = -1
    private var badNow = false
    private var ov = 0f
    private var snowAmt = 0f

    private val starX = FloatArray(45)
    private val starY = FloatArray(45)
    private val starS = FloatArray(45)
    private val flX = FloatArray(36)
    private val flY = FloatArray(36)
    private val flC = IntArray(36)

    private val rf2 = RectF()

    // moon: phase 0 = new, 0.25 = first quarter, 0.5 = full, 0.75 = last quarter
    private var moonF = 0.5f
    private var south = false
    private var moonX = 0f
    private var moonY = 0f
    private var moonA = 0f
    private var moonK = 0f
    private var moonR = 0f
    private var moonLight = 0f

    private val winL = RectF()
    private val winR = RectF()

    init {
        val r = Random(3)
        for (i in 0 until 45) {
            starX[i] = r.nextFloat()
            starY[i] = r.nextFloat() * 0.42f
            starS[i] = 0.6f + r.nextFloat() * 1.2f
        }
        for (i in 0 until 36) {
            flX[i] = r.nextFloat()
            flY[i] = r.nextFloat()
            flC[i] = r.nextInt(3)
        }
    }

    // ---------------------------------------------------------------- inputs

    /** Reads the clock, sunrise/sunset and the hemisphere (for the season) from the app settings. */
    fun sync(c: Context) {
        val pr = Core.prefs(c)
        val now = System.currentTimeMillis()
        val off = if (pr.contains("utc_off")) pr.getInt("utc_off", 0) else java.util.TimeZone.getDefault().getOffset(now) / 1000
        minute = (((now / 1000 + off) % 86400 + 86400) % 86400 / 60).toInt()
        sunrise = pr.getInt("sunrise", 390)
        sunset = pr.getInt("sunset", 1050)
        val mo = Calendar.getInstance().get(Calendar.MONTH)
        var s = when (mo) {
            2, 3, 4 -> 0
            5, 6, 7 -> 1
            8, 9, 10 -> 2
            else -> 3
        }
        south = pr.getFloat("lat", Core.DEF_LAT) < 0f
        if (south) s = (s + 2) % 4
        season = s
        val jd = now / 86400000.0 + 2440587.5
        var age = (jd - 2451550.1) % 29.530588853
        if (age < 0) age += 29.530588853
        moonF = (age / 29.530588853).toFloat()
        derive()
    }

    /** The moon phase now: 0 new, 0.25 first quarter, 0.5 full, 0.75 last quarter. */
    fun moonPhase(): Float = moonF

    fun moonName(): String = when {
        moonF < 0.03f || moonF > 0.97f -> "محاق"
        moonF < 0.22f -> "هلال متزايد"
        moonF < 0.28f -> "تربيع أول"
        moonF < 0.47f -> "أحدب متزايد"
        moonF < 0.53f -> "بدر"
        moonF < 0.72f -> "أحدب متناقص"
        moonF < 0.78f -> "تربيع أخير"
        else -> "هلال متناقص"
    }

    fun setWeather(c: String, l: Float, w: Float) {
        cond = c
        lvl = l
        wind = w
        derive()
    }

    fun setTint(d: Float, w: Float, dw: Boolean) {
        dark = d
        warm = w
        dawn = dw
        derive()
    }

    private fun derive() {
        ov = when (cond) {
            "rain", "storm" -> 0.85f
            "snow" -> 0.65f
            "fog" -> 0.75f
            "dust" -> 0.5f
            else -> 0f
        }
        snowAmt = when {
            cond == "snow" -> (0.45f + 0.55f * lvl).coerceAtMost(1f)
            season == 3 -> 0.3f
            else -> 0f
        }
        badNow = cond == "rain" || cond == "storm" || cond == "dust" || (cond == "snow" && lvl > 0.7f)
        val night = dark > 0.75f
        val hot = season == 1 && minute in 750..960 && dark < 0.1f && !badNow && cond != "snow"
        mode = if (badNow || night) 1 else if (hot) 2 else 0
    }

    // ---------------------------------------------------------------- simulation

    fun tick() {
        val now = System.nanoTime()
        var dt = if (last == 0L) 0.033f else (now - last) / 1e9f
        last = now
        if (dt > 0.2f) dt = 0.2f
        clock += dt
        if (!started) {
            started = true
            for (a in actors) {
                choose(a)
                a.x = a.tx
                a.y = a.ty
                a.inside = a.wantHide
            }
            lastMode = mode
        }
        if (mode != lastMode) {
            lastMode = mode
            for (a in actors) a.timer = rnd.nextFloat() * 6f
        }
        val run = if (mode == 1 && badNow) 1.6f else 1f
        for (a in actors) {
            a.timer -= dt
            if (a.timer <= 0f) choose(a)
            if (a.inside) {
                a.moving = false
                continue
            }
            val dx = (a.tx - a.x) * W
            val dy = (a.ty - a.y) * H
            val d = hypot(dx, dy)
            if (W > 0f && d > 2f) {
                val m = min(a.speed * u * run * dt, d)
                a.x += dx / d * m / W
                a.y += dy / d * m / H
                if (abs(dx) > 1f) a.dir = if (dx > 0f) 1f else -1f
                a.moving = true
                a.phase += dt * a.speed / 10f * run
            } else {
                a.moving = false
                if (a.wantHide) a.inside = true
            }
        }
    }

    private fun leave(a: Actor) {
        if (!a.inside) return
        a.inside = false
        when {
            a.kind < 4 -> { a.x = doorX; a.y = doorY }
            a.kind == 5 -> { a.x = kennelX; a.y = kennelY }
            else -> { a.x = coopX; a.y = coopY }
        }
    }

    private fun choose(a: Actor) {
        val k = a.kind
        a.timer = 5f + rnd.nextFloat() * 9f
        when {
            k < 4 -> {
                if (mode == 1) {
                    a.wantHide = true
                    a.tx = doorX
                    a.ty = doorY
                    a.act = 0
                    return
                }
                leave(a)
                a.wantHide = false
                if (mode == 2) {
                    a.tx = 0.19f + 0.05f * k
                    a.ty = 0.755f + 0.012f * k
                    a.act = 7
                    return
                }
                val list = spots[k]
                val sp = list[rnd.nextInt(list.size)]
                a.tx = sp[0]
                a.ty = sp[1]
                var act = sp[2].toInt()
                if (act == 1 && snowAmt > 0.3f) act = 8
                a.act = act
            }
            k == 4 -> {
                a.wantHide = false
                when (mode) {
                    1 -> { a.tx = 0.57f; a.ty = 0.668f; a.act = 12 }
                    2 -> { a.tx = 0.27f; a.ty = 0.775f; a.act = 12 }
                    else -> {
                        val sp = catSpots[rnd.nextInt(catSpots.size)]
                        a.tx = sp[0]; a.ty = sp[1]; a.act = sp[2].toInt()
                    }
                }
            }
            k == 5 -> {
                if (mode == 1) {
                    a.wantHide = true
                    a.tx = kennelX
                    a.ty = kennelY
                    return
                }
                leave(a)
                a.wantHide = false
                val son = actors[2]
                if (!son.inside) {
                    a.tx = (son.x + (if (rnd.nextBoolean()) 0.07f else -0.07f)).coerceIn(0.05f, 0.95f)
                    a.ty = (son.y + 0.02f).coerceIn(0.67f, 0.93f)
                    a.timer = 2f + rnd.nextFloat() * 2f
                } else {
                    val sp = dogSpots[rnd.nextInt(dogSpots.size)]
                    a.tx = sp[0]; a.ty = sp[1]
                }
                a.act = 0
            }
            else -> {
                if (mode == 1) {
                    a.wantHide = true
                    a.tx = coopX
                    a.ty = coopY
                    return
                }
                leave(a)
                a.wantHide = false
                a.tx = 0.66f + rnd.nextFloat() * 0.30f
                a.ty = 0.74f + rnd.nextFloat() * 0.16f
                a.act = if (rnd.nextFloat() > 0.4f) 13 else 0
                a.timer = 2f + rnd.nextFloat() * 4f
            }
        }
    }

    // ---------------------------------------------------------------- drawing helpers

    private fun fill(c: Int) { p.style = Paint.Style.FILL; p.color = c }
    private fun rect(cv: Canvas, l: Float, t: Float, r: Float, b: Float, c: Int) { fill(c); cv.drawRect(l, t, r, b, p) }
    private fun circ(cv: Canvas, x: Float, y: Float, r: Float, c: Int) { fill(c); cv.drawCircle(x, y, r, p) }
    private fun oval(cv: Canvas, l: Float, t: Float, r: Float, b: Float, c: Int) { fill(c); rf.set(l, t, r, b); cv.drawOval(rf, p) }
    private fun rrect(cv: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, c: Int) { fill(c); rf.set(l, t, r, b); cv.drawRoundRect(rf, rad, rad, p) }
    private fun line(cv: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, w: Float, c: Int) {
        p.style = Paint.Style.STROKE; p.strokeWidth = w; p.strokeCap = Paint.Cap.ROUND; p.color = c
        cv.drawLine(x1, y1, x2, y2, p)
    }
    private fun ring(cv: Canvas, x: Float, y: Float, r: Float, w: Float, c: Int) {
        p.style = Paint.Style.STROKE; p.strokeWidth = w; p.color = c
        cv.drawCircle(x, y, r, p)
    }
    private fun tri(cv: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, c: Int) {
        fill(c)
        path.reset(); path.moveTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3); path.close()
        cv.drawPath(path, p)
    }

    private fun rgb(r: Int, g: Int, b: Int) = Color.rgb(r, g, b)
    private fun al(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
    private fun mix(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt()
        )
    }

    // ---------------------------------------------------------------- scene

    fun draw(cv: Canvas, w: Int, h: Int) {
        W = w.toFloat()
        H = h.toFloat()
        u = W / 360f
        if (W <= 0f || H <= 0f) return
        moonState()
        sky(cv)
        celestial(cv)
        clouds(cv)
        land(cv)
        birds(cv)
        tree(cv, 0.18f * W, 0.70f * H)
        kennel(cv)
        coop(cv)
        bench(cv)
        house(cv)

        order.clear()
        for (a in actors) if (!a.inside) order.add(a)
        order.sortBy { it.y }
        for (a in order) {
            val depth = ((a.y - 0.65f) / 0.30f).coerceIn(0f, 1f)
            val s = u * (0.60f + 0.60f * depth)
            val px = a.x * W
            val py = a.y * H
            when {
                a.kind < 4 -> person(cv, a, px, py, s)
                a.kind == 4 -> cat(cv, a, px, py, s)
                a.kind == 5 -> dog(cv, a, px, py, s)
                else -> chicken(cv, a, px, py, s * 0.9f)
            }
        }
        fence(cv)

        if (dark > 0.02f) rect(cv, 0f, 0f, W, H, Color.argb((dark * 95f * (1f - 0.3f * moonLight)).toInt(), 8, 14, 42))
        if (moonLight > 0.05f) rect(cv, 0f, H * 0.5f, W, H, Color.argb((moonLight * 26f).toInt(), 150, 185, 255))
        lit(cv)
        smoke(cv)
        fireflies(cv)
    }

    private fun sky(cv: Canvas) {
        val topN = rgb(8, 14, 40)
        val botN = rgb(28, 38, 78)
        val gTop = if (cond == "dust") rgb(180, 150, 100) else rgb(128, 138, 150)
        val gBot = if (cond == "dust") rgb(214, 184, 130) else rgb(176, 184, 194)
        var top = mix(rgb(104, 168, 236), topN, dark)
        var bot = mix(rgb(196, 228, 250), botN, dark)
        val g = ov * (1f - dark * 0.4f)
        top = mix(top, mix(gTop, topN, dark * 0.8f), g)
        bot = mix(bot, mix(gBot, botN, dark * 0.8f), g)
        val hz = H * 0.62f
        for (i in 0 until 14) rect(cv, 0f, hz * i / 14f, W, hz * (i + 1) / 14f + 1f, mix(top, bot, i / 13f))
        val sa = ((dark - 0.3f) / 0.5f).coerceIn(0f, 1f) * (1f - ov) * (1f - 0.65f * moonLight)
        if (sa > 0.02f) {
            for (i in 0 until 45) {
                val tw = 0.6f + 0.4f * sin(clock * 2f + i * 1.7f)
                circ(cv, starX[i] * W, starY[i] * H, starS[i] * u * 0.8f, Color.argb((255 * sa * tw).toInt().coerceIn(0, 255), 255, 255, 235))
            }
        }
    }

    private fun sunP(): Float {
        val clockP = if (minute in sunrise..sunset) (minute - sunrise).toFloat() / max(1, sunset - sunrise) else 0.5f
        val base = clockP.coerceIn(0.1f, 0.9f)
        return if (warm > 0.05f) {
            if (dawn) min(base, 0.1f + 0.15f * (1f - warm)) else max(base, 0.9f - 0.15f * (1f - warm))
        } else base
    }

    private fun celestial(cv: Canvas) {
        val vis = 1f - ov * 0.85f
        if (dark < 0.6f) {
            val q = sunP()
            val x = W * (0.12f + 0.76f * q)
            val y = H * (0.44f - 0.30f * sin(q * 3.1416f))
            val a = ((1f - dark / 0.6f) * vis * 255f).toInt()
            circ(cv, x, y, 40f * u, Color.argb(a / 8, 255, 230, 140))
            circ(cv, x, y, 27f * u, Color.argb(a / 5, 255, 232, 150))
            circ(cv, x, y, 16f * u, Color.argb(a, 255, 238, 150))
        }
        if (moonA > 0.02f) {
            val a = (moonA * 255f).toInt()
            val x = moonX
            val y = moonY
            val r = moonR
            circ(cv, x, y, r * 2.4f, Color.argb((a * moonK * 0.12f).toInt(), 200, 215, 255))
            circ(cv, x, y, r * 1.6f, Color.argb((a * moonK * 0.16f).toInt(), 220, 228, 255))
            // the dark side, faintly lit by the earth
            circ(cv, x, y, r, Color.argb((a * 0.28f).toInt(), 96, 108, 140))
            val c = cos(moonF * 6.2832f)
            val waxing = moonF < 0.5f
            val flip = (!waxing) != south
            val rc = max(abs(c) * r, 0.6f)
            cv.save()
            if (flip) cv.scale(-1f, 1f, x, y)
            rf.set(x - r, y - r, x + r, y + r)
            path.reset()
            path.arcTo(rf, -90f, 180f, true)
            rf2.set(x - rc, y - r, x + rc, y + r)
            path.arcTo(rf2, 90f, if (c > 0f) -180f else 180f, false)
            path.close()
            fill(Color.argb(a, 244, 240, 214))
            cv.drawPath(path, p)
            cv.save()
            cv.clipPath(path)
            val mc = Color.argb((a * 0.22f).toInt(), 150, 150, 135)
            circ(cv, x - 0.28f * r, y - 0.22f * r, 0.26f * r, mc)
            circ(cv, x + 0.22f * r, y - 0.32f * r, 0.18f * r, mc)
            circ(cv, x + 0.06f * r, y + 0.26f * r, 0.30f * r, mc)
            circ(cv, x - 0.40f * r, y + 0.30f * r, 0.14f * r, mc)
            circ(cv, x + 0.45f * r, y + 0.08f * r, 0.12f * r, mc)
            cv.restore()
            cv.restore()
        }
    }

    /** Where the moon is now, from its real phase: a full moon rises at sunset, a new moon travels with the sun. */
    private fun moonState() {
        val k = (1f - cos(moonF * 6.2832f)) / 2f
        moonK = k
        val noon = (sunrise + sunset) / 2f
        var d = (minute - (noon + moonF * 1440f)) % 1440f
        if (d >= 720f) d -= 1440f
        if (d < -720f) d += 1440f
        val ha = d / 1440f * 6.2832f
        val hc = cos(ha)
        moonX = W * (0.5f + 0.38f * sin(ha))
        moonY = H * (0.44f - 0.30f * hc)
        moonR = 13f * u * (1f + 0.3f * (1f - hc))
        val fade = (hc * 3f).coerceIn(0f, 1f)
        val vis = 0.35f + 0.65f * ((dark - 0.3f) / 0.4f).coerceIn(0f, 1f)
        moonA = fade * vis * (1f - ov * 0.8f) * (k * 8f).coerceIn(0f, 1f)
        moonLight = if (dark > 0.3f) k * moonA * ((dark - 0.3f) / 0.4f).coerceIn(0f, 1f) else 0f
    }

    private fun cloud(cv: Canvas, x: Float, y: Float, s: Float, c: Int) {
        circ(cv, x, y, 16f * s, c)
        circ(cv, x + 20f * s, y + 4f * s, 13f * s, c)
        circ(cv, x - 20f * s, y + 5f * s, 12f * s, c)
        circ(cv, x + 4f * s, y - 8f * s, 15f * s, c)
        oval(cv, x - 32f * s, y + 4f * s, x + 34f * s, y + 18f * s, c)
    }

    private fun clouds(cv: Canvas) {
        val n = if (ov > 0.1f) 6 else 3
        val c = mix(mix(rgb(255, 255, 255), rgb(118, 126, 138), ov), rgb(40, 48, 80), dark * 0.8f)
        val a = if (ov > 0.1f) 235 else 205
        for (i in 0 until n) {
            val spd = (6f + i * 2f) * (1f + wind * 2.5f)
            val x = ((clock * spd + i * W * 0.43f) % (W * 1.5f)) - W * 0.25f
            val y = H * (0.09f + 0.065f * i)
            cloud(cv, x, y, u * (0.9f + 0.25f * (i % 3)), al(c, a))
        }
    }

    private fun ridge(cv: Canvas, baseY: Float, amp: Float, cycles: Float, phase: Float, c: Int) {
        path.reset()
        path.moveTo(0f, H)
        var x = 0f
        while (x <= W + 8f) {
            path.lineTo(x, baseY - amp * (0.5f + 0.5f * sin(x / W * cycles * 6.2832f + phase)))
            x += 8f
        }
        path.lineTo(W, H)
        path.close()
        fill(c)
        cv.drawPath(path, p)
    }

    private fun land(cv: Canvas) {
        val gr = when (season) {
            0 -> rgb(126, 196, 96)
            1 -> rgb(96, 170, 72)
            2 -> rgb(180, 158, 72)
            else -> rgb(168, 188, 168)
        }
        val snow = rgb(240, 246, 252)
        ridge(cv, H * 0.50f, H * 0.035f, 1.3f, 0.5f, mix(mix(gr, rgb(150, 190, 200), 0.35f), snow, snowAmt * 0.9f))

        // far barn
        val bx = W * 0.12f
        val by = H * 0.505f
        rect(cv, bx - 14f * u, by - 16f * u, bx + 14f * u, by, mix(rgb(170, 60, 50), snow, snowAmt * 0.2f))
        tri(cv, bx - 17f * u, by - 15f * u, bx, by - 27f * u, bx + 17f * u, by - 15f * u, mix(rgb(110, 50, 44), snow, snowAmt * 0.7f))
        rect(cv, bx - 4f * u, by - 9f * u, bx + 4f * u, by, rgb(240, 230, 210))

        // far windmill (spins with the wind)
        val wx = W * 0.86f
        val wy = by
        path.reset()
        path.moveTo(wx - 6f * u, wy); path.lineTo(wx + 6f * u, wy); path.lineTo(wx + 3f * u, wy - 34f * u); path.lineTo(wx - 3f * u, wy - 34f * u); path.close()
        fill(rgb(226, 218, 200)); cv.drawPath(path, p)
        val ang = clock * (0.3f + wind * 3f)
        for (i in 0 until 4) {
            val a = ang + i * 1.5708f
            line(cv, wx, wy - 36f * u, wx + cos(a) * 20f * u, wy - 36f * u + sin(a) * 20f * u, 2.2f * u, rgb(250, 248, 240))
        }
        circ(cv, wx, wy - 36f * u, 2.4f * u, rgb(120, 90, 70))

        // distant trees
        val tc = mix(mix(rgb(70, 130, 70), gr, 0.2f), snow, snowAmt * 0.5f)
        for (i in 0 until 7) circ(cv, W * (0.05f + 0.15f * i + 0.03f * sin(i * 2.3f)), H * 0.512f, 9f * u, tc)

        ridge(cv, H * 0.565f, H * 0.03f, 0.9f, 2.0f, mix(mix(gr, rgb(70, 120, 70), 0.15f), snow, snowAmt * 0.9f))
        rect(cv, 0f, H * 0.60f, W, H, mix(gr, snow, snowAmt * 0.92f))

        // dirt path to the door
        val pc = mix(rgb(214, 190, 150), snow, snowAmt * 0.7f)
        path.reset()
        path.moveTo(W * 0.5f - 10f * u, H * houseY); path.lineTo(W * 0.5f + 10f * u, H * houseY)
        path.lineTo(W * 0.5f + 40f * u, H); path.lineTo(W * 0.5f - 40f * u, H); path.close()
        fill(pc); cv.drawPath(path, p)

        // wild flowers
        if (season < 3 && snowAmt < 0.3f) {
            for (i in 0 until 36) {
                val c = when (season) {
                    0 -> when (flC[i]) { 0 -> rgb(255, 190, 210); 1 -> rgb(255, 240, 150); else -> rgb(255, 255, 255) }
                    1 -> when (flC[i]) { 0 -> rgb(255, 220, 90); 1 -> rgb(255, 255, 255); else -> rgb(240, 110, 100) }
                    else -> when (flC[i]) { 0 -> rgb(190, 110, 50); 1 -> rgb(210, 150, 60); else -> rgb(150, 90, 40) }
                }
                circ(cv, flX[i] * W, H * (0.66f + 0.28f * flY[i]), 1.4f * u, c)
            }
        }

        // garden bed
        val l = W * 0.30f
        val r = W * 0.47f
        val gy = H * 0.82f
        oval(cv, l, gy - 5f * u, r, gy + 7f * u, mix(rgb(110, 78, 56), snow, snowAmt * 0.8f))
        if (snowAmt < 0.5f) {
            for (j in 0 until 6) {
                val x = l + (j + 0.5f) * (r - l) / 6f
                if (season == 2) {
                    oval(cv, x - 3.4f * u, gy - 4f * u, x + 3.4f * u, gy + 2f * u, rgb(232, 130, 40))
                } else if (season < 2) {
                    line(cv, x, gy + 1f * u, x, gy - 4f * u, 1f * u, rgb(60, 130, 60))
                    circ(cv, x, gy - 5f * u, 2.6f * u, when (j % 3) { 0 -> rgb(240, 110, 130); 1 -> rgb(250, 220, 90); else -> rgb(190, 130, 230) })
                }
            }
        }
    }

    private fun birds(cv: Canvas) {
        if (dark > 0.3f || badNow || ov > 0.5f || season == 3) return
        for (i in 0 until 2) {
            val x = ((clock * 18f * u + i * W * 0.5f) % (W * 1.3f)) - W * 0.15f
            val y = H * (0.22f + 0.05f * i) + sin(clock * 0.8f + i) * 6f * u
            val f = sin(clock * 9f + i) * 3f * u
            line(cv, x - 6f * u, y - f, x, y, 1.4f * u, rgb(60, 60, 70))
            line(cv, x, y, x + 6f * u, y - f, 1.4f * u, rgb(60, 60, 70))
        }
    }

    private fun tree(cv: Canvas, x: Float, y: Float) {
        val sway = sin(clock * (0.8f + wind * 3f)) * wind * 4f * u
        rrect(cv, x - 5f * u, y - 42f * u, x + 5f * u, y, 2f * u, rgb(110, 80, 60))
        oval(cv, x - 22f * u, y - 2f * u, x + 22f * u, y + 3f * u, Color.argb(50, 0, 0, 0))
        if (season == 3) {
            val c = rgb(96, 72, 56)
            line(cv, x, y - 38f * u, x - 22f * u + sway, y - 72f * u, 3f * u, c)
            line(cv, x, y - 38f * u, x + 22f * u + sway, y - 74f * u, 3f * u, c)
            line(cv, x, y - 44f * u, x + sway, y - 88f * u, 3f * u, c)
            line(cv, x - 12f * u, y - 56f * u, x - 30f * u + sway, y - 62f * u, 2f * u, c)
            line(cv, x + 12f * u, y - 58f * u, x + 30f * u + sway, y - 66f * u, 2f * u, c)
            if (snowAmt > 0.2f) {
                circ(cv, x - 22f * u + sway, y - 72f * u, 3f * u, rgb(245, 248, 252))
                circ(cv, x + 22f * u + sway, y - 74f * u, 3f * u, rgb(245, 248, 252))
                circ(cv, x + sway, y - 88f * u, 3f * u, rgb(245, 248, 252))
            }
            return
        }
        val f = when (season) {
            0 -> rgb(140, 200, 110)
            1 -> rgb(66, 150, 70)
            else -> rgb(222, 140, 50)
        }
        val f2 = when (season) {
            0 -> rgb(164, 214, 130)
            1 -> rgb(90, 172, 86)
            else -> rgb(204, 90, 44)
        }
        circ(cv, x - 22f * u + sway, y - 50f * u, 22f * u, f)
        circ(cv, x + 22f * u + sway, y - 50f * u, 22f * u, f)
        circ(cv, x + sway, y - 64f * u, 30f * u, f)
        circ(cv, x - 8f * u + sway, y - 72f * u, 14f * u, f2)
        circ(cv, x + 16f * u + sway, y - 58f * u, 10f * u, f2)
        if (season == 0) for (i in 0 until 8) circ(cv, x + (sin(i * 2.1f) * 34f) * u + sway, y - (56f + cos(i * 1.7f) * 22f) * u, 2f * u, rgb(255, 196, 214))
        if (season == 2) {
            for (i in 0 until 3) {
                val tt = ((clock * 0.12f + i * 0.33f) % 1f)
                circ(cv, x + (sin(i * 3f + tt * 6f) * 30f) * u + sway, y - 40f * u + tt * 40f * u, 1.8f * u, rgb(214, 120, 40))
            }
        }
    }

    private fun kennel(cv: Canvas) {
        val bx = kennelX * W
        val by = kennelY * H
        rect(cv, bx - 14f * u, by - 16f * u, bx + 14f * u, by, rgb(176, 120, 80))
        tri(cv, bx - 17f * u, by - 15f * u, bx, by - 27f * u, bx + 17f * u, by - 15f * u, mix(rgb(130, 70, 60), rgb(245, 248, 252), snowAmt * 0.6f))
        oval(cv, bx - 6f * u, by - 12f * u, bx + 6f * u, by, rgb(50, 30, 30))
        if (actors[5].inside) {
            circ(cv, bx - 2.5f * u, by - 6f * u, 1f * u, rgb(255, 255, 255))
            circ(cv, bx + 2.5f * u, by - 6f * u, 1f * u, rgb(255, 255, 255))
        }
    }

    private fun coop(cv: Canvas) {
        val bx = coopX * W
        val by = coopY * H
        rect(cv, bx - 17f * u, by - 18f * u, bx + 17f * u, by, rgb(210, 180, 140))
        tri(cv, bx - 20f * u, by - 17f * u, bx, by - 31f * u, bx + 20f * u, by - 17f * u, mix(rgb(160, 70, 54), rgb(245, 248, 252), snowAmt * 0.6f))
        oval(cv, bx - 5f * u, by - 11f * u, bx + 5f * u, by, rgb(70, 46, 36))
        line(cv, bx - 5f * u, by + 1f * u, bx - 11f * u, by + 4f * u, 1.4f * u, rgb(150, 110, 70))
    }

    private fun bench(cv: Canvas) {
        val bx = 0.24f * W
        val by = 0.745f * H
        val c = rgb(140, 100, 66)
        rect(cv, bx - 17f * u, by - 22f * u, bx + 17f * u, by - 18f * u, c)
        rect(cv, bx - 15f * u, by - 18f * u, bx - 13f * u, by - 6f * u, c)
        rect(cv, bx + 13f * u, by - 18f * u, bx + 15f * u, by - 6f * u, c)
        rect(cv, bx - 17f * u, by - 8f * u, bx + 17f * u, by - 4f * u, mix(c, rgb(190, 150, 100), 0.4f))
        rect(cv, bx - 14f * u, by - 4f * u, bx - 12f * u, by, c)
        rect(cv, bx + 12f * u, by - 4f * u, bx + 14f * u, by, c)
        if (snowAmt > 0.3f) rect(cv, bx - 17f * u, by - 10f * u, bx + 17f * u, by - 8f * u, rgb(245, 248, 252))
    }

    private fun fence(cv: Canvas) {
        val fy = 0.955f * H
        val c = mix(rgb(200, 170, 130), rgb(8, 14, 42), dark * 0.3f)
        rect(cv, 0f, fy - 12f * u, W, fy - 9f * u, c)
        rect(cv, 0f, fy - 5f * u, W, fy - 2f * u, c)
        var x = 6f * u
        while (x < W) {
            rrect(cv, x - 2.5f * u, fy - 18f * u, x + 2.5f * u, fy + 3f * u, 1.5f * u, c)
            x += 24f * u
        }
        if (snowAmt > 0.3f) rect(cv, 0f, fy - 13f * u, W, fy - 12f * u, rgb(245, 248, 252))
    }

    private fun house(cv: Canvas) {
        val cx = W * 0.5f
        val hy = H * houseY
        val wall = mix(rgb(236, 214, 176), rgb(120, 130, 150), ov * 0.25f)
        oval(cv, cx - 82f * u, hy - 3f * u, cx + 82f * u, hy + 5f * u, Color.argb(55, 0, 0, 0))
        rect(cv, cx - 75f * u, hy - 70f * u, cx + 75f * u, hy, wall)
        rect(cv, cx - 75f * u, hy - 8f * u, cx + 75f * u, hy, mix(wall, rgb(110, 100, 90), 0.35f))
        // chimney
        rect(cv, cx + 42f * u, hy - 118f * u, cx + 56f * u, hy - 88f * u, rgb(150, 100, 84))
        rect(cv, cx + 40f * u, hy - 120f * u, cx + 58f * u, hy - 116f * u, rgb(120, 78, 66))
        // roof
        tri(cv, cx - 92f * u, hy - 66f * u, cx, hy - 125f * u, cx + 92f * u, hy - 66f * u, rgb(176, 84, 72))
        rect(cv, cx - 92f * u, hy - 70f * u, cx + 92f * u, hy - 66f * u, rgb(130, 60, 54))
        if (snowAmt > 0.25f) {
            val t = (snowAmt * 0.6f).coerceAtMost(0.6f)
            tri(cv, cx, hy - 125f * u, cx - 92f * u * t, hy - 125f * u + 59f * u * t, cx + 92f * u * t, hy - 125f * u + 59f * u * t, rgb(246, 249, 253))
        }
        // door, step, windows
        val gl = mix(rgb(150, 200, 232), rgb(40, 60, 100), dark * 0.8f)
        rrect(cv, cx - 12f * u, hy - 40f * u, cx + 12f * u, hy, 2f * u, rgb(120, 78, 52))
        circ(cv, cx + 7f * u, hy - 20f * u, 1.4f * u, rgb(230, 200, 100))
        rect(cv, cx - 20f * u, hy, cx + 20f * u, hy + 4f * u, rgb(180, 170, 160))
        winL.set(cx - 58f * u, hy - 56f * u, cx - 30f * u, hy - 30f * u)
        winR.set(cx + 30f * u, hy - 56f * u, cx + 58f * u, hy - 30f * u)
        for (w in arrayOf(winL, winR)) {
            rect(cv, w.left - 2f * u, w.top - 2f * u, w.right + 2f * u, w.bottom + 2f * u, rgb(120, 78, 52))
            rect(cv, w.left, w.top, w.right, w.bottom, gl)
            line(cv, (w.left + w.right) / 2f, w.top, (w.left + w.right) / 2f, w.bottom, 1.2f * u, rgb(120, 78, 52))
            line(cv, w.left, (w.top + w.bottom) / 2f, w.right, (w.top + w.bottom) / 2f, 1.2f * u, rgb(120, 78, 52))
            rect(cv, w.left - 4f * u, w.bottom + 2f * u, w.right + 4f * u, w.bottom + 5f * u, rgb(150, 104, 74))
        }
    }

    private fun lit(cv: Canvas) {
        val on = dark > 0.3f || badNow || ov > 0.6f
        if (!on) return
        val glow = Color.argb(55, 255, 210, 110)
        for (w in arrayOf(winL, winR)) {
            if (dark > 0.3f) circ(cv, (w.left + w.right) / 2f, (w.top + w.bottom) / 2f, 34f * u, Color.argb(24, 255, 200, 100))
            rect(cv, w.left, w.top, w.right, w.bottom, rgb(255, 220, 120))
            rect(cv, w.left, w.top, w.right, w.bottom, glow)
        }
        // people inside, seen as silhouettes
        for (a in actors) {
            if (a.kind > 3 || !a.inside) continue
            val w = if (a.kind % 2 == 0) winL else winR
            val cxw = (w.left + w.right) / 2f + (if (a.kind < 2) -5f else 5f) * u
            val bob = sin(clock * 1.3f + a.kind) * 0.8f * u
            val c = Color.argb(215, 92, 58, 40)
            circ(cv, cxw, w.top + 10f * u + bob, 4.4f * u, c)
            rf.set(cxw - 7f * u, w.top + 14f * u + bob, cxw + 7f * u, w.bottom + 6f * u)
            fill(c)
            cv.drawOval(rf, p)
        }
        // window frames and mullions drawn again over the light
        val fc = rgb(120, 78, 52)
        for (w in arrayOf(winL, winR)) {
            line(cv, (w.left + w.right) / 2f, w.top, (w.left + w.right) / 2f, w.bottom, 1.2f * u, fc)
            line(cv, w.left, (w.top + w.bottom) / 2f, w.right, (w.top + w.bottom) / 2f, 1.2f * u, fc)
        }
    }

    private fun smoke(cv: Canvas) {
        if (!(dark > 0.3f || season == 3 || cond == "rain" || cond == "snow" || cond == "storm" || cond == "fog")) return
        val cx = W * 0.5f + 49f * u
        val hy = H * houseY - 120f * u
        for (i in 0 until 4) {
            val t = (clock * 0.25f + i * 0.25f) % 1f
            circ(cv, cx + sin(t * 6f + i) * 4f * u + wind * 24f * u * t, hy - t * 40f * u, (3f + 6f * t) * u, Color.argb(((1f - t) * 110f).toInt(), 230, 230, 235))
        }
    }

    private fun fireflies(cv: Canvas) {
        if (dark < 0.55f || badNow || season == 3) return
        for (i in 0 until 10) {
            val x = ((i * 0.173f + 0.05f) % 1f) * W + sin(clock * 0.7f + i) * 14f * u
            val y = H * (0.70f + ((i * 0.31f) % 0.2f)) + cos(clock * 0.9f + i * 2f) * 8f * u
            val a = ((0.5f + 0.5f * sin(clock * 2.3f + i * 1.9f)) * 200f).toInt()
            circ(cv, x, y, 3.2f * u, Color.argb(a / 4, 220, 255, 120))
            circ(cv, x, y, 1.4f * u, Color.argb(a, 230, 255, 140))
        }
    }

    // ---------------------------------------------------------------- characters

    private fun eye(cv: Canvas, x: Float, y: Float, open: Float, iris: Int) {
        val dk = rgb(36, 28, 44)
        if (open < 0.5f) {
            line(cv, x - 1.9f, y, x + 1.9f, y, 0.9f, dk)
            return
        }
        oval(cv, x - 1.9f, y - 2.5f, x + 1.9f, y + 2.5f, dk)
        oval(cv, x - 1.4f, y - 1.5f, x + 1.4f, y + 2.3f, iris)
        oval(cv, x - 0.8f, y - 0.4f, x + 0.8f, y + 1.8f, dk)
        circ(cv, x - 0.6f, y - 1.2f, 0.9f, Color.WHITE)
        circ(cv, x + 0.7f, y + 1.0f, 0.45f, Color.WHITE)
    }

    private fun person(cv: Canvas, a: Actor, px: Float, py: Float, s: Float) {
        val L = looks[a.kind]
        val t = clock
        val sit = a.act == 6 || a.act == 7
        val sw = if (a.moving) sin(a.phase * 6f) else 0f
        var bob = if (a.moving) -abs(sin(a.phase * 6f)) * 1.3f else -sin(t * 1.7f + a.kind) * 0.3f
        if (a.act == 4 && !a.moving) bob = -abs(sin(t * 4f + a.kind)) * 4f
        val open = if ((t + a.kind * 1.7f) % 4.2f < 0.13f) 0.12f else 1f
        val woman = L.style == 1 || L.style == 3
        val shoe = rgb(70, 50, 44)
        val still = !a.moving

        cv.save()
        cv.translate(px, py)
        cv.scale(s * a.dir, s)
        oval(cv, -9f, -2f, 9f, 2f, Color.argb(60, 0, 0, 0))
        cv.translate(0f, (if (sit) 5f else 0f) + bob)

        if (L.style == 3) oval(cv, -12.2f, -52f, 12.2f, -24f, L.hair)

        // legs
        val lc = if (woman) L.skin else L.bottom
        if (sit) {
            line(cv, 0f, -8f, 9f, -7f, 3.8f, lc)
            circ(cv, 9.8f, -7f, 2.2f, shoe)
        } else {
            line(cv, -2.8f, -11f, -2.8f + sw * 3.2f, -1.5f, 3.6f, lc)
            line(cv, 2.8f, -11f, 2.8f - sw * 3.2f, -1.5f, 3.6f, lc)
            circ(cv, -2.8f + sw * 3.2f, -1f, 2.1f, shoe)
            circ(cv, 2.8f - sw * 3.2f, -1f, 2.1f, shoe)
        }

        // body
        rect(cv, -2f, -30f, 2f, -28f, L.skin)
        rrect(cv, -7f, -29f, 7f, -10.5f, 3.2f, L.top)
        if (woman) {
            fill(L.bottom)
            path.reset(); path.moveTo(-7f, -17f); path.lineTo(7f, -17f); path.lineTo(10.5f, -8.5f); path.lineTo(-10.5f, -8.5f); path.close()
            cv.drawPath(path, p)
            if (L.style == 1) rrect(cv, -4.5f, -24f, 4.5f, -9f, 2f, rgb(250, 246, 240))
        } else {
            rrect(cv, -6.8f, -17f, 6.8f, -10.2f, 2f, L.bottom)
        }

        // arms
        var bx = -8.8f
        var by = -14f
        var fx = 8.8f
        var fy = -14f
        if (a.moving) {
            bx = -8.5f + sw * 2.4f; by = -15f; fx = 8.5f - sw * 2.4f; fy = -15f
        } else {
            when (a.act) {
                1 -> { fx = 15f; fy = -24f }
                2 -> { fx = 13f + 3f * sin(t * 3f); fy = -27f + 2f * sin(t * 6f) }
                3, 8 -> { fx = 12.5f; fy = -19f; bx = 9f; by = -20f }
                4 -> { bx = -11f; by = -36f + sin(t * 8f) * 2f; fx = 11f; fy = -36f - sin(t * 8f) * 2f }
                5 -> { fx = 10f; fy = -17f }
                6, 7 -> { bx = -8f; by = -18f; fx = 8f; fy = -18f }
                11 -> { fx = 12f; fy = -29f; bx = 8f; by = -27f }
                else -> { bx = -8.5f + sin(t * 1.5f + a.kind) * 0.5f; fx = 8.5f - sin(t * 1.5f + a.kind) * 0.5f }
            }
        }
        line(cv, -6.8f, -26.5f, bx, by, 3.6f, L.top)
        circ(cv, bx, by, 2f, L.skin)
        line(cv, 6.8f, -26.5f, fx, fy, 3.6f, L.top)
        circ(cv, fx, fy, 2f, L.skin)

        // props
        if (still) when (a.act) {
            1 -> {
                rrect(cv, fx - 1f, fy - 3f, fx + 7f, fy + 4f, 1.2f, rgb(150, 160, 170))
                line(cv, fx + 7f, fy, fx + 12f, fy - 4f, 1.4f, rgb(150, 160, 170))
                for (i in 0 until 3) {
                    val tt = (t * 1.6f + i * 0.33f) % 1f
                    circ(cv, fx + 12f + tt * 2f, fy - 4f + tt * 22f, 0.9f, rgb(110, 180, 240))
                }
            }
            2 -> for (i in 0 until 4) {
                val tt = (t * 2f + i * 0.25f) % 1f
                circ(cv, fx + 3f + tt * 14f, fy + tt * tt * 22f - tt * 8f, 0.8f, rgb(240, 210, 110))
            }
            3, 8 -> {
                val bxx = 15f + 4f * sin(t * 3f)
                line(cv, 11f, -26f, bxx, -1f, 1.4f, rgb(140, 100, 66))
                if (a.act == 3) oval(cv, bxx - 4f, -3.5f, bxx + 4f, 0f, rgb(200, 170, 90))
                else {
                    rrect(cv, bxx - 3.5f, -5f, bxx + 3.5f, 0f, 0.8f, rgb(150, 160, 170))
                    if (snowAmt > 0.3f) circ(cv, bxx, -6f, 2f, Color.WHITE)
                }
            }
            4 -> circ(cv, 17f, -abs(sin(t * 4f + a.kind)) * 14f - 3f, 2.2f, rgb(230, 70, 60))
            5 -> {
                oval(cv, fx - 4f, fy - 1f, fx + 6f, fy + 6f, rgb(170, 120, 70))
                circ(cv, fx + 1f, fy - 1f, 1.6f, rgb(220, 60, 60))
                circ(cv, fx + 4f, fy - 1f, 1.6f, rgb(230, 90, 60))
            }
            11 -> {
                val ang = -0.4f + 1.5f * sin(t * 3.5f)
                val ex = fx + 13f * cos(ang)
                val ey = fy + 13f * sin(ang)
                line(cv, fx, fy, ex, ey, 1.5f, rgb(130, 94, 62))
                circ(cv, ex, ey, 2.6f, rgb(170, 176, 184))
                rrect(cv, 15f, -5f, 25f, 0f, 1.5f, rgb(150, 110, 70))
            }
        }

        // head
        circ(cv, -11f, -38f, 2.3f, L.skin)
        circ(cv, 11f, -38f, 2.3f, L.skin)
        circ(cv, 0f, -40f, 11f, L.skin)
        circ(cv, -6.7f, -33.6f, 2.1f, Color.argb(90, 255, 130, 140))
        circ(cv, 6.7f, -33.6f, 2.1f, Color.argb(90, 255, 130, 140))
        eye(cv, -4.3f, -37f, open, L.iris)
        eye(cv, 4.3f, -37f, open, L.iris)

        if (L.style == 0) {
            oval(cv, -4.6f, -34.4f, 4.6f, -31.6f, L.hair)
            line(cv, -6.7f, -41.2f, -2.1f, -42.4f, 1.5f, L.hair)
            line(cv, 2.1f, -42.4f, 6.7f, -41.2f, 1.5f, L.hair)
            circ(cv, -10.6f, -42f, 3.8f, L.hair)
            circ(cv, 10.6f, -42f, 3.8f, L.hair)
            oval(cv, -5f, -50f, -1f, -47f, Color.argb(70, 255, 255, 255))
        } else {
            p.style = Paint.Style.STROKE; p.strokeWidth = 0.9f; p.strokeCap = Paint.Cap.ROUND; p.color = rgb(160, 80, 84)
            rf.set(-2f, -34.2f, 2f, -30.6f)
            cv.drawArc(rf, 15f, 150f, false, p)
            fill(L.hair)
            rf.set(-11.8f, -51.8f, 11.8f, -28.2f)
            cv.drawArc(rf, 180f, 180f, false, p)
            path.reset()
            path.moveTo(-11.6f, -40.5f); path.lineTo(-9f, -37.8f); path.lineTo(-6.6f, -40.5f); path.lineTo(-4.3f, -39.6f)
            path.lineTo(-2.4f, -40.5f); path.lineTo(0f, -37.8f); path.lineTo(2.4f, -40.5f); path.lineTo(4.3f, -39.6f)
            path.lineTo(6.6f, -40.5f); path.lineTo(9f, -37.8f); path.lineTo(11.6f, -40.5f); path.close()
            cv.drawPath(path, p)
            when (L.style) {
                1 -> {
                    circ(cv, 0f, -53f, 5.2f, L.hair)
                    ring(cv, -4.3f, -37f, 3.3f, 0.7f, rgb(90, 70, 60))
                    ring(cv, 4.3f, -37f, 3.3f, 0.7f, rgb(90, 70, 60))
                    line(cv, -1f, -37f, 1f, -37f, 0.7f, rgb(90, 70, 60))
                }
                2 -> {
                    fill(L.hair)
                    path.reset()
                    path.moveTo(-8f, -50f); path.lineTo(-5.5f, -57f); path.lineTo(-2.5f, -51.2f); path.lineTo(0.5f, -58f)
                    path.lineTo(3.2f, -51.2f); path.lineTo(6.5f, -56f); path.lineTo(8.2f, -49.5f); path.close()
                    cv.drawPath(path, p)
                }
                3 -> {
                    rrect(cv, -12.2f, -42f, -8.4f, -27f, 1.8f, L.hair)
                    rrect(cv, 8.4f, -42f, 12.2f, -27f, 1.8f, L.hair)
                    tri(cv, 8.5f, -49.5f, 4.5f, -52.5f, 4.5f, -46.5f, rgb(220, 60, 70))
                    tri(cv, 8.5f, -49.5f, 12.5f, -52.5f, 12.5f, -46.5f, rgb(220, 60, 70))
                    circ(cv, 8.5f, -49.5f, 1.5f, rgb(240, 90, 100))
                }
            }
        }
        cv.restore()
    }

    // ---------------------------------------------------------------- animals

    private fun cat(cv: Canvas, a: Actor, px: Float, py: Float, s: Float) {
        val orange = rgb(232, 150, 70)
        val dk = rgb(196, 110, 46)
        val ink = rgb(36, 28, 44)
        cv.save()
        cv.translate(px, py)
        cv.scale(s * a.dir, s)
        oval(cv, -9f, -1.5f, 9f, 1.5f, Color.argb(55, 0, 0, 0))
        if (a.act == 12 && !a.moving) {
            oval(cv, -9f, -9f, 9f, 0f, orange)
            circ(cv, 6f, -5.5f, 5f, orange)
            tri(cv, 3f, -9f, 4f, -13.5f, 6.5f, -9.5f, orange)
            tri(cv, 7f, -9.5f, 9.5f, -13.5f, 10f, -8f, orange)
            line(cv, 3.8f, -5.8f, 5.6f, -5.8f, 0.8f, ink)
            line(cv, 7.4f, -5.8f, 9.2f, -5.8f, 0.8f, ink)
            line(cv, -4f, -7f, -2f, -2f, 1f, dk)
            p.style = Paint.Style.FILL; p.color = Color.argb(200, 255, 255, 255); p.textSize = 6f
            cv.drawText("z", 10f, -12f - (clock % 2f) * 3f, p)
        } else {
            val mv = a.moving
            val sw = if (mv) sin(a.phase * 8f) else 0f
            cv.translate(0f, if (mv) -abs(sw) * 0.8f else 0f)
            line(cv, -5f, -3f, -5f + sw * 2.4f, 0f, 1.8f, dk)
            line(cv, 4f, -3f, 4f - sw * 2.4f, 0f, 1.8f, dk)
            oval(cv, -8f, -10f, 7f, -2.5f, orange)
            line(cv, -3f, -9.5f, -3f, -6f, 1f, dk)
            line(cv, 0f, -9.8f, 0f, -6f, 1f, dk)
            p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f; p.strokeCap = Paint.Cap.ROUND; p.color = orange
            path.reset(); path.moveTo(-7f, -7f); path.quadTo(-14f, -9f, -12f + sin(clock * 2.2f) * 3f, -17f)
            cv.drawPath(path, p)
            circ(cv, 9f, -11.5f, 5f, orange)
            tri(cv, 5.5f, -15f, 6.5f, -20f, 9f, -16f, orange)
            tri(cv, 9.5f, -16f, 12f, -20f, 13f, -14.5f, orange)
            circ(cv, 8f, -12f, 1.1f, ink)
            circ(cv, 11.5f, -12f, 1.1f, ink)
            circ(cv, 7.7f, -12.4f, 0.45f, Color.WHITE)
            circ(cv, 11.2f, -12.4f, 0.45f, Color.WHITE)
            circ(cv, 13.6f, -10.5f, 0.8f, rgb(240, 130, 150))
        }
        cv.restore()
    }

    private fun dog(cv: Canvas, a: Actor, px: Float, py: Float, s: Float) {
        val brown = rgb(176, 124, 80)
        val dk = rgb(120, 80, 52)
        val ink = rgb(36, 28, 44)
        val sw = if (a.moving) sin(a.phase * 8f) else 0f
        cv.save()
        cv.translate(px, py)
        cv.scale(s * a.dir, s)
        oval(cv, -11f, -1.5f, 11f, 1.5f, Color.argb(55, 0, 0, 0))
        cv.translate(0f, if (a.moving) -abs(sw) * 1.2f else 0f)
        line(cv, -6f, -4f, -6f + sw * 3f, 0f, 2f, dk)
        line(cv, -2f, -4f, -2f - sw * 3f, 0f, 2f, dk)
        line(cv, 3f, -4f, 3f + sw * 3f, 0f, 2f, dk)
        line(cv, 6f, -4f, 6f - sw * 3f, 0f, 2f, dk)
        oval(cv, -10f, -12f, 8f, -3f, brown)
        line(cv, -10f, -10f, -14f, -14f + sin(clock * 14f) * 3f, 2.2f, brown)
        circ(cv, 11f, -14f, 6f, brown)
        oval(cv, 13f, -14f, 19f, -9f, rgb(222, 190, 150))
        circ(cv, 18.4f, -12.6f, 1.2f, ink)
        oval(cv, 6.5f, -20f, 11f, -10f, dk)
        circ(cv, 11.5f, -15.8f, 1.2f, ink)
        circ(cv, 11.1f, -16.3f, 0.5f, Color.WHITE)
        cv.restore()
    }

    private fun chicken(cv: Canvas, a: Actor, px: Float, py: Float, s: Float) {
        val body = when (a.kind) {
            6 -> rgb(250, 248, 240)
            7 -> rgb(222, 180, 120)
            else -> rgb(170, 110, 70)
        }
        val orange = rgb(240, 160, 50)
        val sw = if (a.moving) sin(a.phase * 8f) else 0f
        val peck = if (a.act == 13 && !a.moving) max(0f, sin(clock * 6f + a.kind)) else 0f
        cv.save()
        cv.translate(px, py)
        cv.scale(s * a.dir, s)
        oval(cv, -6f, -1f, 6f, 1.2f, Color.argb(50, 0, 0, 0))
        line(cv, -1.5f, -3f, -1.5f + sw * 1.8f, 0f, 0.9f, orange)
        line(cv, 1.5f, -3f, 1.5f - sw * 1.8f, 0f, 0.9f, orange)
        tri(cv, -4f, -6f, -8f, -10f, -4.5f, -3.5f, body)
        oval(cv, -5f, -9f, 5f, -2f, body)
        val hx = 6f + peck * 2f
        val hy = -11f + peck * 5f
        circ(cv, hx, hy, 2.8f, body)
        circ(cv, hx, hy - 3f, 1.3f, rgb(220, 50, 50))
        tri(cv, hx + 2.6f, hy - 0.6f, hx + 5.2f, hy + 0.2f, hx + 2.6f, hy + 1f, orange)
        circ(cv, hx + 0.8f, hy - 0.5f, 0.6f, rgb(36, 28, 44))
        cv.restore()
    }
}
