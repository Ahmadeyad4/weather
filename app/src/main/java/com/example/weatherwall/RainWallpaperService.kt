package com.example.weatherwall

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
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
        private val earthScene = EarthScene()
        private var earthOn = false
        private var downX = 0f
        private var downY = 0f
        private var downT = 0L
        private var lastTap = 0L
        private var lockedNow = false
        /** A new picture needs a short simulation first, so the still frame already has its drops and ripples. */
        private var needsWarm = true
        private var sawLock = Core.prefs(this@RainWallpaperService).getBoolean("saw_keyguard", false)

        /**
         * When the screen goes off the picture that is left on the surface is what shows first when it is switched on again.
         * So the globe is drawn once more in the lock-screen view right then, and the lock screen never flashes the home view.
         */
        private val screenOff = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                val secure = try { km?.isKeyguardSecure == true } catch (e: Throwable) { false }
                if (!sawLock && !secure) return
                lockedNow = true
                earthScene.setLocked(true, false)
                drawFrame(true)
            }
        }
        private var lastLockCheck = 0L
        private var lockSeenAt = 0L
        /** Unlocking is an event, not something to poll for: this fires once when it happens. */
        private val userPresent = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                lockedNow = false
                lockSeenAt = 0L
                earthScene.setLocked(false, visible)
                if (visible) drawFrame(true)
            }
        }

        private val frame = object : Runnable {
            override fun run() {
                val t0 = android.os.SystemClock.uptimeMillis()
                drawFrame()
                // the time the drawing took counts toward the wait, so a slow frame is not followed by a pause on top of it
                val wait = (if (earthOn && earthScene.busy) 16L else if (!lockedNow) 500L else if (fx.lite) 66L else 33L) - (android.os.SystemClock.uptimeMillis() - t0)
                if (visible) handler.postDelayed(this, if (wait > 0L) wait else 0L)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            try { registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF)) } catch (e: Throwable) {}
            try { registerReceiver(userPresent, IntentFilter(Intent.ACTION_USER_PRESENT)) } catch (e: Throwable) {}
        }

        override fun onDestroy() {
            try { unregisterReceiver(screenOff) } catch (e: Throwable) {}
            try { unregisterReceiver(userPresent) } catch (e: Throwable) {}
            super.onDestroy()
        }

        /** The globe stays where it is: a tap on the wallpaper does nothing. The view is chosen inside the app only. */
        private fun earthTap() {}

        override fun onTouchEvent(event: MotionEvent) {
            super.onTouchEvent(event)
            if (!earthOn) return
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    downT = System.currentTimeMillis()
                }
                MotionEvent.ACTION_UP -> {
                    val slop = 24f * resources.displayMetrics.density
                    val quick = System.currentTimeMillis() - downT < 400L
                    if (quick && abs(event.x - downX) < slop && abs(event.y - downY) < slop) earthTap()
                }
            }
        }

        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP) earthTap()
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        /**
         * Lock screen or home screen? The Earth keeps a view for each; when the phone gets unlocked while the wallpaper
         * is on screen the globe glides from the lock view to the home view. [force]: no glide, jump to the right view.
         */
        private fun checkLock(force: Boolean) {
            val now = System.currentTimeMillis()
            if (!force && now - lastLockCheck < 30L) return
            lastLockCheck = now
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return
            val l = try { km.isKeyguardLocked } catch (e: Throwable) { false }
            if (l && !sawLock) {
                sawLock = true
                Core.prefs(this@RainWallpaperService).edit().putBoolean("saw_keyguard", true).apply()
            }
            // a brief locked reading while the home screen is up is a flicker,
            // not a lock: only believe it if it stays, so the fog cannot
            // vanish and return on its own. Unlocking is believed at once.
            if (l && !lockedNow && !force) {
                if (lockSeenAt == 0L) lockSeenAt = now
                if (now - lockSeenAt < 700L) return
            } else {
                lockSeenAt = 0L
            }
            if (force || l != lockedNow) {
                lockedNow = l
                // fade with the unlock animation, so the fog settles in smoothly
                earthScene.setLocked(l, visible)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            // one screen-sized picture, no scrolling crop: the same scene on lock and home
            try { WallpaperManager.getInstance(this@RainWallpaperService).suggestDesiredDimensions(width, height) } catch (e: Throwable) {}
            fx.resize(width, height)
            needsWarm = true
            loadBase()
            readCond(true)
            checkLock(false)
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            handler.removeCallbacks(frame)
            if (v) {
                loadBase()
                readCond(true)
                checkLock(false)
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
            earthScene.release()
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
            val eo = Fx.earthOn(ctx)
            if (eo) earthScene.sync(ctx) else if (earthOn) earthScene.release()
            if (eo != earthOn || force) fx.earth = if (eo) earthScene else null
            if (fo != farmOn || force) fx.farm = if (fo) farmScene else null
            val wd = Fx.wind01(ctx)
            val ea = Fx.windEast(ctx)
            if (force || fo != farmOn || eo != earthOn || c != cond || s != style || abs(k - level) > 0.04f || abs(wd - wind) > 0.06f || (ea > 0.15f) != (east > 0.15f)) {
                farmOn = fo
                earthOn = eo
                cond = c
                style = s
                level = k
                wind = wd
                east = ea
                fx.configure(cond, style, level, wind, east)
                needsWarm = true
            }
        }

        private fun drawFrame(skipLock: Boolean = false) {
            // Samsung can run one engine for the lock screen and one for the
            // home screen on the same surface; each must draw only its own
            // screen, or the clear and foggy pictures take turns flickering
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val flags = try { wallpaperFlags } catch (e: Throwable) { 0 }
                if (flags == WallpaperManager.FLAG_LOCK && !lockedNow) return
                if (flags == WallpaperManager.FLAG_SYSTEM && lockedNow) return
            }
            readCond(false)
            // no lock polling while drawing: lock state changes arrive as
            // events (screen off, user present, visibility), so the home
            // picture and its fog stay exactly as stored
            val holder = surfaceHolder
            var cv: Canvas? = null
            try {
                // drawn by the graphics chip: much faster at full screen size
                cv = (if (android.os.Build.VERSION.SDK_INT >= 26) holder.lockHardwareCanvas() else holder.lockCanvas()) ?: return
                if (needsWarm) {
                    needsWarm = false
                    fx.still = false
                    fx.warmUp(60)
                }
                // moving on the lock screen only; still on the home screen
                fx.still = !lockedNow
                fx.step()
                fx.draw(cv)
            } catch (e: Throwable) {
            } finally {
                if (cv != null) try { holder.unlockCanvasAndPost(cv) } catch (e: Throwable) {}
            }
        }
    }
}
