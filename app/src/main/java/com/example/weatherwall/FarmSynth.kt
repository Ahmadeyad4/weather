package com.example.weatherwall

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Farm sounds made in code (no audio files): crickets, birds and wind, a crackling fire, and animal calls. */
object FarmSynth {
    const val SR = 22050
    private const val PIF = 3.14159265f
    private const val TAU = 6.2831853f

    // one-shot sounds
    const val CROW = 0
    const val CLUCK = 1
    const val BARK = 2
    const val MEOW = 3
    const val BAA = 4
    const val POP = 5

    fun shot(kind: Int): ShortArray = when (kind) {
        CROW -> crow()
        CLUCK -> cluck()
        BARK -> bark()
        MEOW -> meow()
        BAA -> baa()
        else -> pop()
    }

    private fun norm(a: FloatArray, peak: Float): ShortArray {
        var m = 0.0001f
        for (v in a) if (abs(v) > m) m = abs(v)
        val g = peak * 32767f / m
        return ShortArray(a.size) { (a[it] * g).toInt().coerceIn(-32768, 32767).toShort() }
    }

    private fun unit(a: FloatArray): FloatArray {
        var m = 0.0001f
        for (v in a) if (abs(v) > m) m = abs(v)
        for (i in a.indices) a[i] /= m
        return a
    }

    /** Low-passed noise that loops without a seam: the tail is cross-faded into the head. */
    private fun loopNoise(len: Int, coef: Float, seed: Long): FloatArray {
        val fade = SR / 2
        val r = java.util.Random(seed)
        val raw = FloatArray(len + fade)
        var lp = 0f
        for (i in raw.indices) {
            lp += ((r.nextFloat() * 2f - 1f) - lp) * coef
            raw[i] = lp
        }
        val out = FloatArray(len)
        for (i in 0 until len) {
            out[i] = if (i < fade) {
                val t = i.toFloat() / fade
                raw[i] * sqrt(t) + raw[len + i] * sqrt(1f - t)
            } else raw[i]
        }
        return out
    }

    /** Three crickets: short trills of pulses, each at its own pitch and rhythm. The 4 s loop is seamless. */
    fun crickets(): ShortArray {
        val len = SR * 4
        val out = FloatArray(len)
        val freqs = floatArrayOf(4300f, 4650f, 5000f)
        val periods = floatArrayOf(0.25f, 0.2f, 0.4f)
        val offs = floatArrayOf(0f, 0.07f, 0.13f)
        for (i in 0 until len) {
            val t = i.toFloat() / SR
            var v = 0f
            for (c in 0 until 3) {
                val ph = (t + offs[c]) % periods[c]
                val pulse = (ph / 0.03f).toInt()
                if (pulse < 3) {
                    val local = ph - pulse * 0.03f
                    if (local < 0.018f) {
                        val e = sin(PIF * local / 0.018f)
                        v += sin(TAU * freqs[c] * t) * e * e * 0.3f
                    }
                }
            }
            out[i] = v
        }
        return norm(out, 0.7f)
    }

    /** Soft wind with a few birds chirping now and then (8 s loop). */
    fun daytime(): ShortArray {
        val len = SR * 8
        val wind = unit(loopNoise(len, 0.015f, 5))
        val out = FloatArray(len)
        for (i in 0 until len) {
            val t = i.toFloat() / SR
            out[i] = wind[i] * 0.3f * (0.8f + 0.2f * sin(TAU * t / 4f))
        }
        val r = java.util.Random(9)
        for (k in 0 until 9) {
            var pos = ((0.4f + r.nextFloat() * 6.8f) * SR).toInt()
            val notes = 1 + r.nextInt(3)
            val f0 = 2300f + r.nextFloat() * 2200f
            val f1 = f0 * (0.7f + r.nextFloat() * 0.8f)
            val dur = (SR * (0.09f + r.nextFloat() * 0.09f)).toInt()
            var ph = 0f
            for (n in 0 until notes) {
                for (j in 0 until dur) {
                    val idx = pos + j
                    if (idx >= len) break
                    val fr = j.toFloat() / dur
                    ph += TAU * (f0 + (f1 - f0) * fr) / SR
                    val env = max(0f, sin(PIF * fr))
                    out[idx] += sin(ph) * env * sqrt(env) * 0.45f
                }
                pos += dur + (SR * 0.06f).toInt()
            }
        }
        return norm(out, 0.7f)
    }

    /** Fire: a low roar with random little pops (4 s loop). */
    fun fire(): ShortArray {
        val len = SR * 4
        val base = unit(loopNoise(len, 0.05f, 31))
        val out = FloatArray(len)
        for (i in 0 until len) {
            val t = i.toFloat() / SR
            out[i] = base[i] * (0.5f + 0.15f * sin(TAU * t * 0.5f))
        }
        val r = java.util.Random(33)
        for (k in 0 until 28) {
            val st = (r.nextFloat() * (len - SR / 10)).toInt()
            val dur = (SR * (0.006f + r.nextFloat() * 0.02f)).toInt()
            val amp = 0.25f + r.nextFloat() * 0.75f
            var lp = 0f
            for (j in 0 until dur) {
                val x = r.nextFloat() * 2f - 1f
                lp += (x - lp) * 0.5f
                out[st + j] += (x - lp) * amp * exp(-6f * j / dur)
            }
        }
        return norm(out, 0.8f)
    }

    /** Adds one voiced sound (a pitch glide with harmonics) into [out]. */
    private fun addVoice(
        out: FloatArray, start: Float, dur: Float, harm: FloatArray, f0: Float, f1: Float,
        amp: Float, decay: Float, smooth: Boolean = false, arch: Float = 0f,
        vibHz: Float = 0f, vibDepth: Float = 0f, noise: Float = 0f, seed: Long = 1
    ) {
        val s0 = (start * SR).toInt()
        val n = (dur * SR).toInt()
        val r = java.util.Random(seed)
        var ph = 0f
        for (j in 0 until n) {
            val i = s0 + j
            if (i >= out.size) break
            val t = j.toFloat() / SR
            val u = j.toFloat() / n
            var f = f0 + (f1 - f0) * u + arch * sin(PIF * u)
            if (vibHz > 0f) f *= 1f + vibDepth * sin(TAU * vibHz * t)
            ph += TAU * f / SR
            var v = 0f
            for (h in harm.indices) v += sin(ph * (h + 1)) * harm[h]
            v += noise * (r.nextFloat() * 2f - 1f)
            val env = if (smooth) sqrt(max(0f, sin(PIF * u))) else min(1f, t / 0.008f) * exp(-t * decay)
            out[i] += v * env * amp
        }
    }

    private fun crow(): ShortArray {
        val out = FloatArray((SR * 1.7f).toInt())
        val h = floatArrayOf(1f, 0.7f, 0.55f, 0.4f, 0.25f, 0.15f)
        addVoice(out, 0f, 0.2f, h, 520f, 880f, 0.8f, 0f, smooth = true, noise = 0.05f)
        addVoice(out, 0.26f, 0.32f, h, 760f, 980f, 1f, 0f, smooth = true, noise = 0.05f)
        addVoice(out, 0.64f, 0.95f, h, 980f, 600f, 0.9f, 1.6f, vibHz = 7f, vibDepth = 0.02f, noise = 0.05f)
        return norm(out, 0.85f)
    }

    private fun cluck(): ShortArray {
        val out = FloatArray((SR * 0.6f).toInt())
        val h = floatArrayOf(1f, 0.6f, 0.4f, 0.2f)
        addVoice(out, 0f, 0.09f, h, 700f, 480f, 0.8f, 25f, noise = 0.1f)
        addVoice(out, 0.14f, 0.09f, h, 700f, 480f, 0.8f, 25f, noise = 0.1f, seed = 2)
        addVoice(out, 0.30f, 0.16f, h, 620f, 420f, 1f, 12f, noise = 0.1f, seed = 3)
        return norm(out, 0.85f)
    }

    private fun bark(): ShortArray {
        val out = FloatArray((SR * 0.55f).toInt())
        val h = floatArrayOf(1f, 0.8f, 0.6f, 0.5f, 0.3f, 0.2f)
        addVoice(out, 0f, 0.17f, h, 430f, 300f, 1f, 14f, noise = 0.35f)
        addVoice(out, 0.27f, 0.2f, h, 400f, 270f, 1f, 11f, noise = 0.35f, seed = 2)
        return norm(out, 0.85f)
    }

    private fun meow(): ShortArray {
        val out = FloatArray((SR * 0.9f).toInt())
        val h = floatArrayOf(1f, 0.7f, 0.5f, 0.3f, 0.15f)
        addVoice(out, 0f, 0.85f, h, 450f, 430f, 1f, 0f, smooth = true, arch = 380f, vibHz = 6f, vibDepth = 0.02f, noise = 0.03f)
        return norm(out, 0.8f)
    }

    private fun baa(): ShortArray {
        val out = FloatArray((SR * 1.0f).toInt())
        val h = floatArrayOf(1f, 0.9f, 0.8f, 0.7f, 0.6f, 0.5f, 0.4f, 0.3f)
        addVoice(out, 0f, 0.9f, h, 330f, 290f, 1f, 1.2f, vibHz = 24f, vibDepth = 0.09f, noise = 0.12f)
        return norm(out, 0.8f)
    }

    /** A firework bang: a sharp crack followed by a low rumble. */
    private fun pop(): ShortArray {
        val len = (SR * 0.9f).toInt()
        val r = java.util.Random(77)
        val out = FloatArray(len)
        var lp = 0f
        var lp2 = 0f
        for (i in 0 until len) {
            val t = i.toFloat() / SR
            val x = r.nextFloat() * 2f - 1f
            lp += (x - lp) * 0.3f
            lp2 += (x - lp2) * 0.04f
            out[i] = lp * exp(-t * 14f) + lp2 * 3f * exp(-t * 5f)
        }
        return norm(out, 0.8f)
    }
}
