package com.example.weatherwall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Draws the weather over a base picture. Shared by the live wallpaper, the in-app preview and the
 * still wallpaper. Rain styles: glass (drops on frosted glass), streaks (falling lines),
 * mixed (both) and splash (falling lines + ripples). The amount of rain follows [configure]'s level.
 *
 * Call [step] once per frame, then [draw]. Not thread-safe: use from one thread.
 */
class WeatherRenderer(private val dens: Float) {
    var w = 0
        private set
    var h = 0
        private set

    private var base: Bitmap? = null
    private var frost: Bitmap? = null
    private var cond = "clear"
    private var style = "glass"
    private var k = 0.5f
    private var wind = 0.2f
    private var east = 0f
    private var xMin = 0f
    private var xRng = 0f

    private var glassOn = false
    private var streaksOn = false
    private var ripplesOn = false
    private var stormOn = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gp = Paint(Paint.FILTER_BITMAP_FLAG)
    private val mist = Paint()
    private val rimDark = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.BLACK }
    private val rimLight = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
    private val hl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val path = Path()
    private val rect = RectF()
    private val dst = Rect()

    private var flash = 0
    private var fogShift = 0f

    /** Called when lightning strikes, with how far it is (0 close .. 1 far): lets the app play thunder after a delay. */
    var onThunder: ((Float) -> Unit)? = null
    /** Lightning strikes by themselves in a storm (the preview button can still force one). */
    var lightning = true

    /** Home screen: nothing moves, the last picture of the weather stays. */
    var still = false
        set(v) {
            field = v
            earth?.still = v
            if (v) flash = 0
        }

    /** When set, the farm story is drawn instead of the base picture (the weather is still drawn over it). */
    var farm: FarmScene? = null
        set(v) {
            field = v
            v?.setTint(tDark, tWarm, tDawn)
            v?.setWeather(cond, k, wind)
        }

    /** When set, the Earth seen from space is drawn instead of everything else (the weather shows in its clouds). */
    var earth: EarthScene? = null
        set(v) {
            field = v
            v?.still = still
            v?.setWeather(cond, k, wind)
        }

    /** Battery saver: half the particles. */
    var lite = false
        set(v) {
            if (field != v) {
                field = v
                reset()
            }
        }
    private val q get() = if (lite) 0.5f else 1f
    private val boltPath = Path()
    private val branchPath = Path()

    // time of day
    private var tDark = 0f
    private var tWarm = 0f
    private var tDawn = true
    private val warmP = Paint()

    // dust
    private var dustPts = FloatArray(0)

    // snow
    private var n = 0
    private var px = FloatArray(0)
    private var py = FloatArray(0)
    private var pv = FloatArray(0)
    private var pl = FloatArray(0)
    private var ph = FloatArray(0)

    // glass: still beads
    private var nb = 0
    private var bx = FloatArray(0)
    private var by = FloatArray(0)
    private var br = FloatArray(0)
    private var bage = FloatArray(0)
    private var blife = FloatArray(0)

    // glass: running drops
    private var nr = 0
    private var rx = FloatArray(0)
    private var ry = FloatArray(0)
    private var rr = FloatArray(0)
    private var rv = FloatArray(0)
    private var rt = FloatArray(0)
    private var rs = FloatArray(0)
    private var rtm = IntArray(0)
    private var rdead = IntArray(0)
    private var gv = 1f

    // streaks
    private class Layer(
        val n: Int, val speed: Float, val len: Float, val alpha: Int, val width: Float,
        xMin: Float, xRange: Float, h: Int
    ) {
        val x = FloatArray(n) { xMin + Random.nextFloat() * xRange }
        val y = FloatArray(n) { Random.nextFloat() * (h + len) - len }
        val v = FloatArray(n) { speed * (0.85f + Random.nextFloat() * 0.3f) }
        val pts = FloatArray(n * 4)
    }

    private var layers: Array<Layer> = emptyArray()
    private var slant = 0.2f
    private var gloomA = 0
    private var beadScale = 1f

    // ripples
    private var nrp = 0
    private var kx = FloatArray(0)
    private var ky = FloatArray(0)
    private var kage = FloatArray(0)
    private var klife = FloatArray(0)
    private var kmax = FloatArray(0)
    private var spawnRate = 0f

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun eff() = if (cond == "storm") maxOf(k, 0.6f) else k

    /**
     * Picks a value for the current rain class: [d] drizzle, [r] rain, [hv] heavy rain, [s] thunderstorm.
     * Between classes it blends smoothly, so the look follows the level but each class stays clearly different.
     */
    private fun a(d: Float, r: Float, hv: Float, s: Float): Float {
        if (stormOn) return s
        val e = k
        return when {
            e <= 0.15f -> d
            e <= 0.46f -> lerp(d, r, (e - 0.15f) / 0.31f)
            e <= 0.84f -> lerp(r, hv, (e - 0.46f) / 0.38f)
            else -> hv
        }
    }

    // ---------------------------------------------------------------- setup

    fun resize(width: Int, height: Int) {
        w = width
        h = height
        dst.set(0, 0, w, h)
        dropFrost()
        buildWarm()
        reset()
    }

    /** The caller owns [b] and must call setBase(null) before recycling it. */
    fun setBase(b: Bitmap?) {
        base = b
        dropFrost()
    }

    /** Light of the moment: darker at night, a warm glow around sunrise (pink) and sunset (orange). */
    fun setTime(t: Fx.Tint) {
        farm?.setTint(t.dark, t.warm, t.dawn)
        val same = abs(t.dark - tDark) < 0.01f && abs(t.warm - tWarm) < 0.01f && t.dawn == tDawn
        if (same) return
        tDark = t.dark
        tWarm = t.warm
        tDawn = t.dawn
        buildWarm()
    }

    private fun buildWarm() {
        if (h == 0 || tWarm <= 0.01f) {
            warmP.shader = null
            return
        }
        val a = (tWarm * 110f).toInt().coerceIn(0, 255)
        val cols = if (tDawn)
            intArrayOf(Color.argb(0, 255, 170, 150), Color.argb(a / 4, 255, 170, 150), Color.argb(a, 255, 150, 100))
        else
            intArrayOf(Color.argb(a / 3, 120, 60, 130), Color.argb(a * 45 / 100, 255, 120, 60), Color.argb(a, 255, 90, 40))
        warmP.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), cols, floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }

    /** [wind01]: wind strength 0..1. [east]: -1..1, positive when the wind blows toward the right of the screen. */
    fun configure(cond: String, style: String, level: Float, wind01: Float = 0.2f, east: Float = 0f) {
        this.cond = cond
        this.style = if (farm != null && style == "glass") "streaks" else style
        this.k = level.coerceIn(0.05f, 1f)
        this.wind = wind01.coerceIn(0f, 1f)
        this.east = east.coerceIn(-1f, 1f)
        farm?.setWeather(cond, this.k, this.wind)
        earth?.setWeather(cond, this.k, this.wind)
        reset()
    }

    fun release() {
        dropFrost()
        base = null
        earth?.release()
    }

    /** Runs the simulation without drawing, so a still frame already has drops, trails and ripples. */
    fun warmUp(frames: Int) {
        repeat(frames) { step() }
        flash = 0
    }

    private fun dropFrost() {
        frost?.recycle()
        frost = null
    }

    private fun reset() {
        val rainy = cond == "rain" || cond == "storm"
        stormOn = cond == "storm"
        glassOn = rainy && (style == "glass" || style == "mixed")
        streaksOn = rainy && style != "glass"
        ripplesOn = rainy && style == "splash"
        flash = 0
        val e = eff()
        gloomA = if (rainy) a(12f, 38f, 78f, 118f).toInt() else 0
        beadScale = a(0.6f, 1f, 1.2f, 1.35f)

        val dustOn = cond == "dust"
        n = when (cond) {
            "snow" -> (lerp(50f, 320f, e) * q).toInt()
            "dust" -> (lerp(90f, 380f, e) * q).toInt()
            else -> 0
        }
        px = FloatArray(n) { Random.nextFloat() * w }
        py = FloatArray(n) { Random.nextFloat() * h }
        pv = FloatArray(n) { (if (dustOn) 2.5f + Random.nextFloat() * 4f else 1.2f + Random.nextFloat() * 3f) * dens }
        pl = FloatArray(n) { (if (dustOn) 5f + Random.nextFloat() * 14f else 1.5f + Random.nextFloat() * 3.5f) * dens }
        ph = FloatArray(n) { Random.nextFloat() * 6.28f }
        dustPts = if (dustOn) FloatArray(n * 4) else FloatArray(0)
        if (dustOn) {
            val ma = lerp(40f, 130f, e).toInt()
            mist.shader = LinearGradient(
                0f, h * 0.35f, 0f, h.toFloat(),
                Color.argb(0, 200, 160, 100), Color.argb(ma, 200, 160, 100), Shader.TileMode.CLAMP
            )
        }

        if (glassOn) initGlass(e)
        if (streaksOn) initStreaks(e)
        if (ripplesOn) initRipples(e)
    }

    private fun initGlass(e: Float) {
        val gs = if (style == "mixed") 0.7f else 1f
        nb = maxOf(12, (a(26f, 80f, 150f, 210f) * gs * q).toInt())
        nr = maxOf(2, (a(2f, 8f, 18f, 26f) * gs * q).toInt())
        gv = a(0.55f, 1f, 1.6f, 2.1f)
        bx = FloatArray(nb); by = FloatArray(nb); br = FloatArray(nb)
        bage = FloatArray(nb); blife = FloatArray(nb)
        rx = FloatArray(nr); ry = FloatArray(nr); rr = FloatArray(nr)
        rv = FloatArray(nr); rt = FloatArray(nr); rs = FloatArray(nr)
        rtm = IntArray(nr); rdead = IntArray(nr)
        for (i in 0 until nb) spawnBead(i, true)
        for (i in 0 until nr) spawnRunner(i, true)
    }

    private fun initStreaks(e: Float) {
        val total = a(90f, 230f, 470f, 640f) * (if (style == "mixed") 0.65f else 1f) * q
        val share = floatArrayOf(0.25f, 0.35f, 0.40f)
        val spd = floatArrayOf(0.45f, 0.7f, 1f)
        val lens = floatArrayOf(0.45f, 0.7f, 1f)
        val alp = intArrayOf(70, 110, 150)
        val wid = floatArrayOf(0.5f, 0.75f, 1f)
        val baseSpeed = a(11f, 19f, 30f, 38f) * dens
        val baseLen = a(16f, 30f, 50f, 62f) * dens
        val wScale = a(0.6f, 1f, 1.3f, 1.5f)
        val aScale = a(0.55f, 1f, 1.15f, 1.25f)
        // tilt follows the real wind: stronger wind = more slanted rain, leaning the way the wind blows
        val mag = (0.05f + 0.07f * e + 0.5f * wind + (if (stormOn) 0.06f else 0f)).coerceAtMost(0.8f)
        slant = if (east > 0.15f) -mag else mag
        val reach = abs(slant) * h
        xMin = if (slant < 0f) -reach else 0f
        xRng = w + reach
        layers = Array(3) { i ->
            Layer(
                maxOf(4, (total * share[i]).toInt()), baseSpeed * spd[i], baseLen * lens[i],
                (alp[i] * aScale).toInt().coerceIn(20, 255), dens * wid[i] * wScale, xMin, xRng, h
            )
        }
        val ma = a(34f, 28f, 80f, 105f).toInt().coerceIn(0, 255)
        mist.shader = LinearGradient(
            0f, h * 0.6f, 0f, h.toFloat(),
            Color.argb(0, 200, 215, 230), Color.argb(ma, 200, 215, 230), Shader.TileMode.CLAMP
        )
    }

    private fun initRipples(e: Float) {
        nrp = maxOf(4, (a(6f, 30f, 70f, 100f) * q).toInt())
        kx = FloatArray(nrp); ky = FloatArray(nrp); kmax = FloatArray(nrp); klife = FloatArray(nrp)
        kage = FloatArray(nrp) { -1f }
        spawnRate = a(0.1f, 0.8f, 2.4f, 3.6f)
    }

    private fun spawnBead(i: Int, initial: Boolean) {
        bx[i] = Random.nextFloat() * w
        by[i] = Random.nextFloat() * h
        val q = Random.nextFloat()
        br[i] = (1.5f + q * q * 5.5f) * dens * beadScale
        blife[i] = 300f + Random.nextFloat() * 600f
        bage[i] = if (initial) Random.nextFloat() * blife[i] else 0f
    }

    private fun spawnRunner(i: Int, initial: Boolean) {
        rx[i] = Random.nextFloat() * w
        ry[i] = Random.nextFloat() * h * (if (initial) 0.5f else 0.12f)
        rr[i] = (5f + Random.nextFloat() * 5f) * dens * beadScale
        rs[i] = ry[i]
        rv[i] = 0f
        rt[i] = 0f
        rtm[i] = 10 + Random.nextInt(40)
        rdead[i] = -1
    }

    private fun spawnRipple() {
        for (i in 0 until nrp) {
            if (kage[i] < 0f) {
                val depth = Random.nextFloat()
                kx[i] = Random.nextFloat() * w
                ky[i] = h * (0.72f + 0.26f * depth)
                kmax[i] = lerp(10f, 34f, depth) * dens * beadScale
                klife[i] = 22f + depth * 10f
                kage[i] = 0f
                return
            }
        }
    }

    // ---------------------------------------------------------------- simulation

    fun step() {
        val em = earth
        if (em != null) {
            em.onThunder = onThunder
            em.tick()
            return
        }
        if (still) return
        farm?.tick()
        when (cond) {
            "rain", "storm" -> {
                if (glassOn) glassStep()
                if (streaksOn) streakStep()
                if (ripplesOn) rippleStep()
                if (flash > 0) flash--
                else if (stormOn && lightning && Random.nextFloat() < 0.007f) strike()
            }
            "snow" -> snowStep()
            "dust" -> dustStep()
            "fog" -> {
                fogShift += 0.6f * dens
                if (fogShift > w) fogShift = 0f
            }
            else -> {}
        }
    }

    /** A lightning bolt now (also used by the preview button). */
    fun strike() {
        if (w == 0 || h == 0) return
        flash = 14
        buildBolt()
        onThunder?.invoke(Random.nextFloat())
    }

    private fun buildBolt() {
        boltPath.reset()
        branchPath.reset()
        var qx = w * (0.15f + 0.7f * Random.nextFloat())
        var qy = 0f
        val seg = 16
        val dy = h * (0.4f + 0.3f * Random.nextFloat()) / seg
        val branchAt = 4 + Random.nextInt(6)
        var ax = qx
        var ay = qy
        boltPath.moveTo(qx, qy)
        for (i in 1..seg) {
            qx += (Random.nextFloat() - 0.5f) * w * 0.10f
            qy += dy * (0.7f + Random.nextFloat() * 0.6f)
            boltPath.lineTo(qx, qy)
            if (i == branchAt) {
                ax = qx
                ay = qy
            }
        }
        val dir = if (Random.nextBoolean()) 1f else -1f
        branchPath.moveTo(ax, ay)
        for (i in 0 until 7) {
            ax += dir * w * (0.02f + 0.04f * Random.nextFloat())
            ay += dy * (0.5f + Random.nextFloat() * 0.6f)
            branchPath.lineTo(ax, ay)
        }
    }

    private fun dustDir() = if (east < -0.15f) -1f else 1f

    private fun dustStep() {
        val d = dustDir()
        val wf = w.toFloat()
        val hf = h.toFloat()
        val push = 0.6f + wind * 2.2f + k
        fogShift += (0.5f + wind * 3f) * dens
        if (fogShift > wf * 1.4f) fogShift = 0f
        for (i in 0 until n) {
            ph[i] += 0.05f
            px[i] += d * pv[i] * push
            py[i] += sin(ph[i]) * 0.5f * dens
            if (d > 0f && px[i] > wf + pl[i]) {
                px[i] = -pl[i]
                py[i] = Random.nextFloat() * hf
            } else if (d < 0f && px[i] < -pl[i]) {
                px[i] = wf + pl[i]
                py[i] = Random.nextFloat() * hf
            }
        }
    }

    private fun glassStep() {
        val hf = h.toFloat()
        for (i in 0 until nb) {
            bage[i] += 1f
            if (bage[i] > blife[i] + 30f) spawnBead(i, false)
        }
        for (i in 0 until nr) {
            if (rdead[i] >= 0) {
                rdead[i]++
                if (rdead[i] >= 60) spawnRunner(i, false)
                continue
            }
            rtm[i]--
            if (rtm[i] <= 0) {
                if (rt[i] > 0f) {
                    rt[i] = 0f
                    rtm[i] = 10 + Random.nextInt(50)
                } else {
                    rt[i] = (1.2f + Random.nextFloat() * 3.2f) * dens * gv
                    rtm[i] = 15 + Random.nextInt(60)
                }
            }
            rv[i] += (rt[i] - rv[i]) * 0.2f
            ry[i] += rv[i]
            rx[i] += (Random.nextFloat() - 0.5f) * 0.25f * dens
            if (ry[i] > hf + rr[i]) rdead[i] = 0
        }
    }

    private fun streakStep() {
        val hf = h.toFloat()
        for (l in layers) {
            for (i in 0 until l.n) {
                l.x[i] -= slant * l.v[i]
                l.y[i] += l.v[i]
                if (l.y[i] - l.len > hf) {
                    l.y[i] = -Random.nextFloat() * hf * 0.15f
                    l.x[i] = xMin + Random.nextFloat() * xRng
                }
            }
        }
    }

    private fun rippleStep() {
        var want = spawnRate
        while (want > 0f) {
            if (want >= 1f || Random.nextFloat() < want) spawnRipple()
            want -= 1f
        }
        for (i in 0 until nrp) {
            if (kage[i] >= 0f) {
                kage[i] += 1f
                if (kage[i] > klife[i]) kage[i] = -1f
            }
        }
    }

    private fun snowStep() {
        val hf = h.toFloat()
        for (i in 0 until n) {
            ph[i] += 0.04f
            py[i] += pv[i]
            px[i] += sin(ph[i]) * 1.2f * dens + (if (east > 0.15f) 1f else -1f) * wind * 2.5f * dens
            if (px[i] < -pl[i]) px[i] = w + pl[i]
            else if (px[i] > w + pl[i]) px[i] = -pl[i]
            if (py[i] > hf + pl[i]) {
                py[i] = -pl[i]
                px[i] = Random.nextFloat() * w
            }
        }
    }

    // ---------------------------------------------------------------- drawing

    /** Frosted copy of the picture: mostly blurred, slightly darkened. Built once per picture. */
    private fun ensureFrost() {
        if (frost != null || w == 0 || h == 0) return
        val b = base ?: return
        try {
            val f = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(f)
            val fp = Paint(Paint.FILTER_BITMAP_FLAG)
            c.drawBitmap(b, null, dst, fp)
            val small = Bitmap.createScaledBitmap(b, maxOf(1, w / 16), maxOf(1, h / 16), true)
            fp.alpha = 205
            c.drawBitmap(small, null, dst, fp)
            small.recycle()
            c.drawColor(Color.argb(45, 15, 25, 45))
            frost = f
        } catch (e: Throwable) {
        }
    }

    fun draw(cv: Canvas) {
        val earthScene = earth
        if (earthScene != null) {
            earthScene.draw(cv, w, h)
            return
        }
        val b = base
        val wf = w.toFloat()
        val hf = h.toFloat()
        val fm = farm
        if (glassOn && fm == null) ensureFrost()
        val fr = if (glassOn && fm == null) frost else null
        when {
            fm != null -> fm.draw(cv, w, h)
            fr != null -> cv.drawBitmap(fr, 0f, 0f, null)
            b != null -> cv.drawBitmap(b, null, dst, null)
            else -> cv.drawColor(Color.rgb(20, 30, 50))
        }
        when (cond) {
            "rain", "storm" -> {
                if (glassOn && fm == null && (b == null || fr == null)) return
                paint.style = Paint.Style.FILL
                if (gloomA > 0) {
                    paint.color = Color.argb(gloomA, 10, 20, 40)
                    cv.drawRect(0f, 0f, wf, hf, paint)
                }
                if (glassOn && fm == null && b != null) glassPaint(cv, b)
                if (streaksOn) streakPaint(cv)
                if (ripplesOn) ripplePaint(cv)
                if (streaksOn) cv.drawRect(0f, hf * 0.6f, wf, hf, mist)
            }
            "dust" -> {
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(lerp(45f, 135f, k).toInt(), 190, 150, 90)
                cv.drawRect(0f, 0f, wf, hf, paint)
                val d = dustDir()
                paint.color = Color.argb(lerp(20f, 60f, k).toInt(), 225, 190, 130)
                for (i in 0 until 3) {
                    val off = ((fogShift + i * wf / 3f) % (wf * 1.4f)) - wf * 0.2f
                    cv.drawCircle(if (d > 0f) off else wf - off, hf * (0.25f + 0.25f * i), wf * 0.6f, paint)
                }
                cv.drawRect(0f, hf * 0.35f, wf, hf, mist)
                for (i in 0 until n) {
                    val j = i * 4
                    dustPts[j] = px[i]
                    dustPts[j + 1] = py[i]
                    dustPts[j + 2] = px[i] - d * pl[i] * (0.6f + wind * 1.5f)
                    dustPts[j + 3] = py[i]
                }
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = maxOf(1f, 1.4f * dens)
                paint.color = Color.argb(lerp(70f, 150f, k).toInt(), 235, 205, 150)
                cv.drawLines(dustPts, 0, n * 4, paint)
                paint.style = Paint.Style.FILL
            }
            "snow" -> {
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(45, 255, 255, 255)
                cv.drawRect(0f, 0f, wf, hf, paint)
                paint.color = Color.argb(220, 255, 255, 255)
                for (i in 0 until n) cv.drawCircle(px[i], py[i], pl[i], paint)
            }
            "fog" -> {
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(110, 200, 205, 212)
                cv.drawRect(0f, 0f, wf, hf, paint)
                paint.color = Color.argb(40, 255, 255, 255)
                for (i in 0 until 3) {
                    val cx = ((fogShift + i * wf / 3f) % (wf * 1.4f)) - wf * 0.2f
                    cv.drawCircle(cx, hf * (0.25f + 0.25f * i), wf * 0.55f, paint)
                }
            }
            else -> {}
        }
        timePaint(cv)
        if (flash > 0 && stormOn) lightningPaint(cv)
    }

    /** Night darkening and the dawn/dusk glow, over everything except lightning. */
    private fun timePaint(cv: Canvas) {
        val wf = w.toFloat()
        val hf = h.toFloat()
        paint.style = Paint.Style.FILL
        if (tDark > 0.01f) {
            paint.color = Color.argb((tDark * 100f).toInt().coerceIn(0, 255), 8, 14, 42)
            cv.drawRect(0f, 0f, wf, hf, paint)
        }
        if (tWarm > 0.01f && warmP.shader != null) cv.drawRect(0f, 0f, wf, hf, warmP)
    }

    /** White flash (a quick double flicker) and the bolt itself. */
    private fun lightningPaint(cv: Canvas) {
        val a = when {
            flash >= 12 -> 1f
            flash >= 10 -> 0.3f
            flash >= 7 -> 0.9f
            else -> flash / 7f * 0.4f
        }
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((a * 120f).toInt().coerceIn(0, 255), 235, 240, 255)
        cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        if (flash >= 7) {
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeWidth = 10f * dens
            paint.color = Color.argb((a * 70f).toInt().coerceIn(0, 255), 170, 190, 255)
            cv.drawPath(boltPath, paint)
            paint.strokeWidth = 2.8f * dens
            paint.color = Color.argb((a * 255f).toInt().coerceIn(0, 255), 255, 255, 255)
            cv.drawPath(boltPath, paint)
            paint.strokeWidth = 5f * dens
            paint.color = Color.argb((a * 50f).toInt().coerceIn(0, 255), 170, 190, 255)
            cv.drawPath(branchPath, paint)
            paint.strokeWidth = 1.6f * dens
            paint.color = Color.argb((a * 230f).toInt().coerceIn(0, 255), 255, 255, 255)
            cv.drawPath(branchPath, paint)
            paint.style = Paint.Style.FILL
        }
    }

    private fun streakPaint(cv: Canvas) {
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.rgb(210, 228, 255)
        for (l in layers) {
            for (i in 0 until l.n) {
                val j = i * 4
                l.pts[j] = l.x[i] + slant * l.len
                l.pts[j + 1] = l.y[i] - l.len
                l.pts[j + 2] = l.x[i]
                l.pts[j + 3] = l.y[i]
            }
            paint.strokeWidth = l.width
            paint.alpha = l.alpha
            cv.drawLines(l.pts, 0, l.n * 4, paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun ripplePaint(cv: Canvas) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = maxOf(1f, dens * 1.2f)
        paint.color = Color.rgb(225, 238, 255)
        for (i in 0 until nrp) {
            if (kage[i] < 0f) continue
            val t = kage[i] / klife[i]
            val r = kmax[i] * t
            val a = 1f - t
            paint.alpha = (a * 150).toInt().coerceIn(0, 255)
            rect.set(kx[i] - r, ky[i] - r * 0.3f, kx[i] + r, ky[i] + r * 0.3f)
            cv.drawOval(rect, paint)
            if (t > 0.25f) {
                val r2 = r * 0.6f
                paint.alpha = (a * 80).toInt().coerceIn(0, 255)
                rect.set(kx[i] - r2, ky[i] - r2 * 0.3f, kx[i] + r2, ky[i] + r2 * 0.3f)
                cv.drawOval(rect, paint)
            }
        }
        paint.style = Paint.Style.FILL
    }

    private fun glassPaint(cv: Canvas, b: Bitmap) {
        val hf = h.toFloat()
        for (i in 0 until nb) {
            val age = bage[i]
            val a = minOf(1f, age / 15f) * (if (age > blife[i]) 1f - (age - blife[i]) / 30f else 1f)
            drop(cv, b, bx[i], by[i], br[i], a)
        }
        for (i in 0 until nr) {
            if (rdead[i] >= 0) {
                val f = 1f - rdead[i] / 60f
                if (f > 0f) trail(cv, b, rx[i], rs[i], hf, rr[i], f * 0.8f)
                continue
            }
            trail(cv, b, rx[i], rs[i], ry[i], rr[i], 0.9f)
            drop(cv, b, rx[i], ry[i], rr[i], 1f)
        }
    }

    /** A clear drop: shows the sharp picture inside a circle, with a dark top rim and bright bottom rim. */
    private fun drop(cv: Canvas, b: Bitmap, x: Float, y: Float, r: Float, a: Float) {
        if (a <= 0f) return
        cv.save()
        path.reset()
        path.addCircle(x, y, r, Path.Direction.CW)
        cv.clipPath(path)
        gp.alpha = (a * 255).toInt().coerceIn(0, 255)
        cv.drawBitmap(b, null, dst, gp)
        cv.restore()
        val sw = maxOf(1f, r * 0.18f)
        rect.set(x - r, y - r, x + r, y + r)
        rimDark.strokeWidth = sw
        rimDark.alpha = (a * 110).toInt().coerceIn(0, 255)
        cv.drawArc(rect, 190f, 160f, false, rimDark)
        rimLight.strokeWidth = sw
        rimLight.alpha = (a * 150).toInt().coerceIn(0, 255)
        cv.drawArc(rect, 10f, 160f, false, rimLight)
        hl.alpha = (a * 220).toInt().coerceIn(0, 255)
        cv.drawCircle(x - r * 0.38f, y - r * 0.42f, r * 0.2f, hl)
    }

    private fun trail(cv: Canvas, b: Bitmap, x: Float, y0: Float, y1: Float, r: Float, a: Float) {
        if (y1 <= y0 || a <= 0f) return
        cv.save()
        cv.clipRect(x - r * 0.28f, y0, x + r * 0.28f, y1)
        gp.alpha = (a * 255).toInt().coerceIn(0, 255)
        cv.drawBitmap(b, null, dst, gp)
        cv.restore()
    }
}
