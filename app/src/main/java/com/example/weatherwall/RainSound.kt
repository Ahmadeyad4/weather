package com.example.weatherwall

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Rain sound made in code (no audio file): looped hiss + drops. Plays only inside the app while the
 * weather is rain/storm, and gets louder the heavier the rain.
 */
object RainSound {
    private const val SR = 22050
    private var track: AudioTrack? = null
    private var pcm: ShortArray? = null
    private var thunderTrack: AudioTrack? = null
    private var thunderPcm: ShortArray? = null
    private val handler = Handler(Looper.getMainLooper())

    fun enabled(c: Context) = Core.prefs(c).getBoolean("sound", true)

    /** Master volume of rain and thunder, 0..1. */
    fun volume(c: Context) = Core.prefs(c).getFloat("snd_vol", 0.8f)

    fun setVolume(c: Context, v: Float) = Core.prefs(c).edit().putFloat("snd_vol", v).apply()

    fun setEnabled(c: Context, on: Boolean) {
        Core.prefs(c).edit().putBoolean("sound", on).apply()
        if (!on) stop()
    }

    /** Starts, adjusts or stops the sound for the given condition and rain level (0..1). */
    fun update(c: Context, cond: String, level: Float) {
        FarmSound.update(c)
        if (!enabled(c) || Fx.earthOn(c) || (cond != "rain" && cond != "storm")) {
            stopRain()
            return
        }
        val k = if (cond == "storm") maxOf(level, 0.6f) else level
        val vol = ((0.10f + 0.90f * k) * volume(c)).coerceIn(0f, 1f)
        try {
            var t = track
            if (t == null) {
                val data = pcm ?: synth().also { pcm = it }
                t = makeTrack(data)
                t.setLoopPoints(0, data.size, -1)
                track = t
                t.setVolume(vol)
                t.play()
            } else {
                t.setVolume(vol)
                if (t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
            }
        } catch (e: Throwable) {
            stopRain()
        }
    }

    internal fun makeTrack(data: ShortArray): AudioTrack {
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SR)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(data.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        t.write(data, 0, data.size)
        return t
    }

    /** Thunder after a lightning strike: the farther the strike ([far] 0..1) the later and the softer. Only while the rain sound is playing. */
    fun thunder(c: Context, far: Float) {
        if (!enabled(c) || track == null) return
        val vm = volume(c)
        handler.postDelayed({ playThunder(far, vm) }, (250 + far * 2200f).toLong())
    }

    private fun playThunder(far: Float, vm: Float) {
        if (track == null) return
        try {
            val data = thunderPcm ?: synthThunder().also { thunderPcm = it }
            thunderTrack?.let {
                try { it.stop() } catch (e: Throwable) {}
                try { it.release() } catch (e: Throwable) {}
            }
            val t = makeTrack(data)
            t.setVolume(((0.95f - 0.55f * far) * vm).coerceIn(0f, 1f))
            t.play()
            thunderTrack = t
        } catch (e: Throwable) {
        }
    }

    /** 3 seconds of thunder: a short crack, then a low rolling rumble that fades out. */
    private fun synthThunder(): ShortArray {
        val len = (SR * 3.2f).toInt()
        val r = java.util.Random(11)
        val out = FloatArray(len)
        var lp = 0f
        var lp2 = 0f
        for (i in 0 until len) {
            val t = i.toFloat() / SR
            val x = r.nextFloat() * 2f - 1f
            lp += (x - lp) * 0.035f
            lp2 += (lp - lp2) * 0.2f
            val env = (1f - exp(-t * 30f)) * exp(-t * 1.1f)
            val roll = 0.65f + 0.35f * sin(t * 9f + 2f * sin(t * 3f))
            val crack = if (t < 0.12f) x * exp(-t * 35f) * 0.8f else 0f
            out[i] = lp2 * env * roll * 3.5f + crack
        }
        var peak = 0.0001f
        for (v in out) if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v)
        val g = 0.9f * 32767f / peak
        return ShortArray(len) { (out[it] * g).toInt().coerceIn(-32768, 32767).toShort() }
    }

    /** Stops everything: the rain, the thunder and the farm sounds. */
    fun stop() {
        stopRain()
        FarmSound.stop()
    }

    private fun stopRain() {
        handler.removeCallbacksAndMessages(null)
        thunderTrack?.let {
            try { it.stop() } catch (e: Throwable) {}
            try { it.release() } catch (e: Throwable) {}
        }
        thunderTrack = null
        val t = track ?: return
        track = null
        try { t.stop() } catch (e: Throwable) {}
        try { t.release() } catch (e: Throwable) {}
    }

    /** 6 seconds of soft rain: low-passed noise with the slow rumble removed, plus random small drops. */
    private fun synth(): ShortArray {
        val len = SR * 6
        val fade = SR / 2
        val total = len + fade
        val r = java.util.Random(7)
        val raw = FloatArray(total)
        var lp = 0f
        var hp = 0f
        var drop = 0f
        for (i in 0 until total) {
            val x = r.nextFloat() * 2f - 1f
            lp += (x - lp) * 0.45f
            hp += (lp - hp) * 0.02f
            val hiss = lp - hp
            if (r.nextFloat() < 0.0025f) drop = 0.5f + r.nextFloat() * 0.5f
            val dn = drop * (r.nextFloat() * 2f - 1f)
            drop *= 0.86f
            raw[i] = hiss * 0.55f + dn * 0.7f
        }
        // cross-fade the tail into the head so the loop has no seam
        val out = FloatArray(len)
        for (i in 0 until len) {
            out[i] = if (i < fade) {
                val t = i.toFloat() / fade
                raw[i] * sqrt(t) + raw[len + i] * sqrt(1f - t)
            } else raw[i]
        }
        var peak = 0.0001f
        for (v in out) if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v)
        val g = 0.85f * 32767f / peak
        return ShortArray(len) { (out[it] * g).toInt().coerceIn(-32768, 32767).toShort() }
    }
}
