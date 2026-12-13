package com.example.weatherwall

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.io.File
import kotlin.math.abs

/**
 * Live wallpaper: draws the user's base image and animates the weather over it with [WeatherRenderer].
 * The rain style comes from the settings and the amount of rain follows the real precipitation:
 * the heavier it rains, the more rain is drawn.
 */
class RainWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = WeatherEngine()

    inner class WeatherEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private var visible = false
        private var base: Bitmap? = null
        private var cond = "clear"
        private var style = ""
        private var level = -1f
        private var wind = -1f
        private var east = 0f
        private var lastCheck = 0L
        private val fx = WeatherRenderer(resources.displayMetrics.density)
        private val farmScene = FarmScene()
        private var farmOn = false

        private val frame = object : Runnable {
            override fun run() {
                drawFrame()
                if (visible) handler.postDelayed(this, if (fx.lite) 66L else 33L)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            fx.resize(width, height)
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
            fx.setBase(null)
            base?.recycle()
            base = null
            fx.release()
            super.onSurfaceDestroyed(holder)
        }

        private fun loadBase() {
            val f = File(filesDir, "base.jpg")
            if (!f.exists()) return
            fx.setBase(null)
            base?.recycle()
            base = try { BitmapFactory.decodeFile(f.path) } catch (e: Throwable) { null }
            fx.setBase(base)
        }

        private fun readCond(force: Boolean) {
            val now = System.currentTimeMillis()
            if (!force && now - lastCheck < 3000) return
            lastCheck = now
            val ctx = this@RainWallpaperService
            val c = Core.prefs(ctx).getString("cond", "clear") ?: "clear"
            val s = Fx.style(ctx)
            val k = Fx.levelOf(ctx, c)
            fx.setTime(Fx.timeTint(ctx))
            fx.lightning = Fx.lightningOn(ctx)
            fx.lite = Fx.saverOn(ctx)
            val fo = Fx.farmOn(ctx)
            if (fo) farmScene.sync(ctx)
            if (fo != farmOn || force) fx.farm = if (fo) farmScene else null
            val wd = Fx.wind01(ctx)
            val ea = Fx.windEast(ctx)
            if (force || fo != farmOn || c != cond || s != style || abs(k - level) > 0.04f || abs(wd - wind) > 0.06f || (ea > 0.15f) != (east > 0.15f)) {
                farmOn = fo
                cond = c
                style = s
                level = k
                wind = wd
                east = ea
                fx.configure(cond, style, level, wind, east)
            }
        }

        private fun drawFrame() {
            readCond(false)
            val holder = surfaceHolder
            var cv: Canvas? = null
            try {
                cv = holder.lockCanvas() ?: return
                fx.step()
                fx.draw(cv)
            } catch (e: Throwable) {
            } finally {
                if (cv != null) try { holder.unlockCanvasAndPost(cv) } catch (e: Throwable) {}
            }
        }
    }
}
