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
        var ix = 0f          // indoor position (units from the house centre)
        var itx = 0f
        var idir = 1f
        var exiting = false
        var round = false    // goes out for an animal round after leaving the house
        var stage = 0        // animal round: 1 to coop, 2 at coop, 3 to kennel, 4 at kennel, 5 home
        val speed = when {
            kind < 4 -> 20f
            kind == 4 -> 28f
            kind == 5 -> 42f
            kind == 9 -> 9f
            else -> 11f
        }
    }

    private class Look(val skin: Int, val hair: Int, val top: Int, val bottom: Int, val iris: Int, val style: Int)

    // kinds: 0 grandpa, 1 grandma, 2 son, 3 son's wife, 4 cat, 5 dog, 6..8 chickens, 9 sheep (Eid al-Adha only)
    // more activities: 15 pet the dog, 16 splash in the pool, 18 pick fruit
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

    // indoor stations: x (units from the house centre), facing, activity
    // 20 stoke the fire, 21 cook, 22 set the table, 24 knit, 6 sit
    private fun st(x: Float, d: Float, act: Int) = floatArrayOf(x, d, act.toFloat())
    private val homeSpots = arrayOf(
        arrayOf(st(-33f, -1f, 20), st(-33f, -1f, 20), st(-24f, -1f, 6), st(-24f, -1f, 6)),
        arrayOf(st(38f, 1f, 21), st(38f, 1f, 21), st(24f, 1f, 22), st(-6f, -1f, 24)),
        arrayOf(st(-33f, -1f, 20), st(8f, 1f, 6), st(8f, 1f, 6), st(24f, 1f, 22)),
        arrayOf(st(24f, 1f, 22), st(38f, 1f, 21), st(-6f, -1f, 24), st(8f, 1f, 6))
    )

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
    private val actors = Array(10) { Actor(it) }
    private val order = ArrayList<Actor>(10)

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
    private var cut = 0f

    // seasonal events and little details
    private var event = 0          // 0 none, 1 Ramadan, 2 Eid al-Fitr, 3 Eid al-Adha
    private var newYear = false
    private var dayKey = 0
    private var crowKey = -1
    private var sheepOn = false
    private var rainbowT = 0f      // seconds of rainbow left after the rain stopped
    private var wet = 0f           // wet ground (puddles): grows in rain, dries slowly
    private var sndT = 6f
    private var ambT = 0f
    private var starT = 15f
    private var stX = 0f
    private var stY = 0f
    private var stAge = -1f
    private var fwT = 3f
    private val fwX = FloatArray(3)
    private val fwY = FloatArray(3)
    private val fwAge = FloatArray(3) { 9f }
    private val fwC = IntArray(3)
    private val poolX = 0.31f
    private val poolY = 0.84f

    /** Called with a [FarmSynth] sound kind (animal call, firework bang). Set by the app screens. */
    var onSound: ((Int) -> Unit)? = null

    /** Called a few times a second with the levels of the ambient layers: day, night, fire (0..1). */
    var onAmbient: ((Float, Float, Float) -> Unit)? = null   // 0 = solid front wall, 1 = open cutaway showing the room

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
        var ev = 0
        var ny = false
        try {
            val ld = java.time.LocalDate.now()
            val hd = java.time.chrono.HijrahDate.from(ld)
            val hm = hd.get(java.time.temporal.ChronoField.MONTH_OF_YEAR)
            val hdy = hd.get(java.time.temporal.ChronoField.DAY_OF_MONTH)
            ev = when {
                hm == 9 -> 1
                hm == 10 && hdy <= 3 -> 2
                hm == 12 && hdy in 9..13 -> 3
                else -> 0
            }
            ny = (ld.monthValue == 12 && ld.dayOfMonth == 31) || (ld.monthValue == 1 && ld.dayOfMonth == 1)
            dayKey = ld.year * 400 + ld.dayOfYear
        } catch (e: Throwable) {
        }
        event = ev
        newYear = ny
        val adha = ev == 3
        if (adha != sheepOn) {
            sheepOn = adha
            val sh = actors[9]
            if (adha) { sh.inside = false; sh.x = 0.3f; sh.y = 0.86f; sh.tx = sh.x; sh.ty = sh.y; sh.timer = 0.1f }
            else sh.inside = true
        }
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
        if ((cond == "rain" || cond == "storm") && c != "rain" && c != "storm" && c != "snow") rainbowT = 240f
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
                a.inside = false
                choose(a)
                a.x = a.tx
                a.y = a.ty
                a.inside = a.wantHide
                if (a.inside) { a.ix = 0f; a.itx = 0f; a.timer = 0.3f }
            }
            cut = if (actors.any { it.kind <= 4 && it.inside }) 1f else 0f
            lastMode = mode
        }
        if (mode != lastMode) {
            lastMode = mode
            for (a in actors) a.timer = rnd.nextFloat() * 6f
        }
        val run = if (mode == 1 && badNow) 1.6f else 1f
        for (a in actors) {
            if (a.kind == 9 && !sheepOn) { a.inside = true; a.moving = false; continue }
            a.timer -= dt
            if (a.timer <= 0f) choose(a)
            if (a.inside) {
                if (a.kind <= 4) indoorStep(a, dt) else a.moving = false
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
                if (a.act == 16) a.dir = if (a.kind == 2) 1f else -1f
                else if (a.act == 18) a.dir = -1f
                if (a.stage == 1 || a.stage == 3) {
                    a.stage++
                    a.timer = 4f + rnd.nextFloat() * 2.5f
                    onSound?.invoke(if (a.stage == 2) FarmSynth.CLUCK else FarmSynth.BARK)
                }
                if (a.wantHide) {
                    a.inside = true
                    if (a.kind <= 4) { a.ix = 0f; a.itx = 0f; a.stage = 0; a.exiting = false; a.timer = 0.6f }
                }
            }
        }
        val tgt = if (actors.any { it.kind <= 4 && it.inside }) 1f else 0f
        cut += (tgt - cut).coerceIn(-dt * 3f, dt * 3f)
        details(dt)
    }

    private fun iftarNow() = event == 1 && minute in sunset..(sunset + 90)

    /** Slow things: wet ground, rainbow, shooting stars, fireworks, and the farm's sounds. */
    private fun details(dt: Float) {
        val raining = cond == "rain" || cond == "storm"
        wet += ((if (raining) 1f else 0f) - wet).coerceIn(-dt / 240f, dt / 40f)
        if (rainbowT > 0f) rainbowT -= dt
        val calmNight = dark > 0.7f && !badNow && ov < 0.3f
        if (calmNight) {
            starT -= dt
            if (starT <= 0f) {
                starT = 14f + rnd.nextFloat() * 30f
                stAge = 0f
                stX = 0.25f + 0.5f * rnd.nextFloat()
                stY = 0.05f + 0.15f * rnd.nextFloat()
            }
        }
        if (stAge >= 0f) { stAge += dt; if (stAge > 0.8f) stAge = -1f }
        // fireworks on Eid and New Year's nights
        val show = (event == 2 || event == 3 || newYear) && dark > 0.55f && !badNow && ov < 0.4f
        fwT -= dt
        if (show && fwT <= 0f) {
            fwT = 2.5f + rnd.nextFloat() * 4f
            for (i in 0 until 3) if (fwAge[i] > 2f) {
                fwX[i] = 0.15f + 0.7f * rnd.nextFloat()
                fwY[i] = 0.10f + 0.20f * rnd.nextFloat()
                fwAge[i] = -0.7f
                fwC[i] = when (rnd.nextInt(5)) {
                    0 -> rgb(255, 120, 110)
                    1 -> rgb(255, 214, 100)
                    2 -> rgb(120, 220, 255)
                    3 -> rgb(170, 255, 140)
                    else -> rgb(230, 150, 255)
                }
                break
            }
        }
        for (i in 0 until 3) {
            if (fwAge[i] > 2f) continue
            val old = fwAge[i]
            fwAge[i] += dt
            if (old < 0f && fwAge[i] >= 0f) onSound?.invoke(FarmSynth.POP)
            if (fwAge[i] > 2f) fwAge[i] = 9f
        }
        // sounds
        sndT -= dt
        if (sndT <= 0f) {
            sndT = 7f + rnd.nextFloat() * 12f
            if (mode != 1 && dark < 0.5f) {
                val opts = ArrayList<Int>()
                if (actors.any { it.kind in 6..8 && !it.inside }) { opts.add(FarmSynth.CLUCK); opts.add(FarmSynth.CLUCK) }
                if (!actors[5].inside) opts.add(FarmSynth.BARK)
                if (!actors[4].inside) opts.add(FarmSynth.MEOW)
                if (sheepOn && !actors[9].inside) opts.add(FarmSynth.BAA)
                if (opts.isNotEmpty()) onSound?.invoke(opts[rnd.nextInt(opts.size)])
            }
        }
        if (crowKey != dayKey && mode != 1 && minute in sunrise..(sunrise + 90)) {
            crowKey = dayKey
            onSound?.invoke(FarmSynth.CROW)
        }
        ambT -= dt
        if (ambT <= 0f) {
            ambT = 0.3f
            val calm = !badNow && ov < 0.5f
            val dayAmb = if (calm) (1f - dark).coerceIn(0f, 1f) * (if (season == 3) 0.25f else 0.5f) else 0f
            val nightAmb = if (calm && season != 3 && cond != "snow") dark.coerceIn(0f, 1f) * 0.5f else 0f
            val stoking = actors.any { it.inside && it.act == 20 && !it.moving }
            onAmbient?.invoke(dayAmb, nightAmb, cut * (if (stoking) 0.75f else 0.5f))
        }
    }

    /** Walks an indoor actor to its station; at the door it steps back outside. */
    private fun indoorStep(a: Actor, dt: Float) {
        val d = a.itx - a.ix
        if (abs(d) > 0.8f) {
            val m = min(a.speed * 0.9f * dt, abs(d))
            a.ix += if (d > 0f) m else -m
            a.dir = if (d > 0f) 1f else -1f
            a.moving = true
            a.phase += dt * a.speed / 10f
        } else {
            a.moving = false
            a.ix = a.itx
            if (a.exiting) {
                a.exiting = false
                a.inside = false
                a.wantHide = false
                a.x = doorX
                a.y = doorY
                a.timer = 0.05f
                if (a.round) { a.round = false; startRound(a) }
            } else {
                a.dir = a.idir
            }
        }
    }

    private fun goPool(a: Actor) {
        a.tx = poolX + (if (a.kind == 2) -0.075f else 0.075f)
        a.ty = poolY + 0.012f
        a.act = 16
        a.timer = 6f + rnd.nextFloat() * 5f
    }

    private fun startRound(a: Actor) {
        a.stage = 1
        a.wantHide = false
        a.tx = coopX - 0.06f
        a.ty = coopY + 0.045f
        a.act = 2
        a.timer = 90f
    }

    private fun doRound(a: Actor) {
        when (a.stage) {
            2 -> { a.stage = 3; a.tx = kennelX + 0.065f; a.ty = kennelY + 0.04f; a.act = 15; a.timer = 90f }
            4 -> { a.stage = 5; a.tx = doorX; a.ty = doorY; a.wantHide = true; a.act = 0; a.timer = 90f }
            else -> a.timer = 90f
        }
    }

    private fun chooseIndoor(a: Actor) {
        val k = a.kind
        a.timer = 6f + rnd.nextFloat() * 7f
        a.exiting = false
        if (k == 4) {
            if (mode == 1) { a.itx = -50f; a.idir = 1f; a.act = 12 }
            else { a.exiting = true; a.itx = 0f; a.act = 0 }
            return
        }
        if (mode != 1 && !iftarNow() && rnd.nextFloat() < 0.5f) { a.exiting = true; a.itx = 0f; a.act = 0; return }
        if (k == 2 && mode == 1 && cond != "storm" && rnd.nextFloat() < 0.3f) {
            a.exiting = true; a.round = true; a.itx = 0f; a.act = 0
            return
        }
        val list = homeSpots[k]
        for (n in 0 until 4) {
            val sp = list[rnd.nextInt(list.size)]
            val busy = actors.any { it !== a && it.inside && it.kind <= 3 && abs(it.itx - sp[0]) < 11f }
            if (!busy) { a.itx = sp[0]; a.idir = sp[1]; a.act = sp[2].toInt(); return }
        }
        a.timer = 2.5f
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
        if (a.inside && k <= 4) { chooseIndoor(a); return }
        if (a.stage > 0) { doRound(a); return }
        when {
            k < 4 -> {
                if (mode == 1) {
                    a.wantHide = true
                    a.tx = doorX
                    a.ty = doorY
                    a.act = 0
                    return
                }
                a.wantHide = false
                if (mode == 2) {
                    if (season == 1 && k >= 2 && rnd.nextFloat() < 0.7f) { goPool(a); return }
                    a.tx = 0.19f + 0.05f * k
                    a.ty = 0.755f + 0.012f * k
                    a.act = 7
                    return
                }
                // some time indoors: the grandfather at the fire when it is cold, the women cooking at meal time
                val cold = season == 3 || snowAmt > 0.3f || dark > 0.3f
                val meal = minute in 650..790 || minute in 1000..1150
                val home = if (iftarNow()) 0.95f else when (k) {
                    0 -> if (cold) 0.4f else 0.1f
                    1 -> if (meal) 0.7f else 0.12f
                    3 -> if (meal) 0.5f else 0.1f
                    else -> 0f
                }
                if (rnd.nextFloat() < home) {
                    a.wantHide = true
                    a.tx = doorX
                    a.ty = doorY
                    a.act = 0
                    a.timer = 30f
                    return
                }
                if (k == 2 && rnd.nextFloat() < 0.3f) { startRound(a); return }
                // seasonal chores: splashing in the pool in summer, picking fruit in autumn
                if (season == 1 && k >= 2 && rnd.nextFloat() < 0.25f) { goPool(a); return }
                if (season == 2 && (k == 1 || k == 3) && rnd.nextFloat() < 0.3f) {
                    a.tx = 0.14f + 0.07f * (k - 1) / 2f
                    a.ty = 0.735f
                    a.act = 18
                    a.timer = 6f + rnd.nextFloat() * 4f
                    return
                }
                val list = spots[k]
                val sp = list[rnd.nextInt(list.size)]
                a.tx = sp[0]
                a.ty = sp[1]
                var act = sp[2].toInt()
                if (act == 1 && snowAmt > 0.3f) act = 8
                a.act = act
                a.timer = 4f + rnd.nextFloat() * 6f
            }
            k == 4 -> {
                if (mode == 1) {
                    a.wantHide = true
                    a.tx = doorX + 0.03f
                    a.ty = doorY
                    a.act = 0
                    return
                }
                a.wantHide = false
                when (mode) {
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
            k == 9 -> {
                if (mode == 1) {
                    a.wantHide = true
                    a.tx = coopX - 0.02f
                    a.ty = coopY + 0.03f
                    return
                }
                leave(a)
                a.wantHide = false
                a.tx = 0.22f + rnd.nextFloat() * 0.26f
                a.ty = 0.80f + rnd.nextFloat() * 0.12f
                a.act = if (rnd.nextFloat() > 0.3f) 13 else 0
                a.timer = 4f + rnd.nextFloat() * 6f
                if (sheepOn && rnd.nextFloat() < 0.25f) onSound?.invoke(FarmSynth.BAA)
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
        rainbow(cv)
        shootingStar(cv)
        clouds(cv)
        land(cv)
        birds(cv)
        tree(cv, 0.18f * W, 0.70f * H)
        kennel(cv)
        coop(cv)
        bench(cv)
        puddles(cv)
        pool(cv)
        harvest(cv)
        snowman(cv)
        house(cv)
        if (cut > 0.01f) room(cv)
        decor(cv)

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
                a.kind == 9 -> sheep(cv, a, px, py, s)
                else -> chicken(cv, a, px, py, s * 0.9f)
            }
        }
        fence(cv)
        butterflies(cv)

        if (dark > 0.02f) rect(cv, 0f, 0f, W, H, Color.argb((dark * 95f * (1f - 0.3f * moonLight)).toInt(), 8, 14, 42))
        if (moonLight > 0.05f) rect(cv, 0f, H * 0.5f, W, H, Color.argb((moonLight * 26f).toInt(), 150, 185, 255))
        lit(cv)
        smoke(cv)
        fireflies(cv)
        fireworks(cv)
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
            for (i in 0 until 6) circ(cv, x + (sin(i * 2.3f) * 30f) * u + sway, y - (52f + cos(i * 1.9f) * 20f) * u, 2.2f * u, rgb(226, 90, 50))
            for (i in 0 until 8) {
                val tt = ((clock * 0.12f + i * 0.125f) % 1f)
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
        val cx = W * 0.5f
        val hy = H * houseY
        if (cut > 0.02f) {
            // warm light from the fire and the stove falls over the whole room
            val k = cut * (0.3f + 0.7f * max(dark, ov))
            rect(cv, cx - 71f * u, hy - 62f * u, cx + 71f * u, hy - 1.5f * u, Color.argb((k * 40f).toInt(), 255, 170, 80))
            circ(cv, cx - 55f * u, hy - 20f * u, 22f * u, Color.argb((cut * 36f).toInt(), 255, 150, 60))
        }
        val on = dark > 0.3f || badNow || ov > 0.6f
        if (!on || cut > 0.5f) return
        val glow = Color.argb(55, 255, 210, 110)
        for (w in arrayOf(winL, winR)) {
            if (dark > 0.3f) circ(cv, (w.left + w.right) / 2f, (w.top + w.bottom) / 2f, 34f * u, Color.argb(24, 255, 200, 100))
            rect(cv, w.left, w.top, w.right, w.bottom, rgb(255, 220, 120))
            rect(cv, w.left, w.top, w.right, w.bottom, glow)
        }
        val fc = rgb(120, 78, 52)
        for (w in arrayOf(winL, winR)) {
            line(cv, (w.left + w.right) / 2f, w.top, (w.left + w.right) / 2f, w.bottom, 1.2f * u, fc)
            line(cv, w.left, (w.top + w.bottom) / 2f, w.right, (w.top + w.bottom) / 2f, 1.2f * u, fc)
        }
    }

    /** The open cutaway of the house: the room with the fire, the stove, the table, and whoever is inside. */
    private fun room(cv: Canvas) {
        val cx = W * 0.5f
        val hy = H * houseY
        val l = cx - 71f * u
        val r = cx + 71f * u
        val t = hy - 62f * u
        val b = hy - 1.5f * u
        val fl = b - 10f * u
        val wood = rgb(120, 78, 52)
        val alpha = (cut * 255f).toInt().coerceIn(0, 255)
        val layer = alpha < 250
        if (layer) cv.saveLayerAlpha(l - 6f * u, t - 6f * u, r + 6f * u, hy + 3f * u, alpha)

        // walls and floor
        rect(cv, l - 4f * u, t - 4f * u, r + 4f * u, b + 3f * u, wood)
        rect(cv, l, t, r, fl, rgb(240, 218, 176))
        var sx = l + 7f * u
        while (sx < r) { rect(cv, sx, t, sx + 1.3f * u, fl, rgb(232, 206, 162)); sx += 14f * u }
        rect(cv, l, fl - 14f * u, r, fl, rgb(200, 156, 112))
        rect(cv, l, fl - 15.2f * u, r, fl - 14f * u, wood)
        rect(cv, l, t, r, t + 3.5f * u, rgb(104, 68, 46))
        rect(cv, l, fl, r, b, rgb(158, 110, 74))
        line(cv, l, fl + 3.4f * u, r, fl + 3.4f * u, 0.6f * u, rgb(132, 90, 60))
        line(cv, l, fl + 6.8f * u, r, fl + 6.8f * u, 0.6f * u, rgb(132, 90, 60))
        oval(cv, cx - 63f * u, fl + 2.2f * u, cx - 30f * u, b - 0.6f * u, rgb(178, 86, 78))
        oval(cv, cx - 59f * u, fl + 3.4f * u, cx - 34f * u, b - 1.6f * u, rgb(216, 152, 98))

        // fireplace
        val stoke = actors.any { it.inside && it.act == 20 && !it.moving }
        rect(cv, cx - 69f * u, fl - 40f * u, cx - 41f * u, fl, rgb(152, 144, 136))
        var sy = fl - 34f * u
        while (sy < fl) { line(cv, cx - 69f * u, sy, cx - 41f * u, sy, 0.7f * u, rgb(120, 112, 106)); sy += 8f * u }
        rect(cv, cx - 71f * u, fl - 44f * u, cx - 39f * u, fl - 40f * u, wood)
        rrect(cv, cx - 63f * u, fl - 31f * u, cx - 47f * u, fl + 1f * u, 6f * u, rgb(44, 26, 22))
        line(cv, cx - 61f * u, fl - 2f * u, cx - 49f * u, fl - 5f * u, 3.2f * u, rgb(112, 72, 46))
        line(cv, cx - 60f * u, fl - 5f * u, cx - 50f * u, fl - 1.5f * u, 3.2f * u, rgb(96, 60, 40))
        val boost = if (stoke) 1.4f else 1f
        for (i in 0 until 3) {
            val fxm = cx + (-59f + i * 6f) * u
            val h = (11f + 4f * sin(clock * 9f + i * 2.1f)) * u * boost
            oval(cv, fxm - 3.8f * u, fl - 3f * u - h, fxm + 3.8f * u, fl - 1.5f * u, rgb(238, 108, 38))
            oval(cv, fxm - 2.2f * u, fl - 3f * u - h * 0.62f, fxm + 2.2f * u, fl - 1.8f * u, rgb(255, 204, 80))
        }
        if (stoke) for (i in 0 until 5) {
            val tt = (clock * 1.7f + i * 0.2f) % 1f
            circ(cv, cx - 55f * u + sin(i * 3f + clock * 2f) * 5f * u, fl - 10f * u - tt * 20f * u, 0.9f * u, Color.argb(((1f - tt) * 255f).toInt(), 255, 200, 80))
        }
        // log basket beside the fire
        oval(cv, cx - 43f * u, fl + 1.5f * u, cx - 36f * u, fl + 6.5f * u, rgb(170, 120, 70))
        line(cv, cx - 42f * u, fl + 2.5f * u, cx - 37f * u, fl + 2f * u, 2f * u, rgb(120, 80, 52))

        // picture on the wall
        rrect(cv, cx - 31f * u, t + 10f * u, cx - 17f * u, t + 22f * u, 1.2f * u, wood)
        rrect(cv, cx - 29.5f * u, t + 11.5f * u, cx - 18.5f * u, t + 20.5f * u, 0.8f * u, rgb(150, 190, 150))
        circ(cv, cx - 24f * u, t + 17f * u, 2.2f * u, rgb(240, 220, 120))

        // armchair
        rrect(cv, cx - 19f * u, fl - 20f * u, cx - 13f * u, fl + 5f * u, 2.5f * u, rgb(156, 72, 66))
        rrect(cv, cx - 33f * u, fl + 1f * u, cx - 13f * u, fl + 5.5f * u, 2f * u, rgb(176, 86, 78))
        rect(cv, cx - 31f * u, fl + 5.5f * u, cx - 29f * u, fl + 7.5f * u, wood)
        rect(cv, cx - 16f * u, fl + 5.5f * u, cx - 14f * u, fl + 7.5f * u, wood)

        // door and clock
        rect(cv, cx - 11f * u, fl - 38f * u, cx + 11f * u, fl + 2f * u, rgb(92, 58, 40))
        rect(cv, cx - 9f * u, fl - 36f * u, cx + 9f * u, fl + 2f * u, rgb(138, 90, 60))
        rect(cv, cx - 6f * u, fl - 32f * u, cx + 6f * u, fl - 18f * u, rgb(122, 78, 52))
        rect(cv, cx - 6f * u, fl - 14f * u, cx + 6f * u, fl - 2f * u, rgb(122, 78, 52))
        circ(cv, cx + 6.5f * u, fl - 17f * u, 1.3f * u, rgb(230, 200, 100))
        val cy = t + 11f * u
        circ(cv, cx, cy, 4.6f * u, wood)
        circ(cv, cx, cy, 3.8f * u, rgb(250, 246, 236))
        val mh = (minute % 60) / 60f * 6.2832f
        val hh = (minute % 720) / 720f * 6.2832f
        line(cv, cx, cy, cx + sin(mh) * 3.3f * u, cy - cos(mh) * 3.3f * u, 0.5f * u, rgb(50, 40, 40))
        line(cv, cx, cy, cx + sin(hh) * 2.1f * u, cy - cos(hh) * 2.1f * u, 0.7f * u, rgb(50, 40, 40))

        // window with curtains (shows the weather outside)
        val gl = mix(rgb(158, 206, 234), rgb(30, 42, 78), (dark * 0.9f).coerceAtMost(1f))
        val glr = mix(gl, rgb(110, 124, 140), ov * 0.6f)
        rect(cv, cx + 13f * u, t + 9f * u, cx + 35f * u, t + 31f * u, wood)
        rect(cv, cx + 15f * u, t + 11f * u, cx + 33f * u, t + 29f * u, glr)
        if (cond == "rain" || cond == "storm") for (i in 0 until 4) {
            val x = cx + (16.5f + i * 4.4f) * u
            val yy = t + 11f * u + ((clock * 24f + i * 5f) % 16f) * u
            line(cv, x, yy, x - 0.8f * u, yy + 3f * u, 0.5f * u, Color.argb(170, 200, 225, 255))
        }
        line(cv, cx + 24f * u, t + 11f * u, cx + 24f * u, t + 29f * u, 0.9f * u, wood)
        line(cv, cx + 15f * u, t + 20f * u, cx + 33f * u, t + 20f * u, 0.9f * u, wood)
        rect(cv, cx + 13f * u, t + 9f * u, cx + 17f * u, t + 31f * u, rgb(196, 92, 92))
        rect(cv, cx + 31f * u, t + 9f * u, cx + 35f * u, t + 31f * u, rgb(196, 92, 92))

        // stove with a pot
        rect(cv, cx + 63f * u, t, cx + 66f * u, fl - 24f * u, rgb(62, 60, 64))
        rect(cv, cx + 38f * u, fl - 42f * u, cx + 60f * u, fl - 40.5f * u, wood)
        rrect(cv, cx + 40f * u, fl - 47f * u, cx + 44f * u, fl - 42f * u, 1f * u, rgb(220, 150, 80))
        rrect(cv, cx + 46f * u, fl - 46f * u, cx + 50f * u, fl - 42f * u, 1f * u, rgb(120, 170, 110))
        rrect(cv, cx + 52f * u, fl - 47f * u, cx + 56f * u, fl - 42f * u, 1f * u, rgb(200, 90, 90))
        rrect(cv, cx + 46f * u, fl - 22f * u, cx + 68f * u, fl + 4f * u, 2f * u, rgb(84, 80, 84))
        rect(cv, cx + 45f * u, fl - 24.5f * u, cx + 69f * u, fl - 22f * u, rgb(46, 44, 48))
        rrect(cv, cx + 49f * u, fl - 13f * u, cx + 65f * u, fl + 1f * u, 1.5f * u, rgb(60, 58, 62))
        rrect(cv, cx + 52f * u, fl - 10f * u, cx + 62f * u, fl - 2f * u, 1f * u, Color.argb(220, 230, 120, 50))
        rrect(cv, cx + 49f * u, fl - 35f * u, cx + 59f * u, fl - 24.5f * u, 2f * u, rgb(156, 164, 174))
        rect(cv, cx + 48f * u, fl - 36f * u, cx + 60f * u, fl - 35f * u, rgb(120, 128, 138))
        for (i in 0 until 3) {
            val tt = (clock * 0.5f + i * 0.33f) % 1f
            circ(cv, cx + 54f * u + sin(tt * 5f + i) * 2f * u, fl - 38f * u - tt * 14f * u, (2f + 3f * tt) * u, Color.argb(((1f - tt) * 120f).toInt(), 245, 245, 248))
        }

        // stools
        for (sc in floatArrayOf(-6f, 8f)) {
            rrect(cv, cx + (sc - 5f) * u, fl + 1f * u, cx + (sc + 5f) * u, fl + 3.5f * u, 1f * u, rgb(170, 120, 78))
            line(cv, cx + (sc - 3.5f) * u, fl + 3.5f * u, cx + (sc - 4f) * u, fl + 8f * u, 1.1f * u, wood)
            line(cv, cx + (sc + 3.5f) * u, fl + 3.5f * u, cx + (sc + 4f) * u, fl + 8f * u, 1.1f * u, wood)
        }

        // the people (and the sleeping cat) inside
        for (a in actors) if (a.inside && a.kind == 4) cat(cv, a, cx + a.ix * u, b - 3f * u, u * 0.9f)
        for (a in actors) if (a.inside && a.kind <= 3) person(cv, a, cx + a.ix * u, b - 4f * u, u * 0.9f)

        // table, in front of whoever sits or stands behind it
        rrect(cv, cx + 12f * u, fl - 8f * u, cx + 38f * u, fl - 5.5f * u, 1f * u, rgb(182, 128, 82))
        rect(cv, cx + 14f * u, fl - 5.5f * u, cx + 36f * u, fl - 2f * u, rgb(232, 226, 236))
        rect(cv, cx + 14f * u, fl - 3.6f * u, cx + 36f * u, fl - 2.8f * u, rgb(206, 120, 120))
        rect(cv, cx + 14f * u, fl - 2f * u, cx + 16f * u, fl + 7f * u, wood)
        rect(cv, cx + 34f * u, fl - 2f * u, cx + 36f * u, fl + 7f * u, wood)
        oval(cv, cx + 16f * u, fl - 11f * u, cx + 23f * u, fl - 7.6f * u, Color.WHITE)
        oval(cv, cx + 17.2f * u, fl - 10.4f * u, cx + 21.8f * u, fl - 8.4f * u, rgb(224, 150, 80))
        rrect(cv, cx + 28f * u, fl - 14f * u, cx + 31.5f * u, fl - 7.8f * u, 1f * u, rgb(90, 140, 190))
        if (layer) cv.restore()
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


    // ---------------------------------------------------------------- seasonal events and details

    private fun rainbow(cv: Canvas) {
        if (rainbowT <= 0f || dark > 0.45f || ov > 0.4f) return
        val k = min(1f, rainbowT / 40f) * (1f - dark / 0.45f)
        val cx = W * 0.5f
        val cy = H * 0.60f
        val cols = intArrayOf(rgb(230, 70, 70), rgb(240, 150, 60), rgb(240, 220, 80), rgb(100, 190, 100), rgb(80, 150, 230), rgb(110, 90, 200))
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.BUTT
        p.strokeWidth = 5f * u
        for (i in cols.indices) {
            p.color = al(cols[i], (75f * k).toInt())
            val r = W * 0.62f - i * 5f * u
            rf.set(cx - r, cy - r, cx + r, cy + r)
            cv.drawArc(rf, 180f, 180f, false, p)
        }
        p.style = Paint.Style.FILL
    }

    private fun shootingStar(cv: Canvas) {
        if (stAge < 0f) return
        val tt = stAge / 0.8f
        val x = (stX + 0.35f * tt) * W
        val y = (stY + 0.18f * tt) * H
        val a = ((1f - tt) * 230f).toInt()
        val tl = 1f - tt * 0.5f
        line(cv, x - 36f * u * tl, y - 18f * u * tl, x, y, 1.3f * u, Color.argb(a, 255, 255, 255))
        circ(cv, x, y, 1.6f * u, Color.argb(a, 255, 255, 255))
    }

    private fun puddles(cv: Canvas) {
        if (wet < 0.05f) return
        val sky = mix(rgb(170, 200, 228), rgb(40, 56, 96), dark)
        for (i in 0 until 4) {
            val x = W * (0.20f + 0.22f * i + (if (i % 2 == 0) 0.02f else -0.02f))
            val y = H * (0.80f + 0.045f * ((i * 3) % 4))
            val w = (14f + 6f * (i % 3)) * u * wet
            oval(cv, x - w, y - w * 0.28f, x + w, y + w * 0.28f, al(sky, (150f * wet).toInt()))
            oval(cv, x - w * 0.6f, y - w * 0.14f, x + w * 0.5f, y + w * 0.05f, Color.argb((70f * wet).toInt(), 255, 255, 255))
        }
    }

    /** A paddling pool in the yard for hot summer days. */
    private fun pool(cv: Canvas) {
        if (season != 1 || badNow) return
        val x = poolX * W
        val y = poolY * H
        val w = 26f * u
        val h = 8.5f * u
        oval(cv, x - w - 2f * u, y - h + 2f * u, x + w + 2f * u, y + h + 4f * u, Color.argb(50, 0, 0, 0))
        oval(cv, x - w, y - h, x + w, y + h, rgb(236, 110, 110))
        oval(cv, x - w + 3f * u, y - h + 2.2f * u, x + w - 3f * u, y + h - 1.4f * u, rgb(96, 176, 232))
        val busy = actors.any { !it.inside && it.act == 16 && !it.moving }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.8f * u
        for (i in 0 until (if (busy) 4 else 2)) {
            val tt = (clock * 0.7f + i * 0.25f) % 1f
            p.color = Color.argb(((1f - tt) * 150f).toInt(), 255, 255, 255)
            rf.set(x - (w - 4f * u) * tt, y - (h - 2f * u) * tt, x + (w - 4f * u) * tt, y + (h - 2f * u) * tt)
            cv.drawOval(rf, p)
        }
        p.style = Paint.Style.FILL
    }

    /** A crate of the autumn harvest by the tree. */
    private fun harvest(cv: Canvas) {
        if (season != 2) return
        val x = 0.105f * W
        val y = 0.835f * H
        circ(cv, x - 7f * u, y - 9f * u, 5f * u, rgb(232, 128, 40))
        circ(cv, x + 3f * u, y - 10f * u, 5.5f * u, rgb(226, 110, 34))
        circ(cv, x + 10f * u, y - 8f * u, 4f * u, rgb(236, 150, 60))
        rect(cv, x - 7.6f * u, y - 15f * u, x - 6.4f * u, y - 13f * u, rgb(80, 130, 60))
        rect(cv, x + 2.4f * u, y - 16.5f * u, x + 3.6f * u, y - 14.5f * u, rgb(80, 130, 60))
        rrect(cv, x - 14f * u, y - 9f * u, x + 14f * u, y, 1.5f * u, rgb(150, 108, 70))
        line(cv, x - 14f * u, y - 4.5f * u, x + 14f * u, y - 4.5f * u, 0.8f * u, rgb(120, 84, 54))
    }

    private fun snowman(cv: Canvas) {
        if (snowAmt < 0.4f) return
        val x = 0.74f * W
        val y = 0.80f * H
        val sn = rgb(248, 250, 253)
        oval(cv, x - 12f * u, y - 2f * u, x + 12f * u, y + 2.5f * u, Color.argb(50, 0, 0, 0))
        circ(cv, x, y - 8f * u, 9f * u, sn)
        circ(cv, x, y - 21f * u, 6.5f * u, sn)
        circ(cv, x, y - 31f * u, 4.8f * u, sn)
        circ(cv, x - 1.8f * u, y - 32f * u, 0.7f * u, rgb(40, 40, 46))
        circ(cv, x + 1.8f * u, y - 32f * u, 0.7f * u, rgb(40, 40, 46))
        tri(cv, x, y - 30.5f * u, x + 6f * u, y - 29.5f * u, x, y - 28.8f * u, rgb(240, 130, 40))
        rect(cv, x - 4.4f * u, y - 36.6f * u, x + 4.4f * u, y - 35.2f * u, rgb(60, 56, 64))
        rect(cv, x - 3f * u, y - 41.5f * u, x + 3f * u, y - 36.6f * u, rgb(60, 56, 64))
        rect(cv, x - 5.5f * u, y - 26.6f * u, x + 5.5f * u, y - 25f * u, rgb(210, 70, 70))
        line(cv, x - 6f * u, y - 21f * u, x - 14f * u, y - 26f * u, 1.1f * u, rgb(110, 80, 60))
        line(cv, x + 6f * u, y - 21f * u, x + 14f * u, y - 26f * u, 1.1f * u, rgb(110, 80, 60))
    }

    /** Ramadan lanterns, Eid bunting and balloons on the house. */
    private fun decor(cv: Canvas) {
        if (event == 0) return
        val cx = W * 0.5f
        val hy = H * houseY
        if (event == 1) {
            val cols = intArrayOf(rgb(214, 70, 70), rgb(236, 180, 60), rgb(70, 170, 120), rgb(214, 70, 70), rgb(236, 180, 60))
            for (i in 0 until 5) {
                val lx = cx + (-70f + i * 35f) * u + sin(clock * 1.3f + i * 1.7f) * 1.5f * u * (0.5f + wind)
                val ly = hy - 62f * u + (6f + (i % 2) * 5f) * u
                line(cv, cx + (-70f + i * 35f) * u, hy - 66f * u, lx, ly, 0.6f * u, rgb(90, 70, 60))
                if (dark > 0.25f) circ(cv, lx, ly + 5f * u, 15f * u, Color.argb((dark * 50f).toInt(), 255, 200, 90))
                tri(cv, lx - 3.6f * u, ly, lx, ly - 3.6f * u, lx + 3.6f * u, ly, cols[i])
                rrect(cv, lx - 3.2f * u, ly, lx + 3.2f * u, ly + 9f * u, 1.4f * u, cols[i])
                rrect(cv, lx - 1.8f * u, ly + 1.8f * u, lx + 1.8f * u, ly + 7.4f * u, 1f * u, rgb(255, 232, 150))
                tri(cv, lx - 3.2f * u, ly + 9f * u, lx, ly + 12f * u, lx + 3.2f * u, ly + 9f * u, cols[i])
            }
        } else if (event == 2 || event == 3) {
            // bunting across the front of the house
            val cols = intArrayOf(rgb(236, 90, 90), rgb(250, 210, 80), rgb(90, 190, 130), rgb(90, 160, 235), rgb(250, 250, 250))
            val n = 14
            var px = cx - 92f * u
            var py = hy - 64f * u
            for (i in 1..n) {
                val tt = i / n.toFloat()
                val x = cx - 92f * u + 184f * u * tt
                val y = hy - 64f * u + sin(tt * 3.1416f) * 9f * u
                line(cv, px, py, x, y, 0.7f * u, rgb(90, 70, 60))
                val mx = (px + x) / 2f
                val my = (py + y) / 2f
                val sw = sin(clock * 2f + i) * 0.8f * u
                tri(cv, mx - 3.2f * u, my, mx + 3.2f * u, my, mx + sw, my + 7f * u, cols[i % cols.size])
                px = x
                py = y
            }
            // balloons tied by the door
            val bc = intArrayOf(rgb(236, 90, 90), rgb(250, 210, 80), rgb(90, 160, 235))
            for (i in 0 until 3) {
                val bx = cx + (24f + 7f * i) * u + sin(clock * 0.9f + i * 2f) * 2f * u
                val by = hy - (44f + 6f * i) * u + sin(clock * 1.2f + i) * 1.5f * u
                line(cv, cx + 24f * u, hy - 1f * u, bx, by + 7f * u, 0.5f * u, rgb(220, 220, 220))
                oval(cv, bx - 4.6f * u, by - 6f * u, bx + 4.6f * u, by + 6f * u, bc[i])
                oval(cv, bx - 2.6f * u, by - 4.2f * u, bx - 0.8f * u, by - 1.6f * u, Color.argb(120, 255, 255, 255))
            }
        }
    }

    private fun butterflies(cv: Canvas) {
        if (season >= 2 || dark > 0.25f || badNow || ov > 0.4f) return
        val cols = intArrayOf(rgb(255, 170, 60), rgb(120, 170, 255), rgb(255, 130, 170))
        for (i in 0 until 3) {
            val x = W * (0.30f + 0.22f * i) + sin(clock * 0.45f + i * 2.1f) * 40f * u
            val y = H * (0.79f + 0.04f * i) + sin(clock * 0.9f + i * 1.3f) * 14f * u + cos(clock * 1.7f + i) * 4f * u
            val fl = abs(sin(clock * 13f + i * 2f))
            val c = cols[i]
            oval(cv, x - 5f * u * fl - 0.5f * u, y - 3.5f * u, x, y + 1f * u, c)
            oval(cv, x, y - 3.5f * u, x + 5f * u * fl + 0.5f * u, y + 1f * u, c)
            oval(cv, x - 3.2f * u * fl - 0.4f * u, y, x, y + 3.5f * u, mix(c, Color.WHITE, 0.35f))
            oval(cv, x, y, x + 3.2f * u * fl + 0.4f * u, y + 3.5f * u, mix(c, Color.WHITE, 0.35f))
            line(cv, x, y - 2f * u, x, y + 3f * u, 0.9f * u, rgb(60, 50, 50))
        }
    }

    private fun fireworks(cv: Canvas) {
        for (i in 0 until 3) {
            val age = fwAge[i]
            if (age > 2f) continue
            val x = fwX[i] * W
            val y = fwY[i] * H
            val col = fwC[i]
            if (age < 0f) {
                val tt = 1f + age / 0.7f
                val ry = y + (1f - tt) * H * 0.35f
                circ(cv, x, ry, 1.5f * u, Color.argb(220, 255, 230, 160))
                line(cv, x, ry, x, ry + 14f * u, 1f * u, Color.argb(110, 255, 200, 120))
            } else {
                val q = 1f - min(age / 0.8f, 1f)
                val rr = 38f * u * (1f - q * q)
                val fade = (1f - age / 2f).coerceIn(0f, 1f)
                for (j in 0 until 16) {
                    val ang = j * 6.2832f / 16f
                    val sx = x + cos(ang) * rr
                    val sy = y + sin(ang) * rr + age * age * 9f * u
                    circ(cv, sx, sy, 3.4f * u, Color.argb((fade * 60f).toInt(), Color.red(col), Color.green(col), Color.blue(col)))
                    circ(cv, sx, sy, 1.6f * u, Color.argb((fade * 255f).toInt(), Color.red(col), Color.green(col), Color.blue(col)))
                }
                if (age < 0.4f) circ(cv, x, y, 14f * u * (1f - age / 0.4f), Color.argb(((1f - age / 0.4f) * 150f).toInt(), 255, 255, 235))
            }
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
        val sit = a.act == 6 || a.act == 7 || a.act == 24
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
                15 -> { fx = 14f; fy = -9f + sin(t * 5f) * 2f; bx = 8f; by = -16f }
                16 -> { bx = -8f; by = -14f; fx = 12f + 3f * sin(t * 4f); fy = -9f - 5f * abs(sin(t * 4f)) }
                18 -> { bx = -7f; by = -18f; fx = 8f + sin(t * 2f); fy = -45f + 2f * sin(t * 2.5f) }
                20 -> { bx = -8f; by = -14f; fx = 13f + 2.5f * sin(t * 2.2f); fy = -15f + 2f * sin(t * 2.2f + 1f) }
                21 -> { bx = -7f; by = -16f; fx = 12f + 2f * cos(t * 4f); fy = -22f + 1.5f * sin(t * 4f) }
                22 -> { bx = 9f; by = -19f; fx = 11f; fy = -20f + sin(t * 2f) }
                24 -> { bx = 6f; by = -18f + sin(t * 5f); fx = 9f; fy = -17f - sin(t * 5f) }
                else -> { bx = -8.5f + sin(t * 1.5f + a.kind) * 0.5f; fx = 8.5f - sin(t * 1.5f + a.kind) * 0.5f }
            }
        }
        // the son's animal round: an umbrella in the rain, a lantern in the dark
        val onRound = a.kind == 2 && a.stage > 0
        val umb = onRound && cond == "rain"
        val lamp = onRound && !umb && dark > 0.35f
        if (umb) { fx = 14f; fy = -26f } else if (lamp) { fx = 11f; fy = -19f }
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
            15 -> {
                val tt = (t * 1.2f) % 1f
                circ(cv, fx + 4f, fy - 6f - tt * 8f, 1.4f, Color.argb(((1f - tt) * 255f).toInt(), 240, 90, 120))
            }
            16 -> for (i in 0 until 5) {
                val tt = (t * 1.8f + i * 0.2f) % 1f
                circ(cv, fx + 4f + tt * 18f, fy - sin(tt * 3.1416f) * 14f + tt * 8f, 0.9f, rgb(130, 190, 240))
            }
            18 -> {
                oval(cv, 13f, -6f, 25f, 0f, rgb(170, 120, 70))
                circ(cv, 16f, -6f, 1.8f, rgb(220, 120, 40))
                circ(cv, 21f, -6.5f, 1.8f, rgb(230, 90, 60))
                circ(cv, fx, fy + 1f, 1.6f, rgb(226, 110, 50))
            }
            20 -> {
                line(cv, fx, fy, fx + 9f, fy + 4f, 1.4f, rgb(70, 66, 70))
                circ(cv, fx + 9.5f, fy + 4.3f, 1.2f, rgb(70, 66, 70))
            }
            21 -> {
                line(cv, fx, fy, fx + 3f, fy - 8f, 1.3f, rgb(150, 108, 70))
                circ(cv, fx + 3.4f, fy - 8.6f, 1.8f, rgb(150, 108, 70))
            }
            22 -> {
                oval(cv, fx - 4.5f, fy - 2f, fx + 4.5f, fy + 1f, Color.WHITE)
                circ(cv, fx, fy - 1.6f, 1.7f, rgb(224, 150, 80))
            }
            24 -> {
                line(cv, bx, by, fx + 5f, fy - 8f, 0.9f, rgb(150, 108, 70))
                line(cv, fx, fy, bx - 5f, by - 8f, 0.9f, rgb(150, 108, 70))
                circ(cv, 9f, -6f, 3f, rgb(210, 80, 90))
                line(cv, 9f, -8.5f, fx, fy, 0.5f, rgb(210, 80, 90))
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
        if (lamp) {
            circ(cv, fx, fy + 4f, 16f, Color.argb(34, 255, 210, 110))
            circ(cv, fx, fy + 4f, 8f, Color.argb(60, 255, 220, 130))
            line(cv, fx, fy, fx, fy + 2f, 0.9f, rgb(70, 60, 50))
            rrect(cv, fx - 2.6f, fy + 2f, fx + 2.6f, fy + 8f, 1f, rgb(255, 214, 110))
            rect(cv, fx - 3f, fy + 1.5f, fx + 3f, fy + 2.6f, rgb(70, 60, 50))
            rect(cv, fx - 3f, fy + 7.4f, fx + 3f, fy + 8.5f, rgb(70, 60, 50))
        }
        if (umb) {
            line(cv, fx, fy, fx, -66f, 1.1f, rgb(90, 70, 60))
            fill(rgb(214, 84, 84))
            rf.set(-12f, -78f, 28f, -54f)
            cv.drawArc(rf, 180f, 180f, true, p)
            line(cv, -12f, -66f, 28f, -66f, 1f, rgb(150, 50, 50))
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


    private fun sheep(cv: Canvas, a: Actor, px: Float, py: Float, s: Float) {
        val wool = rgb(246, 244, 238)
        val face = rgb(66, 56, 52)
        val sw = if (a.moving) sin(a.phase * 8f) else 0f
        val graze = a.act == 13 && !a.moving
        cv.save()
        cv.translate(px, py)
        cv.scale(s * a.dir, s)
        oval(cv, -13f, -1.5f, 13f, 1.5f, Color.argb(55, 0, 0, 0))
        cv.translate(0f, if (a.moving) -abs(sw) * 0.8f else 0f)
        line(cv, -6f, -7f, -6f + sw * 2.5f, 0f, 2f, face)
        line(cv, -2f, -7f, -2f - sw * 2.5f, 0f, 2f, face)
        line(cv, 3f, -7f, 3f + sw * 2.5f, 0f, 2f, face)
        line(cv, 7f, -7f, 7f - sw * 2.5f, 0f, 2f, face)
        circ(cv, -6f, -12f, 7f, wool)
        circ(cv, 0f, -13f, 8f, wool)
        circ(cv, 6f, -12f, 7f, wool)
        circ(cv, 0f, -8f, 7f, wool)
        val hx = 12f
        val hy = if (graze) -5f + sin(clock * 5f) * 0.8f else -13f
        oval(cv, hx - 4f, hy - 4f, hx + 5.5f, hy + 4f, face)
        tri(cv, hx - 3f, hy - 3f, hx - 8f, hy - 1f, hx - 3f, hy + 1f, face)
        circ(cv, hx + 1.5f, hy - 1f, 0.8f, Color.WHITE)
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
