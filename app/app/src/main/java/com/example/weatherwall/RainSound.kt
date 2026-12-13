package com.example.weatherwall

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.sqrt

/**
 * Rain sound made in code (no audio file): looped hiss + drops. Plays only inside the app while the
 * weather is rain/storm, and gets louder the heavier the rain.
 */
object RainSound {
    private const val SR = 22050
    private var track: AudioTrack? = null
    private var pcm: ShortArray? = null

    fun enabled(c: Context) = Core.prefs(c).getBoolean("sound", true)

    fun setEnabled(c: Context, on: Boolean) {
        Core.prefs(c).edit().putBoolean("sound", on).apply()
        if (!on) stop()
    }

    /** Starts, adjusts or stops the sound for the given condition and rain level (0..1). */
    fun update(c: Context, cond: String, level: Float) {
        if (!enabled(c) || (cond != "rain" && cond != "storm")) {
            stop()
            return
        }
        val k = if (cond == "storm") maxOf(level, 0.6f) else level
        val vol = (0.10f + 0.90f * k).coerceIn(0.05f, 1f)
        try {
            var t = track
            if (t == null) {
                val data = pcm ?: synth().also { pcm = it }
                t = AudioTrack.Builder()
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
                t.setLoopPoints(0, data.size, -1)
                track = t
                t.setVolume(vol)
                t.play()
            } else {
                t.setVolume(vol)
                if (t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
            }
        } catch (e: Throwable) {
            stop()
        }
    }

    fun stop() {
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
