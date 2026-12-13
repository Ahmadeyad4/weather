package com.example.weatherwall

import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.io.File
import kotlin.math.sin
import kotlin.random.Random

/**
 * Live wallpaper: draws the user's base image and animates the weather over it.
 * Rain and storm are drawn as water on a pane of glass: the picture is frosted and clear drops
 * (still, and running down leaving trails) reveal the sharp picture.
 */
class RainWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = WeatherEngine()

    inner class WeatherEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private var visible = false
        private var w = 0
        private var h = 0
        private var base: Bitmap? = null
        private var frost: Bitmap? = null
        private var cond = "clear"
        private var lastCheck = 0L
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val gp = Paint(Paint.FILTER_BITMAP_FLAG)
        private val rimDark = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.BLACK }
        private val rimLight = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
        private val hl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val path = Path()
        private val rect = RectF()
        private val dst = Rect()
        private val dens = resources.displayMetrics.density

        // snow particles
        private var n = 0
        private var px = FloatArray(0)
        private var py = FloatArray(0)
        private var pv = FloatArray(0)
        private var pl = FloatArray(0)
        private var ph = FloatArray(0)
        private var flash = 0
        private var fogShift = 0f

        // glass beads (still drops)
        private var nb = 0
        private var bx = FloatArray(0)
        private var by = FloatArray(0)
        private var br = FloatArray(0)
        private var bage = FloatArray(0)
        private var blife = FloatArray(0)

        // running drops
        private var nr = 0
        private var rx = FloatArray(0)
        private var ry = FloatArray(0)
        private var rr = FloatArray(0)
        private var rv = FloatArray(0)
        private var rt = FloatArray(0)
        private var rs = FloatArray(0)
        private var rtm = IntArray(0)
        private var rdead = IntArray(0)

        private val frame = object : Runnable {
            override fun run() {
                drawFrame()
                if (visible) handler.postDelayed(this, 33)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            w = width
            h = height
            dst.set(0, 0, w, h)
            loadBase()
            readCond(true)
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            handler.removeCallbacks(frame)
            if (v) {
                loadBase()
                readCond(true)
                handler.post(frame)
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(frame)
            base?.recycle()
            base = null
            frost?.recycle()
            frost = null
            super.onSurfaceDestroyed(holder)
        }

        private fun loadBase() {
            frost?.recycle()
            frost = null
            val f = File(filesDir, "base.jpg")
            if (!f.exists()) return
            base?.recycle()
            base = try { BitmapFactory.decodeFile(f.path) } catch (e: Throwable) { null }
        }

        /** Frosted copy of the picture: mostly blurred, slightly darkened. Built once. */
        private fun ensureFrost() {
            if (frost != null || w == 0) return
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

        private fun readCond(force: Boolean) {
            val now = System.currentTimeMillis()
            if (!force && now - lastCheck < 3000) return
            lastCheck = now
            val c = Core.prefs(this@RainWallpaperService).getString("cond", "clear") ?: "clear"
            if (force || c != cond) {
                cond = c
                initParticles()
            }
        }

        private fun initParticles() {
            n = if (cond == "snow") 140 else 0
            px = FloatArray(n) { Random.nextFloat() * w }
            py = FloatArray(n) { Random.nextFloat() * h }
            pv = FloatArray(n) { (1.2f + Random.nextFloat() * 3f) * dens }
            pl = FloatArray(n) { (1.5f + Random.nextFloat() * 3.5f) * dens }
            ph = FloatArray(n) { Random.nextFloat() * 6.28f }
            if (cond == "rain" || cond == "storm") initGlass()
        }

        private fun initGlass() {
            val storm = cond == "storm"
            nb = if (storm) 140 else 100
            nr = if (storm) 16 else 11
            bx = FloatArray(nb); by = FloatArray(nb); br = FloatArray(nb)
            bage = FloatArray(nb); blife = FloatArray(nb)
            rx = FloatArray(nr); ry = FloatArray(nr); rr = FloatArray(nr)
            rv = FloatArray(nr); rt = FloatArray(nr); rs = FloatArray(nr)
            rtm = IntArray(nr); rdead = IntArray(nr)
            for (i in 0 until nb) spawnBead(i, true)
            for (i in 0 until nr) spawnRunner(i, true)
        }

        private fun spawnBead(i: Int, initial: Boolean) {
            bx[i] = Random.nextFloat() * w
            by[i] = Random.nextFloat() * h
            val k = Random.nextFloat()
            br[i] = (1.5f + k * k * 5.5f) * dens
            blife[i] = 300f + Random.nextFloat() * 600f
            bage[i] = if (initial) Random.nextFloat() * blife[i] else 0f
        }

        private fun spawnRunner(i: Int, initial: Boolean) {
            rx[i] = Random.nextFloat() * w
            ry[i] = Random.nextFloat() * h * (if (initial) 0.5f else 0.12f)
            rr[i] = (5f + Random.nextFloat() * 5f) * dens
            rs[i] = ry[i]
            rv[i] = 0f
            rt[i] = 0f
            rtm[i] = 10 + Random.nextInt(40)
            rdead[i] = -1
        }

        private fun drawFrame() {
            readCond(false)
            val holder = surfaceHolder
            var cv: Canvas? = null
            try {
                cv = holder.lockCanvas() ?: return
                render(cv)
            } catch (e: Throwable) {
            } finally {
                if (cv != null) try { holder.unlockCanvasAndPost(cv) } catch (e: Throwable) {}
            }
        }

        /** A clear drop: shows the sharp picture inside a circle, with a dark top rim and bright bottom rim. */
        private fun drop(cv: Canvas, b: Bitmap, x: Float, y: Float, r: Float, a: Float) {
            if (a <= 0f) return
            cv.save()
            path.reset()
            path.addCircle(x, y, r, Path.Direction.CW)
            cv.clipPath(path)
            gp.alpha = (a * 255).toInt()
            cv.drawBitmap(b, null, dst, gp)
            cv.restore()
            val sw = maxOf(1f, r * 0.18f)
            rect.set(x - r, y - r, x + r, y + r)
            rimDark.strokeWidth = sw
            rimDark.alpha = (a * 110).toInt()
            cv.drawArc(rect, 190f, 160f, false, rimDark)
            rimLight.strokeWidth = sw
            rimLight.alpha = (a * 150).toInt()
            cv.drawArc(rect, 10f, 160f, false, rimLight)
            hl.alpha = (a * 220).toInt()
            cv.drawCircle(x - r * 0.38f, y - r * 0.42f, r * 0.2f, hl)
        }

        private fun trail(cv: Canvas, b: Bitmap, x: Float, y0: Float, y1: Float, r: Float, a: Float) {
            if (y1 <= y0 || a <= 0f) return
            cv.save()
            cv.clipRect(x - r * 0.28f, y0, x + r * 0.28f, y1)
            gp.alpha = (a * 255).toInt()
            cv.drawBitmap(b, null, dst, gp)
            cv.restore()
        }

        private fun glass(cv: Canvas, b: Bitmap, storm: Boolean, hf: Float) {
            for (i in 0 until nb) {
                bage[i] += 1f
                val age = bage[i]
                if (age > blife[i] + 30f) { spawnBead(i, false); continue }
                val a = minOf(1f, age / 15f) * (if (age > blife[i]) 1f - (age - blife[i]) / 30f else 1f)
                drop(cv, b, bx[i], by[i], br[i], a)
            }
            for (i in 0 until nr) {
                if (rdead[i] >= 0) {
                    rdead[i]++
                    val f = 1f - rdead[i] / 60f
                    if (f <= 0f) { spawnRunner(i, false); continue }
                    trail(cv, b, rx[i], rs[i], hf, rr[i], f * 0.8f)
                    continue
                }
                rtm[i]--
                if (rtm[i] <= 0) {
                    if (rt[i] > 0f) {
                        rt[i] = 0f
                        rtm[i] = 10 + Random.nextInt(50)
                    } else {
                        rt[i] = (1.2f + Random.nextFloat() * 3.2f) * dens
                        rtm[i] = 15 + Random.nextInt(60)
                    }
                }
                rv[i] += (rt[i] - rv[i]) * 0.2f
                ry[i] += rv[i]
                rx[i] += (Random.nextFloat() - 0.5f) * 0.25f * dens
                if (ry[i] > hf + rr[i]) { rdead[i] = 0; continue }
                trail(cv, b, rx[i], rs[i], ry[i], rr[i], 0.9f)
                drop(cv, b, rx[i], ry[i], rr[i], 1f)
            }
        }

        private fun render(cv: Canvas) {
            val b = base
            val isGlass = cond == "rain" || cond == "storm"
            if (isGlass) ensureFrost()
            val fr = frost
            if (isGlass && fr != null) cv.drawBitmap(fr, 0f, 0f, null)
            else if (b != null) cv.drawBitmap(b, null, dst, null)
            else cv.drawColor(Color.rgb(20, 30, 50))
            val wf = w.toFloat()
            val hf = h.toFloat()
            when (cond) {
                "rain", "storm" -> {
                    if (b == null || fr == null) return
                    val storm = cond == "storm"
                    if (storm) {
                        paint.style = Paint.Style.FILL
                        paint.color = Color.argb(55, 0, 0, 0)
                        cv.drawRect(0f, 0f, wf, hf, paint)
                    }
                    glass(cv, b, storm, hf)
                    if (storm) {
                        if (flash == 0 && Random.nextFloat() < 0.006f) flash = 7
                        if (flash > 0) {
                            paint.style = Paint.Style.FILL
                            paint.color = Color.argb(flash * 20, 255, 255, 255)
                            cv.drawRect(0f, 0f, wf, hf, paint)
                            flash--
                        }
                    }
                }
                "snow" -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.argb(45, 255, 255, 255)
                    cv.drawRect(0f, 0f, wf, hf, paint)
                    paint.color = Color.argb(220, 255, 255, 255)
                    for (i in 0 until n) {
                        cv.drawCircle(px[i], py[i], pl[i], paint)
                        ph[i] += 0.04f
                        py[i] += pv[i]
                        px[i] += sin(ph[i]) * 1.2f * dens
                        if (py[i] > hf + pl[i]) {
                            py[i] = -pl[i]
                            px[i] = Random.nextFloat() * wf
                        }
                    }
                }
                "fog" -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.argb(110, 200, 205, 212)
                    cv.drawRect(0f, 0f, wf, hf, paint)
                    fogShift += 0.6f * dens
                    if (fogShift > wf) fogShift = 0f
                    paint.color = Color.argb(40, 255, 255, 255)
                    for (k in 0 until 3) {
                        val cx = ((fogShift + k * wf / 3f) % (wf * 1.4f)) - wf * 0.2f
                        cv.drawCircle(cx, hf * (0.25f + 0.25f * k), wf * 0.55f, paint)
                    }
                }
                else -> {}
            }
        }
    }
}
