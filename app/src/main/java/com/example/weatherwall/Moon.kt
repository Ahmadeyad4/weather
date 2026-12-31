package com.example.weatherwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.Base64
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * One moon for every scene: the real lunar surface from NASA, not a flat disc.
 *
 * The picture in assets/moon.webp.b64 is the near side rendered from NASA's CGI Moon Kit
 * colour map (Lunar Reconnaissance Orbiter LROC Wide Angle Camera mosaic, Scientific
 * Visualization Studio ID 4720, https://svs.gsfc.nasa.gov/4720), projected as the disc we
 * see from Earth. It ships inside the app, so the wallpaper needs no network for it; it is
 * stored base64-encoded only because that is how it could be committed. If it ever fails
 * to decode, the procedural surface below stands in.
 *
 * The phase is the real one, so a quarter moon is a textured half, not a pale semicircle,
 * with a soft glow and shading that deepens toward the terminator and the limb.
 */
object MoonArt {

    private var surface: Bitmap? = null
    private var photo: Bitmap? = null
    private var triedPhoto = false

    /** Loads the NASA picture once. Safe to call from every scene's sync. */
    @Synchronized
    fun load(c: Context) {
        if (triedPhoto) return
        triedPhoto = true
        photo = try {
            val text = c.assets.open("moon.webp.b64").bufferedReader().use { it.readText() }
            val bytes = Base64.decode(text, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Throwable) {
            null
        }
    }

    /**
     * @param phase 0 = new, 0.25 = first quarter, 0.5 = full, 0.75 = last quarter
     * @param litOnRight which limb carries the light (the caller flips it south of the equator)
     * @param alpha 0..1 overall strength, for fading with cloud and daylight
     */
    fun draw(
        cv: Canvas, cx: Float, cy: Float, r: Float,
        phase: Float = 0.5f, litOnRight: Boolean = true, alpha: Float = 1f
    ) {
        if (r <= 1f || alpha <= 0.01f) return
        val a = alpha.coerceIn(0f, 1f)
        val k = cos(2.0 * PI * phase).toFloat()          // 1 at new moon, -1 at full
        val lit = ((1f - k) / 2f).coerceIn(0f, 1f)       // illuminated fraction
        val side = if (litOnRight) 1f else -1f
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val dest = RectF(cx - r, cy - r, cx + r, cy + r)
        val bmp = photo ?: surface()

        // halo, strongest at full moon and gone at new moon
        if (lit > 0.02f) {
            val gr = r * 2.6f
            p.style = Paint.Style.FILL
            p.shader = RadialGradient(
                cx, cy, gr,
                intArrayOf(
                    Color.argb((80f * a * lit).toInt(), 235, 238, 255),
                    Color.argb((26f * a * lit).toInt(), 205, 218, 255),
                    Color.argb(0, 190, 205, 255)
                ),
                floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP
            )
            cv.drawCircle(cx, cy, gr, p)
            p.shader = null
        }

        // the dark side is not a black hole: earthshine keeps its surface faintly visible
        p.alpha = (255f * a * 0.08f).toInt()
        cv.drawBitmap(bmp, null, dest, p)
        p.alpha = 255
        if (lit <= 0.005f) return

        // lit part: outer limb on the lit side, terminator ellipse back through the middle
        val path = Path()
        val steps = 64
        for (i in 0..steps) {
            val y = -r + 2f * r * i / steps
            val x = cx + side * sqrt(max(0f, r * r - y * y))
            if (i == 0) path.moveTo(x, cy + y) else path.lineTo(x, cy + y)
        }
        for (i in steps downTo 0) {
            val y = -r + 2f * r * i / steps
            path.lineTo(cx + side * k * sqrt(max(0f, r * r - y * y)), cy + y)
        }
        path.close()

        cv.save()
        cv.clipPath(path)
        p.alpha = (255f * a).toInt()
        cv.drawBitmap(bmp, null, dest, p)
        p.alpha = 255

        // light falls off toward the terminator: bright at the lit limb, dusky where night starts
        val termX = cx + side * k * r
        p.shader = LinearGradient(
            cx + side * r, cy, termX, cy,
            intArrayOf(
                Color.argb((26f * a).toInt(), 255, 250, 228),
                Color.argb(0, 255, 250, 228),
                // strongest on a crescent, barely there at full moon
                Color.argb((118f * a * (1f - lit * 0.75f)).toInt(), 26, 30, 48)
            ),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        cv.drawRect(dest, p)

        // limb darkening, so the disc reads as a sphere and not a sticker
        p.shader = RadialGradient(
            cx, cy, r,
            intArrayOf(
                Color.argb(0, 20, 24, 40),
                Color.argb(0, 20, 24, 40),
                Color.argb((92f * a).toInt(), 20, 24, 40)
            ),
            floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP
        )
        cv.drawRect(dest, p)
        p.shader = null
        cv.restore()

        // a hair of light on the lit limb itself
        p.style = Paint.Style.STROKE
        p.strokeWidth = max(1f, r * 0.022f)
        p.color = Color.argb((150f * a * lit).toInt(), 255, 252, 238)
        val start = if (litOnRight) -90f else 90f
        cv.drawArc(dest, start, 180f, false, p)
        p.style = Paint.Style.FILL
    }

    /** The surface, painted once at 512px and reused by every scene and every frame. */
    private fun surface(): Bitmap {
        surface?.let { return it }
        val s = 512
        val c = s / 2f
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val rnd = Random(1407)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        val disc = Path().apply { addCircle(c, c, c, Path.Direction.CW) }
        cv.save()
        cv.clipPath(disc)

        // base regolith, lit a little from the upper left
        p.shader = RadialGradient(
            c - 0.34f * c, c - 0.38f * c, c * 1.85f,
            intArrayOf(
                Color.rgb(246, 240, 224),
                Color.rgb(222, 214, 193),
                Color.rgb(190, 183, 166),
                Color.rgb(150, 144, 130)
            ),
            floatArrayOf(0f, 0.45f, 0.78f, 1f), Shader.TileMode.CLAMP
        )
        cv.drawCircle(c, c, c, p)
        p.shader = null

        // the maria: big soft dark plains, roughly where they sit on the real moon
        // (x, y, radius) in units of the moon's radius, origin at its centre
        val maria = arrayOf(
            floatArrayOf(-0.55f, -0.02f, 0.30f),  // Oceanus Procellarum
            floatArrayOf(-0.36f, -0.36f, 0.23f),  // Mare Imbrium
            floatArrayOf(0.30f, -0.42f, 0.19f),   // Mare Serenitatis
            floatArrayOf(0.46f, -0.06f, 0.24f),   // Mare Tranquillitatis
            floatArrayOf(0.60f, 0.30f, 0.18f),    // Mare Fecunditatis
            floatArrayOf(-0.16f, 0.42f, 0.20f),   // Mare Nubium
            floatArrayOf(-0.52f, 0.32f, 0.12f),   // Mare Humorum
            floatArrayOf(0.72f, -0.36f, 0.11f),   // Mare Crisium
            floatArrayOf(0.04f, -0.14f, 0.14f),   // Mare Vaporum and friends
            floatArrayOf(0.20f, 0.36f, 0.13f)     // Mare Nectaris side
        )
        p.maskFilter = BlurMaskFilter(c * 0.045f, BlurMaskFilter.Blur.NORMAL)
        for (m in maria) {
            // overlapping blobs, so a mare has a coastline instead of a circle's edge
            repeat(7) {
                val bx = c + (m[0] + (rnd.nextFloat() - 0.5f) * m[2] * 0.9f) * c
                val by = c + (m[1] + (rnd.nextFloat() - 0.5f) * m[2] * 0.9f) * c
                val br = m[2] * c * (0.40f + rnd.nextFloat() * 0.30f)
                p.color = Color.argb(88 + rnd.nextInt(36), 86, 94, 110)
                cv.drawOval(RectF(bx - br, by - br * 0.82f, bx + br, by + br * 0.82f), p)
            }
        }
        p.maskFilter = null

        // bright highland patches between the maria, to break the surface up further
        p.maskFilter = BlurMaskFilter(c * 0.04f, BlurMaskFilter.Blur.NORMAL)
        repeat(26) {
            val ang = rnd.nextFloat() * 6.2832f
            val dist = sqrt(rnd.nextFloat()) * 0.88f
            val bx = c + cos(ang.toDouble()).toFloat() * dist * c
            val by = c + kotlin.math.sin(ang.toDouble()).toFloat() * dist * c
            val br = c * (0.05f + rnd.nextFloat() * 0.11f)
            p.color = Color.argb(14 + rnd.nextInt(16), 255, 252, 240)
            cv.drawCircle(bx, by, br, p)
        }
        p.maskFilter = null

        // Tycho's rays, faint, before the craters themselves
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        repeat(14) {
            val ang = rnd.nextFloat() * 6.2832f
            val len = c * (0.35f + rnd.nextFloat() * 0.5f)
            p.strokeWidth = c * (0.004f + rnd.nextFloat() * 0.008f)
            p.color = Color.argb(14 + rnd.nextInt(16), 255, 253, 244)
            cv.drawLine(
                c - 0.12f * c, c + 0.62f * c,
                c - 0.12f * c + cos(ang.toDouble()).toFloat() * len,
                c + 0.62f * c + kotlin.math.sin(ang.toDouble()).toFloat() * len, p
            )
        }
        p.style = Paint.Style.FILL

        // named craters, then a field of small ones
        val craters = arrayOf(
            floatArrayOf(-0.12f, 0.62f, 0.060f),  // Tycho
            floatArrayOf(-0.18f, -0.02f, 0.055f), // Copernicus
            floatArrayOf(-0.42f, 0.08f, 0.050f),  // Kepler
            floatArrayOf(-0.54f, -0.24f, 0.045f), // Aristarchus
            floatArrayOf(-0.22f, -0.58f, 0.055f), // Plato
            floatArrayOf(-0.26f, 0.74f, 0.072f),  // Clavius
            floatArrayOf(0.34f, 0.58f, 0.075f),   // Langrenus side
            floatArrayOf(0.10f, 0.10f, 0.055f),
            floatArrayOf(-0.62f, -0.46f, 0.060f),
            floatArrayOf(0.52f, -0.58f, 0.055f)
        )
        for (cr in craters) crater(cv, p, c + cr[0] * c, c + cr[1] * c, cr[2] * c, 1f)
        repeat(80) {
            val ang = rnd.nextFloat() * 6.2832f
            val dist = sqrt(rnd.nextFloat()) * 0.94f
            val x = c + cos(ang.toDouble()).toFloat() * dist * c
            val y = c + kotlin.math.sin(ang.toDouble()).toFloat() * dist * c
            val rr = c * (0.007f + rnd.nextFloat() * rnd.nextFloat() * 0.030f)
            crater(cv, p, x, y, rr, 0.55f + rnd.nextFloat() * 0.45f)
        }

        // fine grain over everything
        repeat(500) {
            val ang = rnd.nextFloat() * 6.2832f
            val dist = sqrt(rnd.nextFloat()) * 0.99f
            val x = c + cos(ang.toDouble()).toFloat() * dist * c
            val y = c + kotlin.math.sin(ang.toDouble()).toFloat() * dist * c
            val dark = rnd.nextBoolean()
            p.color = if (dark) Color.argb(12 + rnd.nextInt(18), 90, 88, 80)
                      else Color.argb(12 + rnd.nextInt(18), 255, 253, 246)
            cv.drawCircle(x, y, 0.7f + rnd.nextFloat() * 1.6f, p)
        }

        cv.restore()
        surface = b
        return b
    }

    /** One crater: a shadowed bowl, a darker floor and a bright rim on the sunward side. */
    private fun crater(cv: Canvas, p: Paint, x: Float, y: Float, r: Float, strength: Float) {
        if (r < 1.2f) {
            p.color = Color.argb((44f * strength).toInt(), 110, 106, 96)
            cv.drawCircle(x, y, r, p)
            return
        }
        // shadow thrown to the lower right of the bowl
        p.color = Color.argb((46f * strength).toInt(), 96, 94, 88)
        cv.drawCircle(x + r * 0.16f, y + r * 0.18f, r, p)
        // floor
        p.color = Color.argb((46f * strength).toInt(), 138, 133, 120)
        cv.drawCircle(x, y, r * 0.86f, p)
        p.color = Color.argb((26f * strength).toInt(), 112, 108, 100)
        cv.drawCircle(x + r * 0.14f, y + r * 0.16f, r * 0.58f, p)
        // lit rim on the upper-left wall
        p.style = Paint.Style.STROKE
        p.strokeWidth = max(1f, r * 0.14f)
        p.strokeCap = Paint.Cap.ROUND
        p.color = Color.argb((56f * strength).toInt(), 255, 252, 240)
        cv.drawArc(RectF(x - r, y - r, x + r, y + r), 128f, 128f, false, p)
        p.style = Paint.Style.FILL
    }
}
