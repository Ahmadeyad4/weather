package com.example.weatherwall

// earth-v9 (separate globe view for the lock screen and the home screen, glides between them when the phone is unlocked), earth-v8 (slanted view like a phone's Earth wallpaper, livelier day colours, glowing air, soft glare), earth-v7 (static globe, original zoom), earth-v5 (time preview),  earth-v4 (finer, softer lights): thin halo, 3 stars, dim night side, bigger tilted globe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The Earth seen from space, drawn pixel by pixel from real NASA Blue Marble pictures (assets/earth).
 *
 *  - The lit side follows the real sun: the day/night line moves with the clock, and the night side shows city lights.
 *  - The clouds drift slowly, and above the chosen city they follow the real weather (clear sky or overcast).
 *  - One tap flies the camera in to half of the globe, centred on the person's place, and marks it with a small
 *    pulsing dot. Another tap flies back out.
 *
 * Call [sync] first, then [setWeather], [tick] once per frame and [draw]. Single-threaded, except that the pictures
 * are decoded on a background thread the first time.
 */
class EarthScene {
    // ---------------------------------------------------------------- pictures
    private class Tex(val w: Int, val h: Int, val px: IntArray)

    @Volatile private var day: Tex? = null
    @Volatile private var night: Tex? = null
    @Volatile private var cloudW = 0
    @Volatile private var cloudH = 0
    @Volatile private var cloud: ByteArray? = null
    @Volatile private var loading = false
    @Volatile private var loaded = false

    /** Setting "earth_lights": false = the night side is the (sharper) day picture under a thin dark blue layer; true = adds the city lights. */
    @Volatile private var lights = false
    @Volatile private var nightLoading = false

    private fun decode(c: Context, name: String): Bitmap? = try {
        c.assets.open("earth/$name").use { BitmapFactory.decodeStream(it) }
    } catch (e: Throwable) { null }

    private fun decodeTex(c: Context, name: String): Tex? {
        val b = decode(c, name) ?: return null
        val a = IntArray(b.width * b.height)
        b.getPixels(a, 0, b.width, 0, 0, b.width, b.height)
        val t = Tex(b.width, b.height, a)
        b.recycle()
        return t
    }

    private fun load(c: Context) {
        val d = decode(c, "day.jpg")
        val n = if (lights) decode(c, "night.jpg") else null
        val cl = decode(c, "clouds.jpg")
        if (d != null) {
            val a = IntArray(d.width * d.height)
            d.getPixels(a, 0, d.width, 0, 0, d.width, d.height)
            day = Tex(d.width, d.height, a)
            d.recycle()
        }
        if (n != null) {
            val a = IntArray(n.width * n.height)
            n.getPixels(a, 0, n.width, 0, 0, n.width, n.height)
            night = Tex(n.width, n.height, a)
            n.recycle()
        }
        if (cl != null) {
            val a = IntArray(cl.width * cl.height)
            cl.getPixels(a, 0, cl.width, 0, 0, cl.width, cl.height)
            val b = ByteArray(a.size) { ((a[it] shr 8) and 0xFF).toByte() }
            cloudW = cl.width
            cloudH = cl.height
            cloud = b
            cl.recycle()
        }
        loaded = day != null
        loading = false
    }

    // ---------------------------------------------------------------- state
    private var userLat = Core.DEF_LAT.toDouble()
    private var userLon = Core.DEF_LON.toDouble()
    private var lite = false
    private var fixedSun = false

    /** 0 = whole globe, 1 = horizon (huge globe, curved edge on top), 2 = tilted close view of Europe and Africa at night. */
    private var view = 0
    private var camRoll = 0.0

    // One fixed view for both screens: clear on the lock screen, frosted on the home
    // screen so the icons stay readable. Unlocking only brings the fog in, the globe
    // itself does not move or change shape.
    private var viewFrom = 0
    private var morph = 1f          // 0 = still at viewFrom, 1 = arrived at view
    private var locked = false
    private var lockView = 0
    private var homeBlur = 0.55f   // 0..1, the home-screen fog the person chose
    private var homeDark = 0.30f   // 0..1, home-screen darkening, controlled separately
    private var blurNow = 0f        // the fog on screen right now, eased toward its target
    private var blurInit = false
    private var synced = false
    private val camA = DoubleArray(6)
    private val camB = DoubleArray(6)

    /** How long the glide takes: from or to the whole globe 0.6 s; between the horizon and the tilted view it is quicker. */
    private fun glideSecs(): Float = if (viewFrom != 0 && view != 0) 0.4f else 0.6f

    /** The one view both screens show. */
    private fun targetView() = lockView

    /** Clear on the lock screen, foggy on the home screen; the change fades with unlocking. */
    private fun blurTarget() = if (locked) 0f else homeBlur

    private fun retarget(nv: Int, animate: Boolean) {
        if (!animate) {
            if (view != nv || morph < 1f) {
                view = nv
                viewFrom = nv
                morph = 1f
                dirty = true
            }
            return
        }
        if (nv == view) return
        if (morph < 1f && nv == viewFrom) {
            // turned around half way: glide back smoothly
            viewFrom = view
            view = nv
            morph = 1f - morph
        } else {
            viewFrom = view
            view = nv
            morph = 0f
        }
        dirty = true
    }

    /** The phone went to the lock screen (false = unlocked, home screen).
     *  [animate]: ease the fog in or out instead of jumping. The globe stays put. */
    fun setLocked(l: Boolean, animate: Boolean) {
        locked = l
        retarget(targetView(), false)
        if (!animate || !blurInit) {
            blurNow = blurTarget()
            blurInit = true
        }
        dirty = true
    }

    /** Preview: set the home-screen fog directly while the slider moves. */
    fun setHomeBlur(v: Float) {
        homeBlur = v.coerceIn(0f, 1f)
        homeCacheKey = ""
        if (!locked) blurNow = homeBlur
        blurInit = true
        dirty = true
    }

    /** Preview: set the home-screen darkening directly while its slider moves. */
    fun setHomeDark(v: Float) {
        homeDark = v.coerceIn(0f, 1f)
        homeCacheKey = ""
        dirty = true
    }

    /** 0 = whole globe, 1 = zoomed in to half of it. */
    private var zoom = 0f
    private var zoomTarget = 0f
    private var clock = 0L
    private var t = 0f
    private var cloudShift = 0f

    // weather above the person's place: 0 clear, otherwise how overcast (0..1)
    private var overcast = 0f

    // sun
    private var sx = 1.0
    private var sy = 0.0
    private var sz = 0.0
    private var sunAt = 0L

    // camera of the last rendered globe picture
    private var camLat = 0.0
    private var camLon = 0.0
    private var camR = 1f
    private var camCx = 0f
    private var camCy = 0f

    /** Shifts the sun's clock (milliseconds); 0 = real time. Lets a preview show another hour of the day. */
    var timeOffsetMs = 0L
    private var forceReal = false

    /** Preview: shows the sun as it is at the person's place when the local solar time is [h] (0..24). */
    fun setLocalHour(h: Float) {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = System.currentTimeMillis()
        val utc = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0 + cal.get(Calendar.SECOND) / 3600.0
        var d = h - userLon / 15.0 - utc
        d = ((d % 24.0) + 24.0) % 24.0
        timeOffsetMs = (d * 3600000.0).toLong()
        forceReal = true
        sunAt = 0L
        dirty = true
    }

    /** Preview: back to the real time. */
    fun clearLocalHour() {
        timeOffsetMs = 0L
        forceReal = false
        sunAt = 0L
        dirty = true
    }

    fun isZoomed() = zoomTarget > 0.5f

    /** Called with the person's tap: flies in to the place, or back out to the whole globe. */
    fun toggleZoom() {
        zoomTarget = if (zoomTarget > 0.5f) 0f else 1f
        dirty = true
    }

    fun setTint(d: Float, w: Float, dw: Boolean) {}

    // live weather shown over the globe: rain, snow, storm (with lightning), fog and dust move on top of it
    private var wCond = "clear"
    private var wLevel = 0.5f
    private var wWind = 0.2f
    private var wEast = 0f
    private var flash = 0f          // how bright the sky is right now (0..1), follows the bolt's flicker
    private var boltT = 9f           // seconds since the last lightning bolt struck
    private var boltPending = false  // a new bolt shape has to be made before it is drawn
    private val boltPts = FloatArray(30)             // 15 points (x, y) of the main bolt, in globe units (-1..1)
    private val brPts = Array(2) { FloatArray(14) }  // two small branches, 7 points each
    private val boltPath = Path()
    private val brPath = Path()
    /** Thunder sound hook: called with 0..1 (how far) when a lightning bolt strikes in a storm. */
    var onThunder: ((Float) -> Unit)? = null

    private val maxP = 180
    private val pX = FloatArray(maxP)
    private val pY = FloatArray(maxP)
    private val pS = FloatArray(maxP)
    private val pR = FloatArray(maxP)
    private var pInit = false
    private val lineBuf = FloatArray(maxP * 4)
    private val clipPath = Path()

    fun setWeather(cond: String, level: Float, wind: Float) {
        wCond = cond
        wLevel = level.coerceIn(0.05f, 1f)
        wWind = wind.coerceIn(0f, 1f)
        // the grey cover above the person's place gets thicker as the weather gets heavier
        overcast = when (cond) {
            "rain" -> 0.55f + 0.35f * wLevel
            "snow" -> 0.60f + 0.30f * wLevel
            "storm" -> 0.85f + 0.10f * wLevel
            "fog" -> 0.65f
            "dust" -> 0.40f
            else -> 0f
        }
        dirty = true
    }

    private fun activeCount(): Int {
        val base = when (wCond) {
            "rain" -> 28 + 150 * wLevel
            "storm" -> 60 + 120 * wLevel
            "snow" -> 20 + 100 * wLevel
            else -> 0f
        }
        return (if (lite) base * 0.5f else base).toInt().coerceIn(0, maxP)
    }

    private fun stepWeather(dt: Float) {
        if (!pInit) {
            for (i in 0 until maxP) {
                pX[i] = Random.nextFloat() * 2f - 1f
                pY[i] = Random.nextFloat() * 2f - 1f
                pS[i] = 0.7f + 0.6f * Random.nextFloat()
                pR[i] = Random.nextFloat()
            }
            pInit = true
        }
        val n = activeCount()
        val slant = wEast * (0.15f + 0.5f * wWind)
        if (wCond == "rain" || wCond == "storm") {
            val fall = 1.7f * (0.8f + 0.6f * wLevel)
            for (i in 0 until n) {
                pY[i] += dt * fall * pS[i]
                pX[i] += dt * fall * pS[i] * slant
                if (pY[i] > 1f) { pY[i] -= 2f; pX[i] = Random.nextFloat() * 2f - 1f }
                if (pX[i] > 1f) pX[i] -= 2f else if (pX[i] < -1f) pX[i] += 2f
            }
        } else if (wCond == "snow") {
            for (i in 0 until n) {
                pY[i] += dt * 0.20f * pS[i]
                pX[i] += dt * (0.05f * sin(t * 0.8f + pR[i] * 6.28f) + wEast * 0.25f * wWind)
                if (pY[i] > 1f) { pY[i] -= 2f; pX[i] = Random.nextFloat() * 2f - 1f }
                if (pX[i] > 1f) pX[i] -= 2f else if (pX[i] < -1f) pX[i] += 2f
            }
        }
        if (boltT < 1f) boltT += dt
        flash = boltBrightness(boltT)
        if (wCond == "storm" && boltT >= 1f && Random.nextFloat() < dt * 0.25f) {
            boltT = 0f
            boltPending = true
            onThunder?.invoke(Random.nextFloat())
        }
    }

    /** Real lightning flickers: a bright flash, a short dip, a second flash, then it fades away. */
    private fun boltBrightness(x: Float): Float = when {
        x < 0.08f -> 1f
        x < 0.14f -> 0.25f
        x < 0.22f -> 0.9f
        x < 0.60f -> { val k = 1f - (x - 0.22f) / 0.38f; 0.6f * k * k }
        else -> 0f
    }

    /** Makes a new jagged bolt with two small branches, near the person's place when it is in view. */
    private fun makeBolt() {
        var sx0: Float
        var sy0: Float
        var len = 0.40f + 0.15f * Random.nextFloat()
        if (userScreen(posBuf) && camR > 1f) {
            sx0 = (posBuf[0] - camCx) / camR + (Random.nextFloat() - 0.5f) * 0.15f
            sy0 = (posBuf[1] - camCy) / camR - len
        } else {
            sx0 = (Random.nextFloat() - 0.5f) * 1.2f
            sy0 = -0.75f + 0.25f * Random.nextFloat()
        }
        var x = sx0
        var y = sy0
        var drift = 0f
        val n = 14
        val dy = len / n
        for (i in 0..n) {
            boltPts[i * 2] = x
            boltPts[i * 2 + 1] = y
            // a random walk that keeps its direction for a while, so the bolt zigzags instead of wobbling
            drift = drift * 0.55f + (Random.nextFloat() - 0.5f) * 0.075f
            x += drift
            y += dy * (0.8f + 0.4f * Random.nextFloat())
        }
        for (b in 0..1) {
            val from = 3 + Random.nextInt(7) + b * 2
            val i0 = from.coerceAtMost(n)
            var bx = boltPts[i0 * 2]
            var by = boltPts[i0 * 2 + 1]
            val side = if (Random.nextBoolean()) 1f else -1f
            var bd = side * (0.02f + 0.02f * Random.nextFloat())
            for (k in 0..6) {
                brPts[b][k * 2] = bx
                brPts[b][k * 2 + 1] = by
                bd += (Random.nextFloat() - 0.5f) * 0.03f
                bx += bd
                by += 0.022f * (0.7f + 0.6f * Random.nextFloat())
            }
        }
    }

    /** Screen position of the person's place; false when it is on the far side of the globe. */
    private fun userScreen(out: FloatArray): Boolean {
        val d2r = PI / 180.0
        val p0 = camLat * d2r
        val l0 = camLon * d2r
        val ulat = userLat * d2r
        val ulon = userLon * d2r
        val vx = cos(ulat) * cos(ulon)
        val vy = cos(ulat) * sin(ulon)
        val vz = sin(ulat)
        val depth = vx * cos(p0) * cos(l0) + vy * cos(p0) * sin(l0) + vz * sin(p0)
        if (depth <= 0.05) return false
        val xs = (vx * -sin(l0) + vy * cos(l0)).toFloat()
        val ys = (vx * (-sin(p0) * cos(l0)) + vy * (-sin(p0) * sin(l0)) + vz * cos(p0)).toFloat()
        val cq = cos(camRoll).toFloat()
        val sq = sin(camRoll).toFloat()
        out[0] = camCx + (xs * cq + ys * sq) * camR
        out[1] = camCy - (-xs * sq + ys * cq) * camR
        return true
    }

    private val posBuf = FloatArray(2)

    /** The moving weather, drawn over the globe and clipped to its round edge. */
    private fun drawWeather(cv: Canvas, w: Int) {
        val c = wCond
        if (c != "rain" && c != "storm" && c != "snow" && c != "fog" && c != "dust" && flash <= 0f) return
        val r = camR
        val dens = w / 540f
        cv.save()
        clipPath.reset()
        clipPath.addCircle(camCx, camCy, r * 0.985f, Path.Direction.CW)
        cv.clipPath(clipPath)
        paint.shader = null
        paint.style = Paint.Style.FILL
        val n = activeCount()
        when (c) {
            "rain", "storm" -> {
                val gl = 28f + 55f * wLevel + (if (c == "storm") 30f else 0f)
                cv.drawColor(Color.argb(gl.toInt(), 8, 16, 34))
                val slant = wEast * (0.15f + 0.5f * wWind)
                var k = 0
                for (i in 0 until n) {
                    val x = camCx + pX[i] * r
                    val y = camCy + pY[i] * r
                    val len = r * (0.05f + 0.05f * pS[i])
                    lineBuf[k++] = x; lineBuf[k++] = y
                    lineBuf[k++] = x + len * slant; lineBuf[k++] = y + len
                }
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = 1.4f * dens
                paint.color = Color.argb(135, 195, 215, 255)
                cv.drawLines(lineBuf, 0, k, paint)
                paint.style = Paint.Style.FILL
            }
            "snow" -> {
                cv.drawColor(Color.argb((20f + 25f * wLevel).toInt(), 150, 170, 200))
                paint.color = Color.argb(215, 255, 255, 255)
                for (i in 0 until n) {
                    cv.drawCircle(camCx + pX[i] * r, camCy + pY[i] * r, (1.2f + 1.6f * pR[i]) * dens, paint)
                }
            }
            "fog" -> {
                val a = 60f + 25f * sin(t * 0.35f)
                cv.drawColor(Color.argb(a.toInt(), 205, 215, 225))
            }
            "dust" -> {
                val a = 35f + 55f * wLevel + 10f * sin(t * 0.5f)
                cv.drawColor(Color.argb(a.toInt(), 205, 150, 80))
            }
        }
        if (flash > 0f) {
            // the whole sky lights up a little
            cv.drawColor(Color.argb((flash * 70f).toInt(), 215, 225, 255))
            if (boltT < 0.22f) {
                if (boltPending) { makeBolt(); boltPending = false }
                boltPath.reset()
                boltPath.moveTo(camCx + boltPts[0] * r, camCy + boltPts[1] * r)
                for (i in 1..14) boltPath.lineTo(camCx + boltPts[i * 2] * r, camCy + boltPts[i * 2 + 1] * r)
                brPath.reset()
                for (b in 0..1) {
                    brPath.moveTo(camCx + brPts[b][0] * r, camCy + brPts[b][1] * r)
                    for (k in 1..6) brPath.lineTo(camCx + brPts[b][k * 2] * r, camCy + brPts[b][k * 2 + 1] * r)
                }
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                val f = flash.coerceIn(0f, 1f)
                for (pass in 0..1) {
                    val path = if (pass == 0) boltPath else brPath
                    val sc = if (pass == 0) 1f else 0.55f
                    paint.strokeWidth = 9f * dens * sc
                    paint.color = Color.argb((80f * f).toInt(), 140, 170, 255)
                    cv.drawPath(path, paint)
                    paint.strokeWidth = 4f * dens * sc
                    paint.color = Color.argb((160f * f).toInt(), 190, 210, 255)
                    cv.drawPath(path, paint)
                    paint.strokeWidth = 1.6f * dens * sc
                    paint.color = Color.argb((255f * f).toInt(), 255, 255, 255)
                    cv.drawPath(path, paint)
                }
                paint.style = Paint.Style.FILL
            }
        }
        cv.restore()
    }

    /** Reads the chosen place and the battery saver, and starts loading the pictures if needed. [wait] decodes right here. */
    fun sync(c: Context, wait: Boolean = false) {
        MoonArt.load(c)
        val p = Core.prefs(c)
        val la = p.getFloat("lat", Core.DEF_LAT).toDouble()
        val lo = p.getFloat("lon", Core.DEF_LON).toDouble()
        if (la != userLat || lo != userLon) {
            userLat = la
            userLon = lo
            dirty = true
        }
        val old = p.getInt("earth_view", 0).coerceIn(0, 2)
        lockView = p.getInt("earth_view_lock", old).coerceIn(0, 2)
        homeBlur = p.getInt("earth_home_blur", 55).coerceIn(0, 100) / 100f
        homeDark = p.getInt("earth_home_dark", 30).coerceIn(0, 100) / 100f
        if (!blurInit) {
            blurNow = blurTarget()
            blurInit = true
        } else if (!locked) {
            // the amount was just changed in the wallpaper settings: apply it now
            blurNow = homeBlur
        }
        retarget(targetView(), synced)
        synced = true
        wEast = Fx.windEast(c)
        issOn = Sky.issOn(c)
        val fs = p.getBoolean("earth_fixed", false)
        if (fs != fixedSun) {
            fixedSun = fs
            dirty = true
        }
        val lt = p.getBoolean("earth_lights", false)
        if (lt != lights) {
            lights = lt
            dirty = true
        }
        if (lights && loaded && night == null && !nightLoading) {
            // the city lights were switched on after the globe was loaded: fetch just that picture
            nightLoading = true
            val app = c.applicationContext
            Thread {
                try { night = decodeTex(app, "night.jpg"); dirty = true } catch (e: Throwable) {}
                nightLoading = false
            }.start()
        }
        val l = Fx.saverOn(c)
        if (l != lite) {
            lite = l
            dirty = true
        }
        if (!loaded && !loading) {
            loading = true
            val app = c.applicationContext
            if (wait) load(app) else Thread { try { load(app) } catch (e: Throwable) { loading = false } }.start()
        } else if (wait) {
            var n = 0
            while (!loaded && n < 200) { try { Thread.sleep(25) } catch (e: Throwable) {}; n++ }
        }
    }

    fun release() {
        pool?.shutdown()
        pool = null
        loaded = false
        day = null
        night = null
        cloud = null
        globe?.recycle()
        globe = null
        frameBmp?.recycle()
        frameBmp = null
        tinyBmp?.recycle()
        tinyBmp = null
        space?.recycle()
        space = null
        pix = IntArray(0)
        haloR = -1f
        dirty = true
    }

    // ---------------------------------------------------------------- time
    private fun smooth(a: Float, b: Float, x: Float): Float {
        val k = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return k * k * (3f - 2f * k)
    }

    private fun ease(z: Float): Float = z * z * (3f - 2f * z)

    /** Where the sun is right now (the point of the Earth that has it overhead). */
    private fun updateSun(now: Long) {
        sunAt = now
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = now
        val n = cal.get(Calendar.DAY_OF_YEAR)
        val h = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0 + cal.get(Calendar.SECOND) / 3600.0
        val dec = -23.44 * PI / 180.0 * cos(2.0 * PI / 365.0 * (n + 10))
        val b = 2.0 * PI * (n - 81) / 364.0
        val eot = 9.87 * sin(2 * b) - 7.53 * cos(b) - 1.5 * sin(b) // minutes
        val lon = -(h + eot / 60.0 - 12.0) * 15.0 * PI / 180.0
        sx = cos(dec) * cos(lon)
        sy = cos(dec) * sin(lon)
        sz = sin(dec)
    }

    private var dirty = true
    private var animating = false

    /**
     * Home screen: a fixed, clean globe with no clouds and no weather at all, so the
     * icons sit on a calm picture. Everything holds still there except the moon.
     * Clouds and weather only show on the lock screen.
     */
    var still = false
        set(v) {
            if (field != v) dirty = true
            field = v
            if (v) { flash = 0f; boltT = 9f }
        }

    /** True while frames are still needed quickly: gliding between views or loading the pictures. */
    val busy get() = morph < 1f || !loaded || abs(blurNow - blurTarget()) > 0.005f

    /** Advances the camera and the clouds by the time passed since the last frame. */
    fun tick() {
        val now = System.currentTimeMillis()
        if (clock == 0L) clock = now
        val dtRaw = ((now - clock) / 1000f).coerceIn(0f, 0.5f)
        val dt = if (still) 0f else dtRaw.coerceAtMost(0.2f)
        clock = now
        t += dt
        // the clouds drift with the wind (the globe picture is redrawn from time to time, see draw)
        cloudShift = (cloudShift + dt * (0.0004f + 0.0008f * wWind)) % 1f
        stepWeather(dt)
        if ((now - sunAt > 20000L || sunAt == 0L) && !(still && !locked)) {
            updateSun(now + timeOffsetMs)
            dirty = true
        }
        if (morph < 1f) {
            // a little over half a second from one view to the other
            morph = min(1f, morph + dtRaw / glideSecs())
            dirty = true
        }
        val bt = blurTarget()
        if (abs(blurNow - bt) > 0.005f) {
            // the fog settles fast, with the unlock animation itself
            val step = dtRaw / 0.18f
            blurNow = if (bt > blurNow) min(bt, blurNow + step) else max(bt, blurNow - step)
            dirty = true
        } else if (blurNow != bt) {
            blurNow = bt
            dirty = true
        }
        val d = zoomTarget - zoom
        if (abs(d) > 0.0005f) {
            // fixed speed with a soft landing: about 1.3 seconds from end to end
            val step = dt * 0.85f
            zoom = if (abs(d) <= step) zoomTarget else zoom + (if (d > 0f) step else -step)
            animating = true
            dirty = true
        } else {
            zoom = zoomTarget
            if (animating) {
                animating = false
                dirty = true
            }
        }
    }

    // ---------------------------------------------------------------- the globe picture
    private var globe: Bitmap? = null
    private var pix = IntArray(0)
    private var gw = 0
    private var gh = 0
    private var lastRender = 0L

    // the space station: its place is fetched every 30 seconds while the globe is on screen
    private var issOn = false
    @Volatile private var issPos: Pair<Double, Double>? = null
    private var issAt = 0L

    private fun drawIss(cv: Canvas, w: Int) {
        if (!issOn) return
        val now = System.currentTimeMillis()
        if (now - issAt > 30000L) {
            issAt = now
            Thread { issPos = try { Sky.issNow() } catch (e: Throwable) { null } }.start()
        }
        val pos = issPos ?: return
        val d = PI / 180.0
        val la = pos.first * d
        val dl = (pos.second - camLon) * d
        val p0 = camLat * d
        // on the far side of the globe: hidden
        if (sin(p0) * sin(la) + cos(p0) * cos(la) * cos(dl) <= 0.0) return
        val xs = (cos(la) * sin(dl)).toFloat()
        val ys = (cos(p0) * sin(la) - sin(p0) * cos(la) * cos(dl)).toFloat()
        val cq = cos(camRoll).toFloat()
        val sq = sin(camRoll).toFloat()
        // a little above the ground
        val x = camCx + (xs * cq + ys * sq) * camR * 1.04f
        val y = camCy - (-xs * sq + ys * cq) * camR * 1.04f
        val u = w / 540f
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(80, 140, 230, 255)
        cv.drawCircle(x, y, 8f * u, paint)
        paint.color = Color.argb(255, 255, 255, 255)
        cv.drawCircle(x, y, 3.5f * u, paint)
    }
    private var msPerPixel = 0f      // how fast this phone draws the globe, measured on every render

    /** Sharpness during the glide: chosen so one frame takes about 16 ms on this phone. */
    private fun glideQuality(): Float {
        if (msPerPixel <= 0f) return 0.45f
        return kotlin.math.sqrt(16f / (msPerPixel * gw * gh)).coerceIn(0.25f, 0.8f)
    }
    private var usedW = 0
    private var usedH = 0

    private var space: Bitmap? = null
    private var spaceW = 0
    private var spaceH = 0
    private var starX = FloatArray(0)
    private var starY = FloatArray(0)
    private var starS = FloatArray(0)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = Rect()
    private var haloR = -1f
    private var haloCx = 0f
    private var haloCy = 0f
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun ensureSpace(w: Int, h: Int) {
        if (space != null && spaceW == w && spaceH == h) return
        space?.recycle()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        cv.drawColor(Color.rgb(1, 2, 5))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val dens = w / 540f
        // only three small, calm stars: the Earth is the whole picture
        val sx3 = floatArrayOf(0.13f, 0.87f, 0.79f)
        val sy3 = floatArrayOf(0.30f, 0.22f, 0.92f)
        val sa = intArrayOf(150, 190, 120)
        for (k in 0..2) {
            p.color = Color.argb(sa[k], 255, 250, 255)
            cv.drawCircle(sx3[k] * w, sy3[k] * h, 1.1f * dens, p)
        }
        starX = FloatArray(0)
        starY = FloatArray(0)
        starS = FloatArray(0)
        // small fixed stars
        val rnd = java.util.Random(7L)
        for (k in 0 until 60) {
            p.color = Color.argb(60 + rnd.nextInt(110), 255, 255, 255)
            cv.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, (0.4f + 0.6f * rnd.nextFloat()) * dens, p)
        }
        space = b
        spaceW = w
        spaceH = h
        dirty = true
    }

    private fun fastAtan2(y: Float, x: Float): Float {
        val ax = abs(x)
        val ay = abs(y)
        val mx = max(ax, ay)
        if (mx < 1e-9f) return 0f
        val a = min(ax, ay) / mx
        val s = a * a
        var r = ((-0.0464964749f * s + 0.15931422f) * s - 0.327622764f) * s * a + a
        if (ay > ax) r = 1.57079637f - r
        if (x < 0f) r = 3.14159274f - r
        return if (y < 0f) -r else r
    }

    private fun ss(a: Float, b: Float, x: Float): Float {
        val k = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return k * k * (3f - 2f * k)
    }

    // geometry of the camera for one view [vw] (the zoom to the person's place included): r, cx, cy, lat, lon, roll
    private fun camFor(vw: Int, w: Int, h: Int, o: DoubleArray) {
        val u = min(w, h).toFloat()
        val e = ease(zoom)
        // the slanted view: a huge globe whose centre is below and a little beyond the right edge, so the edge slopes up
        // to the right and its highest point sits a little above the middle of the screen (42% from the top)
        val baseR = when (vw) { 1 -> 1.15f; 2 -> 1.2f; else -> 0.47f }
        val baseCy = when (vw) { 1 -> 0.80f; 2 -> 0.42f + 1.2f * u / h; else -> 0.54f }
        val rr = u * (baseR + (1.15f - baseR) * e)
        val cxx = w / 2f + (if (vw == 2) w * 0.52f * (1f - e) else 0f)
        val cyy = h * (baseCy + (0.80f - baseCy) * e)
        // the whole globe sways a little; zoomed in it holds still on the place
        val sway = 0f // the globe holds still
        val yLoc = h * 0.55f
        val k = ((cyy - yLoc) / rr).coerceIn(-0.95f, 0.95f)
        val nearLat = userLat - Math.toDegrees(asin(k.toDouble()))
        val farLat: Double
        val farLon: Double
        when (vw) {
            1 -> { farLat = nearLat; farLon = userLon + 3.0 * sin(t * 0.05) * sway }
            2 -> {
                // turn the globe so that the person's place lands at 42% across and 62% down the screen
                val r0 = u * 1.2f
                val xs = ((w * 0.42f - w * 1.02f) / r0).toDouble()
                val ys = (((h * 0.42f + r0) - h * 0.62f) / r0).toDouble()
                val zz = sqrt(max(0.0, 1.0 - xs * xs - ys * ys))
                val la = Math.toRadians(userLat)
                val lo = Math.toRadians(userLon)
                val rho = max(0.05, cos(la))
                val lam = lo - asin((xs / rho).coerceIn(-1.0, 1.0))
                val a = sqrt(max(0.0, rho * rho - xs * xs))
                val b = sin(la)
                val m = max(1e-6, Math.hypot(a, b))
                val al = Math.atan2(a, b)
                val ph = Math.acos((ys / m).coerceIn(-1.0, 1.0))
                val c1 = ph - al
                val c2 = -ph - al
                val z1 = a * cos(c1) + b * sin(c1)
                val z2 = a * cos(c2) + b * sin(c2)
                farLat = Math.toDegrees(if (abs(z1 - zz) <= abs(z2 - zz)) c1 else c2)
                farLon = Math.toDegrees(lam)
            }
            else -> { farLat = userLat * 0.55 + 3.0 * sin(t * 0.048) * sway; farLon = userLon + 14.0 * sin(t * 0.07) * sway }
        }
        o[0] = rr.toDouble()
        o[1] = cxx.toDouble()
        o[2] = cyy.toDouble()
        o[3] = (farLat + (nearLat - farLat) * e).coerceIn(-85.0, 85.0)
        o[4] = farLon + (userLon - farLon) * e
        o[5] = (when (vw) { 0 -> -0.30; else -> 0.0 }) * (1f - e)
    }

    // geometry of the current frame: the camera of the view, or a blend of two views while the globe glides
    private fun layout(w: Int, h: Int) {
        camFor(view, w, h, camB)
        val o = camB
        if (morph < 1f && viewFrom != view) {
            camFor(viewFrom, w, h, camA)
            val m = ease(morph).toDouble()
            val dl = ((camB[4] - camA[4] + 540.0) % 360.0 + 360.0) % 360.0 - 180.0
            for (n in 0..5) o[n] = if (n == 4) camA[4] + dl * m else camA[n] + (camB[n] - camA[n]) * m
        }
        camR = o[0].toFloat()
        camCx = o[1].toFloat()
        camCy = o[2].toFloat()
        camLat = o[3]
        camLon = o[4]
        camRoll = o[5]
    }

    private fun tex(tx: Tex, u: Float, v: Float, out: FloatArray) {
        val x = u * tx.w - 0.5f
        var y = v * tx.h - 0.5f
        if (y < 0f) y = 0f
        if (y > tx.h - 1.001f) y = tx.h - 1.001f
        val x0f = floor(x)
        val fx = x - x0f
        var x0 = x0f.toInt() % tx.w
        if (x0 < 0) x0 += tx.w
        val x1 = if (x0 + 1 >= tx.w) 0 else x0 + 1
        val y0 = y.toInt()
        val fy = y - y0
        val y1 = y0 + 1
        val a = tx.px[y0 * tx.w + x0]
        val b = tx.px[y0 * tx.w + x1]
        val c = tx.px[y1 * tx.w + x0]
        val d = tx.px[y1 * tx.w + x1]
        val w00 = (1f - fx) * (1f - fy)
        val w10 = fx * (1f - fy)
        val w01 = (1f - fx) * fy
        val w11 = fx * fy
        out[0] = (((a shr 16) and 255) * w00 + ((b shr 16) and 255) * w10 + ((c shr 16) and 255) * w01 + ((d shr 16) and 255) * w11) * (1f / 255f)
        out[1] = (((a shr 8) and 255) * w00 + ((b shr 8) and 255) * w10 + ((c shr 8) and 255) * w01 + ((d shr 8) and 255) * w11) * (1f / 255f)
        out[2] = ((a and 255) * w00 + (b and 255) * w10 + (c and 255) * w01 + (d and 255) * w11) * (1f / 255f)
    }

    private fun cloudAt(u: Float, v: Float): Float {
        val cb = cloud ?: return 0f
        val cw = cloudW
        val ch = cloudH
        val x = u * cw - 0.5f
        var y = v * ch - 0.5f
        if (y < 0f) y = 0f
        if (y > ch - 1.001f) y = ch - 1.001f
        val x0f = floor(x)
        val fx = x - x0f
        var x0 = x0f.toInt() % cw
        if (x0 < 0) x0 += cw
        val x1 = if (x0 + 1 >= cw) 0 else x0 + 1
        val y0 = y.toInt()
        val fy = y - y0
        val y1 = y0 + 1
        val a = cb[y0 * cw + x0].toInt() and 255
        val b = cb[y0 * cw + x1].toInt() and 255
        val c = cb[y1 * cw + x0].toInt() and 255
        val d = cb[y1 * cw + x1].toInt() and 255
        return ((a * (1f - fx) + b * fx) * (1f - fy) + (c * (1f - fx) + d * fx) * fy) * (1f / 255f)
    }

    private val nThreads = max(1, min(6, Runtime.getRuntime().availableProcessors()))
    private var pool: java.util.concurrent.ExecutorService? = null

    /** Runs work(0) .. work(n-1) at the same time and waits until all are done. */
    private fun runWork(n: Int, work: (Int) -> Unit) {
        if (n <= 1) { work(0); return }
        var p = pool
        if (p == null) {
            p = java.util.concurrent.Executors.newFixedThreadPool(n - 1) { r -> Thread(r).apply { isDaemon = true } }
            pool = p
        }
        val fs = ArrayList<java.util.concurrent.Future<*>>(n)
        for (k in 1 until n) fs.add(p!!.submit(Runnable { work(k) }))
        work(0)
        for (f in fs) try { f.get() } catch (e: Throwable) {}
    }

    /** Paints the globe into the small picture. [bw]x[bh] is how much of it is used this time (smaller while flying). */
    private fun renderGlobe(w: Int, h: Int, bw: Int, bh: Int) {
        val d = day ?: return
        val nt = night
        val g = globe ?: return
        val stepPx = w.toFloat() / bw
        val rb = camR / stepPx
        val cxb = camCx / stepPx
        val cyb = camCy / stepPx

        val d2r = (PI / 180.0)
        val p0 = camLat * d2r
        val l0 = camLon * d2r
        val nx = (cos(p0) * cos(l0)).toFloat()
        val ny = (cos(p0) * sin(l0)).toFloat()
        val nz = sin(p0).toFloat()
        val ex = (-sin(l0)).toFloat()
        val ey = cos(l0).toFloat()
        val ux = (-sin(p0) * cos(l0)).toFloat()
        val uy = (-sin(p0) * sin(l0)).toFloat()
        val uz = cos(p0).toFloat()
        var sxf = sx.toFloat()
        var syf = sy.toFloat()
        var szf = sz.toFloat()
        if (fixedSun && !forceReal) {
            // the light always comes from the upper left, over the viewer's shoulder: a lit globe with a soft shadow on the far edge
            val ax = 0.80f * nx - 0.38f * ex + 0.46f * ux
            val ay = 0.80f * ny - 0.38f * ey + 0.46f * uy
            val az = 0.46f * uz + 0.80f * nz
            val al = sqrt(ax * ax + ay * ay + az * az)
            sxf = ax / al; syf = ay / al; szf = az / al
        }
        // half way between the sun and the viewer, for the sun's glint on the sea
        var hx = sxf + nx
        var hy = syf + ny
        var hz = szf + nz
        val hl = sqrt(hx * hx + hy * hy + hz * hz).coerceAtLeast(1e-6f)
        hx /= hl; hy /= hl; hz /= hl
        // the person's place as a direction, for the weather above it
        val ulat = userLat * d2r
        val ulon = userLon * d2r
        val vx = (cos(ulat) * cos(ulon)).toFloat()
        val vy = (cos(ulat) * sin(ulon)).toFloat()
        val vz = sin(ulat).toFloat()
        val crl = cos(camRoll).toFloat()
        val srl = sin(camRoll).toFloat()
        val cosNear = cos(24.0 * d2r).toFloat()
        val cosCore = cos(5.0 * d2r).toFloat()
        val oc = if (still) 0f else overcast
        val shift = cloudShift
        // clouds fade out as the home fog fades in, and back in on locking
        val cloudScale = if (homeBlur > 0.01f) (1f - blurNow / homeBlur).coerceIn(0f, 1f) else if (locked) 1f else 0f
        val hasClouds = cloud != null && cloudScale > 0.01f
        val stride = gw

        java.util.Arrays.fill(pix, 0, stride * bh, 0)

        val yStart = max(0, (cyb - rb).toInt())
        val yEnd = min(bh - 1, (cyb + rb).toInt() + 1)
        val invTwoPi = (1.0 / (2.0 * PI)).toFloat()
        val invPi = (1.0 / PI).toFloat()
        // the rows are shared out between a few threads (every pixel is independent), so the glide stays smooth
        val sxl = sxf; val syl = syf; val szl = szf
        val hxl = hx; val hyl = hy; val hzl = hz
        val nT = if (yEnd - yStart < 60) 1 else nThreads
        val next = java.util.concurrent.atomic.AtomicInteger(yStart)
        val work: (Int) -> Unit = { _ ->
        val rgb = FloatArray(3)
        val nrgb = FloatArray(3)
        while (true) {
        val j0 = next.getAndAdd(3)
        if (j0 > yEnd) break
        for (j in j0..min(yEnd, j0 + 2)) {
            val y = (cyb - (j + 0.5f)) / rb
            val rem = 1f - y * y
            if (rem <= 0f) continue
            val half = sqrt(rem) * rb
            val xs = max(0, (cxb - half - 1f).toInt())
            val xe = min(bw - 1, (cxb + half + 1f).toInt())
            for (i in xs..xe) {
                val x = (i + 0.5f - cxb) / rb
                val r2 = x * x + y * y
                if (r2 >= 1f) continue
                val z = sqrt(1f - r2)
                val r = sqrt(r2)
                // the point of the globe under this pixel
                val xq = x * crl - y * srl
                val yq = x * srl + y * crl
                val px = xq * ex + yq * ux + z * nx
                val py = xq * ey + yq * uy + z * ny
                val pz = yq * uz + z * nz
                val lat = fastAtan2(pz, sqrt(max(0f, 1f - pz * pz)))
                val lon = fastAtan2(py, px)
                val u = lon * invTwoPi + 0.5f
                val v = 0.5f - lat * invPi

                val ndl = px * sxl + py * syl + pz * szl
                val dayF = ss(-0.10f, 0.32f, ndl)
                tex(d, u, v, rgb)
                // a livelier, warmer picture of the day: a little brighter, more colour, land a touch warmer
                val lum = (rgb[0] + rgb[1] + rgb[2]) * 0.3333f
                val dr = ((lum + (rgb[0] - lum) * 1.25f) * 1.15f * 1.22f).coerceIn(0f, 1f)
                val dg = ((lum + (rgb[1] - lum) * 1.25f) * 1.15f * 0.97f).coerceIn(0f, 1f)
                val db = ((lum + (rgb[2] - lum) * 1.25f) * 1.15f).coerceIn(0f, 1f)
                val lam = if (ndl > 0f) ndl else 0f
                val sq = sqrt(lam)
                val lit = 0.30f + 0.95f * sq

                // day side
                var cr = dr * lit
                var cg = dg * lit
                var cb = db * lit
                if (ndl > 0f) {
                    val ocean = ss(-0.03f, 0.06f, db - dr) * (1f - ss(0.5f, 0.8f, dr))
                    if (ocean > 0f) {
                        // the sea is a lighter blue-green, like the air above it
                        val ol = 0.40f * ocean * ss(0f, 0.3f, ndl)
                        cr = cr * (1f - ol) + 0.10f * ol
                        cg = cg * (1f - ol) + 0.42f * ol
                        cb = cb * (1f - ol) + 0.62f * ol
                        val hd = max(0f, px * hxl + py * hyl + pz * hzl)
                        // broad, soft white glare of the sun on the sea
                        val h2 = hd * hd
                        val br = h2 * h2 * ocean * 0.6f
                        cr += br; cg += br; cb += br
                        if (hd > 0.93f) {
                            var q = hd * hd
                            q *= q; q *= q; q *= q; q *= q // ^32
                            q *= q; q *= q; q *= q // ^256
                            val sp = q * ocean * 0.5f
                            cr += sp; cg += sp * 0.95f; cb += sp * 0.85f
                        }
                    }
                }
                // night side: faint moonlit land and the city lights
                var lr = 0f
                var lg = 0f
                var lb = 0f
                if (dayF < 1f) {
                    var nr = 0f
                    if (lights && nt != null) {
                        tex(nt, u, v, nrgb)
                        nr = nrgb[0]
                    }
                    val lq = ((nr - 0.20f) * 3.0f).coerceIn(0f, 1f)
                    val lights = lq * lq * 0.42f
                    // thin dark blue layer over the day picture
                    val nrc = dr * 0.11f + 0.004f + lights
                    val ngc = dg * 0.14f + 0.008f + lights * 0.72f
                    val nbc = db * 0.25f + 0.024f + lights * 0.40f
                    lr = nrc; lg = ngc; lb = nbc
                    cr = lr * (1f - dayF) + cr * dayF
                    cg = lg * (1f - dayF) + cg * dayF
                    cb = lb * (1f - dayF) + cb * dayF
                }
                // red-orange light along the day/night line
                val tk = (ndl - 0.02f) / 0.28f
                var tw = 0f
                if (tk > -1f && tk < 1f) {
                    val q = 1f - tk * tk
                    tw = q * q * 0.22f * ss(-0.25f, 0f, ndl)
                    val gain = tw * ((dr + dg + db) * 0.1667f + 0.25f)
                    cr += gain
                    cg += gain * 0.45f
                    cb += gain * 0.15f
                }
                // clouds
                if (hasClouds) {
                    var ca = cloudAt(u + shift - floor(u + shift), v) * 0.9f * cloudScale
                    val cosd = px * vx + py * vy + pz * vz
                    if (cosd > cosNear) {
                        val m = ss(cosNear, cosCore, cosd)
                        ca = if (oc <= 0f) ca * (1f - 0.85f * m)
                        else ca + (1f - ca) * oc * m * (0.5f + 0.5f * ca)
                    }
                    if (ca > 0.01f) {
                        val cl = (0.12f + 1.1f * sq).coerceAtMost(1.15f)
                        val k = ca * 0.92f
                        val tr = cl * dayF + 0.10f * (1f - dayF) + tw * 1.0f
                        val tg = cl * dayF + 0.12f * (1f - dayF) + tw * 0.5f
                        val tb = cl * dayF + 0.19f * (1f - dayF) + tw * 0.25f
                        cr = cr * (1f - k) + tr * k
                        cg = cg * (1f - k) + tg * k
                        cb = cb * (1f - k) + tb * k
                    }
                }
                // thin blue air along the edge, brighter on the sunny side
                val fr = (1f - z)
                val sunSide = ss(-0.5f, 0.5f, ndl) * 0.8f + 0.2f
                val air = fr * fr * fr * 1.3f * sunSide
                cr += 0.30f * air
                cg += 0.55f * air
                cb += 1.00f * air
                // a thin, bright cyan-white rim right at the edge
                val f3 = fr * fr * fr
                val rim = f3 * f3 * fr * fr * 2.2f * sunSide
                cr += 0.55f * rim
                cg += 0.80f * rim
                cb += 1.00f * rim
                // light blue haze inside the edge, as the air looks when seen at a slant
                val hz = (0.9f * fr * sqrt(fr) * sunSide).coerceAtMost(0.85f)
                cr = cr * (1f - hz) + 0.50f * hz
                cg = cg * (1f - hz) + 0.80f * hz
                cb = cb * (1f - hz) + 1.00f * hz

                val ri = (cr * 255f).toInt().coerceIn(0, 255)
                val gi = (cg * 255f).toInt().coerceIn(0, 255)
                val bi = (cb * 255f).toInt().coerceIn(0, 255)
                val ai = ((1f - r) * rb + 0.5f).coerceIn(0f, 1f)
                pix[j * stride + i] = ((ai * 255f).toInt() shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }
        }
        }
        runWork(nT, work)
        g.eraseColor(0)
        g.setPixels(pix, 0, stride, 0, 0, bw, bh)
        usedW = bw
        usedH = bh
    }

    private fun ensureGlobe(w: Int, h: Int) {
        // the globe is fixed now, so render it at (near) screen resolution: the old
        // 460px picture stretched over the whole screen showed its pixels
        val maxW = (if (lite) 540 else 1080).coerceAtMost(w)
        val maxH = ((maxW.toLong() * h) / w).toInt().coerceAtLeast(1) + 1
        if (globe != null && gw == maxW && gh == maxH) return
        globe?.recycle()
        globe = Bitmap.createBitmap(maxW, maxH, Bitmap.Config.ARGB_8888)
        gw = maxW
        gh = maxH
        pix = IntArray(maxW * maxH)
        dirty = true
    }

    /** The moon with its real phase today. The globe is drawn after it, so a close view covers it. */
    private fun drawMoon(cv: Canvas, w: Int, h: Int) {
        // days since a known new moon (6 Jan 2000), as a part of one lunar month
        val days = (System.currentTimeMillis() + timeOffsetMs - 947182440000L) / 86400000.0
        val phase = (days / 29.530588853) % 1.0
        // fixed in one place on both screens: no drift, no jump on unlocking.
        // y comes from the width, not the height: the lock and home surfaces can
        // differ in height, and a height-based y made the moon shift between them
        val cx = w * 0.80f
        val cy = w * 0.63f
        val r = w * 0.055f
        // waxing is lit on the right (on the left south of the equator)
        val litOnRight = (phase < 0.5) != (userLat < 0)
        MoonArt.draw(cv, cx, cy, r, phase.toFloat(), litOnRight, timeMs = System.currentTimeMillis() + timeOffsetMs)
    }

    // ---------------------------------------------------------------- drawing
    private var skipMoon = false
    private var homeNode: RenderNode? = null
    private var homeCacheKey = ""
    private var renderingCache = false
    private var frameBmp: Bitmap? = null
    private var tinyBmp: Bitmap? = null
    private var midBmps: Array<Bitmap>? = null

    fun draw(cv: Canvas, w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        // the settled home screen is a stored still picture: rendered once when
        // the fog amount is chosen, then just shown, no blur work per frame
        if (!renderingCache && !locked && homeBlur > 0.01f && blurNow >= blurTarget() - 0.005f &&
            Build.VERSION.SDK_INT >= 31 && cv.isHardwareAccelerated) {
            val key = "$w,$h,$homeBlur,$homeDark,$lockView,${System.currentTimeMillis() / 3600000L}"
            if (homeNode == null || homeCacheKey != key) {
                // record the settled home picture once, blur filter included,
                // then showing it is just replaying the recording
                val node = RenderNode("home")
                node.setPosition(0, 0, w, h)
                val rec = node.beginRecording()
                renderingCache = true
                draw(rec, w, h)
                renderingCache = false
                node.endRecording()
                homeNode = node
                homeCacheKey = key
            }
            cv.drawRenderNode(homeNode!!)
            return
        }
        if (blurNow <= 0.01f) {
            drawScene(cv, w, h)
            return
        }
        // Fog and darkening on the home screen only, fading in as the phone
        // unlocks. The scene is drawn small and blown
        // back up so detail melts, mixed over the sharp scene by the chosen
        // percentage, with a dark veil so icon labels read. The moon stays
        // sharp above the fog.
        if (frameBmp == null || frameBmp!!.width != w || frameBmp!!.height != h) {
            frameBmp?.recycle()
            frameBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            midBmps?.forEach { it.recycle() }
            midBmps = arrayOf(2, 4, 8).map { d ->
                Bitmap.createBitmap(max(4, w / d), max(4, h / d), Bitmap.Config.ARGB_8888)
            }.toTypedArray()
        }
        // the fog amount is the blur radius: more fog, smaller picture, more melt
        val div = 2f + 30f * homeBlur
        val tw = max(4, (w / div).toInt())
        val th = max(4, (h / div).toInt())
        if (tinyBmp == null || tinyBmp!!.width != tw || tinyBmp!!.height != th) {
            tinyBmp?.recycle()
            tinyBmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        }
        val frame = frameBmp!!
        skipMoon = true
        drawScene(Canvas(frame), w, h)
        skipMoon = false
        val full = Rect(0, 0, w, h)
        cv.drawBitmap(frame, null, full, bmpPaint)
        // a real blur filter from the system itself, where it exists:
        // radius follows the fog slider, strength follows the unlock fade
        if (Build.VERSION.SDK_INT >= 31 && cv.isHardwareAccelerated) {
            val fadeIn = if (homeBlur > 0.01f) (blurNow / homeBlur).coerceIn(0f, 1f) else 0f
            val radius = (4f + 96f * homeBlur) * fadeIn
            if (radius > 0.5f) {
                val node = RenderNode("fog")
                node.setPosition(0, 0, w, h)
                val rec = node.beginRecording()
                rec.drawBitmap(frame, null, full, bmpPaint)
                node.endRecording()
                node.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
                node.alpha = min(1f, blurNow * 1.7f)
                cv.drawRenderNode(node)
            }
            paint.style = Paint.Style.FILL
            paint.shader = null
            val fade = if (homeBlur > 0.01f) (blurNow / homeBlur).coerceIn(0f, 1f) else 0f
            paint.color = Color.argb((130f * fade * homeDark).toInt().coerceIn(0, 255), 4, 8, 18)
            cv.drawRect(full, paint)
            drawMoon(cv, w, h)
            return
        }
        val tiny = tinyBmp!!
        // shrink in halving steps: one big jump aliases into visible blocks,
        // stepped shrinking melts detail smoothly like a real blur
        var srcBmp = frame
        for (mid in midBmps!!) {
            Canvas(mid).drawBitmap(srcBmp, null, Rect(0, 0, mid.width, mid.height), bmpPaint)
            srcBmp = mid
        }
        Canvas(tiny).drawBitmap(srcBmp, null, Rect(0, 0, tiny.width, tiny.height), bmpPaint)
        // grow back in doubling steps too: one big upscale shows blocks,
        // stepped growth melts them into a smooth blur
        var upBmp = tiny
        for (mid in midBmps!!.reversedArray()) {
            Canvas(mid).drawBitmap(upBmp, null, Rect(0, 0, mid.width, mid.height), bmpPaint)
            upBmp = mid
        }
        bmpPaint.alpha = (255f * min(1f, blurNow * 1.7f)).toInt().coerceIn(0, 255)
        cv.drawBitmap(upBmp, null, full, bmpPaint)
        bmpPaint.alpha = 255
        paint.style = Paint.Style.FILL
        paint.shader = null
        val fade = if (homeBlur > 0.01f) (blurNow / homeBlur).coerceIn(0f, 1f) else 0f
        paint.color = Color.argb((130f * fade * homeDark).toInt().coerceIn(0, 255), 4, 8, 18)
        cv.drawRect(full, paint)
        drawMoon(cv, w, h)
    }

    private fun drawScene(cv: Canvas, w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        ensureSpace(w, h)
        space?.let { cv.drawBitmap(it, 0f, 0f, null) }
        // a few stars that twinkle
        paint.style = Paint.Style.FILL
        for (i in starX.indices) {
            val a = (0.5f + 0.5f * sin(t * 1.3f + starS[i]))
            paint.color = Color.argb((40 + 170 * a).toInt(), 255, 255, 255)
            cv.drawCircle(starX[i], starY[i], (0.9f + 0.7f * a) * w / 540f, paint)
        }

        if (!skipMoon) drawMoon(cv, w, h)

        layout(w, h)
        val R = camR

        // glow of the air around the globe
        if (abs(R - haloR) > 0.5f || abs(camCy - haloCy) > 0.5f || abs(camCx - haloCx) > 0.5f) {
            haloR = R
            haloCx = camCx
            haloCy = camCy
            val big = R * 1.10f
            haloPaint.shader = RadialGradient(
                camCx, camCy, big,
                intArrayOf(0x00000000, 0x00000000, Color.argb(190, 120, 200, 255), Color.argb(80, 70, 140, 255), Color.argb(22, 50, 100, 255), 0x00000000),
                floatArrayOf(0f, 0.84f, 0.905f, 0.943f, 0.977f, 1f), Shader.TileMode.CLAMP
            )
        }
        cv.drawCircle(camCx, camCy, R * 1.10f, haloPaint)

        // the globe itself, redrawn only when something changed (the clouds and the sway are slow)
        val ready = loaded && day != null
        if (ready) {
            ensureGlobe(w, h)
            val now = System.currentTimeMillis()
            // high resolution is dearer to paint, and the clouds drift slowly: repaint less often
            val gap = if (animating || morph < 1f) 0L else if (cloud != null && !still) (if (lite) 6000L else 4000L) else 20000L
            if (dirty || now - lastRender >= gap) {
                val q = if (morph < 1f) glideQuality() else if (animating) 0.6f else 1f
                val bw = max(8, (gw * q).toInt())
                val bh = max(8, ((bw.toLong() * h) / w).toInt() + 1).coerceAtMost(gh)
                val started = System.nanoTime()
                renderGlobe(w, h, bw, bh)
                val cost = (System.nanoTime() - started) / 1e6f / (bw * bh)
                msPerPixel = if (msPerPixel <= 0f) cost else msPerPixel * 0.7f + cost * 0.3f
                lastRender = now
                dirty = false
            }
            val g = globe
            if (g != null && usedW > 0) {
                src.set(0, 0, usedW, usedH)
                dst.set(0, 0, w, (usedH.toFloat() * w / usedW).toInt())
                cv.drawBitmap(g, src, dst, bmpPaint)
            }
        } else {
            // while the pictures are loading: a calm dark-blue ball
            paint.shader = RadialGradient(camCx - R * 0.3f, camCy - R * 0.3f, R * 1.3f,
                intArrayOf(Color.rgb(28, 60, 120), Color.rgb(6, 14, 34)), null, Shader.TileMode.CLAMP)
            cv.drawCircle(camCx, camCy, R, paint)
            paint.shader = null
        }

        if (!still) drawWeather(cv, w)
        marker(cv, w)
        if (locked) drawIss(cv, w)
    }

    /** A small, simple mark on the person's place: a bright dot with two slow rings that spread out and fade. */
    private fun marker(cv: Canvas, w: Int) {
        val e = ease(zoom)
        val a = 0.85f + 0.15f * ss(0.35f, 0.9f, e)
        val d2r = PI / 180.0
        val p0 = camLat * d2r
        val l0 = camLon * d2r
        val ulat = userLat * d2r
        val ulon = userLon * d2r
        val vx = cos(ulat) * cos(ulon)
        val vy = cos(ulat) * sin(ulon)
        val vz = sin(ulat)
        val nx = cos(p0) * cos(l0)
        val ny = cos(p0) * sin(l0)
        val nz = sin(p0)
        val depth = vx * nx + vy * ny + vz * nz
        if (depth <= 0.05) return
        val ex = -sin(l0)
        val ey = cos(l0)
        val ux = -sin(p0) * cos(l0)
        val uy = -sin(p0) * sin(l0)
        val uz = cos(p0)
        val xs = ((vx * ex + vy * ey)).toFloat()
        val ys = ((vx * ux + vy * uy + vz * uz)).toFloat()
        val cq = cos(camRoll).toFloat()
        val sq = sin(camRoll).toFloat()
        val x = camCx + (xs * cq + ys * sq) * camR
        val y = camCy - (-xs * sq + ys * cq) * camR
        val dens = w / 540f
        val u = dens * (0.75f + 0.25f * e)
        // two rings, half a period apart
        paint.style = Paint.Style.STROKE
        for (k in 0..1) {
            val ph = ((t / 2.6f) + k * 0.5f) % 1f
            val rr = (6f + 30f * ph) * u
            paint.strokeWidth = (1.6f - 0.8f * ph) * u * 1.4f
            paint.color = Color.argb((a * (1f - ph) * (1f - ph) * 200f).toInt().coerceIn(0, 255), 255, 255, 255)
            cv.drawCircle(x, y, rr, paint)
        }
        paint.style = Paint.Style.FILL
        // soft shadow so the dot reads on the bright desert as well as on the dark night side
        paint.color = Color.argb((a * 85f).toInt(), 0, 20, 50)
        cv.drawCircle(x, y, 8.5f * u, paint)
        val pulse = 1f + 0.12f * sin(t * 4.8f)
        paint.color = Color.argb((a * 255f).toInt().coerceIn(0, 255), 255, 255, 255)
        cv.drawCircle(x, y, 4.6f * u * pulse, paint)
        paint.color = Color.argb((a * 255f).toInt().coerceIn(0, 255), 255, 120, 60)
        cv.drawCircle(x, y, 2.3f * u, paint)
    }
}
