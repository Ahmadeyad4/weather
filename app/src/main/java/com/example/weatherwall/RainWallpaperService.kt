package com.example.weatherwall

import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.io.File
import kotlin.math.sin
import kotlin.random.Random

/** Live wallpaper: draws the user's base image with animated rain / snow / storm / fog on top. */
class RainWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = WeatherEngine()

    inner class WeatherEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private var visible = false
        private var w = 0
        private var h = 0
        private var base: Bitmap? = null
        private var cond = "clear"
        private var lastCheck = 0L
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dst = Rect()
        private val dens = resources.displayMetrics.density

        private var n = 0
        private var px = FloatArray(0)
        private var py = FloatArray(0)
        private var pv = FloatArray(0)
        private var pl = FloatArray(0)
        private var ph = FloatArray(0)
        private var flash = 0
        private var fogShift = 0f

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
            super.onSurfaceDestroyed(holder)
        }

        private fun loadBase() {
            val f = File(filesDir, "base.jpg")
            if (!f.exists()) return
            base?.recycle()
            base = try { BitmapFactory.decodeFile(f.path) } catch (e: Throwable) { null }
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
            n = when (cond) {
                "rain" -> 200
                "storm" -> 340
                "snow" -> 140
                else -> 0
            }
            px = FloatArray(n) { Random.nextFloat() * w }
            py = FloatArray(n) { Random.nextFloat() * h }
            pv = FloatArray(n)
            pl = FloatArray(n)
            ph = FloatArray(n) { Random.nextFloat() * 6.28f }
            for (i in 0 until n) respeed(i)
        }

        private fun respeed(i: Int) {
            if (cond == "snow") {
                pv[i] = (1.2f + Random.nextFloat() * 3f) * dens
                pl[i] = (1.5f + Random.nextFloat() * 3.5f) * dens
            } else {
                pv[i] = (14f + Random.nextFloat() * 14f) * dens
                pl[i] = (14f + Random.nextFloat() * 22f) * dens
            }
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

        /** On Android 14+ the effects are drawn only when this engine serves the lock screen. */
        private fun effectsOn(): Boolean =
            android.os.Build.VERSION.SDK_INT < 34 ||
                (wallpaperFlags and android.app.WallpaperManager.FLAG_LOCK) != 0

        private fun render(cv: Canvas) {
            val b = base
            if (b != null) cv.drawBitmap(b, null, dst, null) else cv.drawColor(Color.rgb(20, 30, 50))
            if (!effectsOn()) return
            val wf = w.toFloat()
            val hf = h.toFloat()
            when (cond) {
                "rain", "storm" -> {
                    val storm = cond == "storm"
                    paint.style = Paint.Style.FILL
                    paint.color = Color.argb(if (storm) 110 else 70, 10, 20, 40)
                    cv.drawRect(0f, 0f, wf, hf, paint)
                    paint.strokeCap = Paint.Cap.ROUND
                    paint.strokeWidth = 1.6f * dens
                    paint.color = Color.argb(150, 200, 225, 255)
                    for (i in 0 until n) {
                        cv.drawLine(px[i], py[i], px[i] - pl[i] * 0.2f, py[i] + pl[i], paint)
                        py[i] += pv[i]
                        px[i] -= pv[i] * 0.2f
                        if (py[i] > hf) {
                            py[i] = -pl[i]
                            px[i] = Random.nextFloat() * (wf + hf * 0.2f)
                            respeed(i)
                        }
                    }
                    if (storm) {
                        if (flash == 0 && Random.nextFloat() < 0.006f) flash = 7
                        if (flash > 0) {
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
