package com.example.weatherwall

import android.content.Context
import android.media.AudioTrack

/**
 * Plays the farm's sounds while the app is open: wind and birds by day, crickets at night, a crackling fire
 * when the house is open, and animal calls now and then. Follows the same sound switch and volume as the rain.
 */
object FarmSound {
    private class Loop(val gen: () -> ShortArray) {
        var pcm: ShortArray? = null
        var track: AudioTrack? = null
        var vol = 0f
        var on = false
    }

    private val day = Loop { FarmSynth.daytime() }
    private val night = Loop { FarmSynth.crickets() }
    private val fire = Loop { FarmSynth.fire() }
    private val shotPcm = arrayOfNulls<ShortArray>(6)
    private val shotTrack = arrayOfNulls<AudioTrack>(6)
    private val shotAt = LongArray(6)
    private val shotGap = longArrayOf(6000L, 3000L, 3000L, 6000L, 5000L, 400L)
    private val shotGain = floatArrayOf(0.6f, 0.45f, 0.6f, 0.4f, 0.5f, 0.6f)
    private var active = false

    /** Called with the rain sound's update: on only when sound is enabled and the farm is the wallpaper. */
    fun update(c: Context) {
        active = RainSound.enabled(c) && Fx.farmOn(c)
        if (!active) stop()
        else active = true
    }

    /** Levels of the ambient layers (0..1), from the farm scene a few times a second. */
    fun ambient(c: Context, d: Float, n: Float, f: Float) {
        if (!active) return
        val vm = RainSound.volume(c)
        drive(day, d * vm)
        drive(night, n * vm * 0.8f)
        drive(fire, f * vm)
    }

    private fun drive(l: Loop, target: Float) {
        l.vol += (target - l.vol) * 0.35f
        try {
            if (l.vol < 0.02f) {
                if (l.on) { l.track?.pause(); l.on = false }
                return
            }
            var t = l.track
            if (t == null) {
                val data = l.pcm ?: l.gen().also { l.pcm = it }
                t = RainSound.makeTrack(data)
                t.setLoopPoints(0, data.size, -1)
                l.track = t
            }
            t.setVolume(l.vol.coerceIn(0f, 1f))
            if (!l.on) { t.play(); l.on = true }
        } catch (e: Throwable) {
            release(l)
        }
    }

    /** One animal call or firework bang ([FarmSynth.CROW] ... [FarmSynth.POP]). */
    fun play(c: Context, kind: Int) {
        if (!active || kind !in 0..5) return
        val now = System.currentTimeMillis()
        if (now - shotAt[kind] < shotGap[kind]) return
        shotAt[kind] = now
        try {
            val data = shotPcm[kind] ?: FarmSynth.shot(kind).also { shotPcm[kind] = it }
            shotTrack[kind]?.let {
                try { it.stop() } catch (e: Throwable) {}
                try { it.release() } catch (e: Throwable) {}
            }
            val t = RainSound.makeTrack(data)
            t.setVolume((shotGain[kind] * RainSound.volume(c)).coerceIn(0f, 1f))
            t.play()
            shotTrack[kind] = t
        } catch (e: Throwable) {
        }
    }

    private fun release(l: Loop) {
        l.vol = 0f
        l.on = false
        val t = l.track ?: return
        l.track = null
        try { t.stop() } catch (e: Throwable) {}
        try { t.release() } catch (e: Throwable) {}
    }

    fun stop() {
        active = false
        release(day)
        release(night)
        release(fire)
        for (i in shotTrack.indices) {
            shotTrack[i]?.let {
                try { it.stop() } catch (e: Throwable) {}
                try { it.release() } catch (e: Throwable) {}
            }
            shotTrack[i] = null
        }
    }
}
