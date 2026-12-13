package com.example.weatherwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.LinearGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class Scene(val id: String, val name: String)

/** Wallpapers drawn in code (no image files, tiny APK) plus any images placed in assets/wallpapers. */
object Scenes {
    val list = listOf(
        Scene("night", "ليلة مرصّعة بالنجوم"),
        Scene("desert", "غروب الصحراء"),
        Scene("mountains", "جبال"),
        Scene("city", "مدينة ليلاً"),
        Scene("sea", "بحر عند الغروب"),
        Scene("forest", "غابة"),
        Scene("sky", "سماء زرقاء"),
        Scene("purple", "تدرج بنفسجي"),
        Scene("storm", "غيوم داكنة")
    )

    fun assetNames(c: Context): List<String> = try {
        (c.assets.list("wallpapers") ?: emptyArray()).filter {
            val l = it.lowercase()
            l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp")
        }.sorted()
    } catch (e: Exception) { emptyList() }

    fun loadAsset(c: Context, name: String, targetW: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.assets.open("wallpapers/$name").use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (o.outWidth / (s * 2) >= targetW) s *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = s }
        c.assets.open("wallpapers/$name").use { BitmapFactory.decodeStream(it, null, o2) }
    } catch (e: Throwable) { null }

    private fun cols(vararg v: Long) = IntArray(v.size) { v[it].toInt() }
    private fun col(v: Long) = v.toInt()

    private fun fillGrad(cv: Canvas, w: Float, y0: Float, y1: Float, c: IntArray) {
        val p = Paint()
        p.shader = LinearGradient(0f, y0, 0f, y1, c, null, Shader.TileMode.CLAMP)
        cv.drawRect(0f, y0, w, y1, p)
    }

    private fun glow(cv: Canvas, x: Float, y: Float, rad: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(x, y, rad, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
        cv.drawCircle(x, y, rad, p)
    }

    private fun disc(cv: Canvas, x: Float, y: Float, rad: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        cv.drawCircle(x, y, rad, p)
    }

    private fun ridge(cv: Canvas, w: Float, h: Float, baseY: Float, amp: Float, cycles: Float, phase: Float, color: Int) {
        val path = Path()
        path.moveTo(0f, h)
        var x = 0f
        while (x <= w + 8f) {
            val t = x / w * cycles * 2f * PI.toFloat() + phase
            val y = baseY + amp * sin(t) + amp * 0.5f * sin(t * 2.3f + phase * 1.7f)
            path.lineTo(x, y)
            x += 8f
        }
        path.lineTo(w, h)
        path.close()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        cv.drawPath(path, p)
    }

    private fun peaks(cv: Canvas, w: Float, h: Float, baseY: Float, peakH: Float, n: Int, color: Int, r: Random) {
        val path = Path()
        path.moveTo(0f, h)
        path.lineTo(0f, baseY)
        for (i in 1..n) {
            val x = w * i / n
            path.lineTo(x - w / n / 2f, baseY - peakH * (0.4f + 0.6f * r.nextFloat()))
            path.lineTo(x, baseY - peakH * 0.1f * r.nextFloat())
        }
        path.lineTo(w, h)
        path.close()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        cv.drawPath(path, p)
    }

    fun render(id: String, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val r = Random(id.hashCode())
        val W = w.toFloat()
        val H = h.toFloat()
        when (id) {
            "night" -> night(cv, W, H, r)
            "desert" -> desert(cv, W, H)
            "mountains" -> mountains(cv, W, H, r)
            "city" -> city(cv, W, H, r)
            "sea" -> sea(cv, W, H, r)
            "forest" -> forest(cv, W, H, r)
            "sky" -> sky(cv, W, H, r)
            "purple" -> purple(cv, W, H, r)
            else -> storm(cv, W, H, r)
        }
        return b
    }

    private fun stars(cv: Canvas, W: Float, H: Float, r: Random, n: Int, maxY: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(n) {
            p.color = Color.argb(110 + r.nextInt(145), 255, 255, 255)
            cv.drawCircle(r.nextFloat() * W, r.nextFloat() * H * maxY, (0.8f + r.nextFloat() * 1.8f) * W / 540f, p)
        }
    }

    private fun night(cv: Canvas, W: Float, H: Float, r: Random) {
        fillGrad(cv, W, 0f, H, cols(0xFF050818, 0xFF101B3D, 0xFF24366B))
        stars(cv, W, H, r, 170, 0.7f)
        glow(cv, 0.72f * W, 0.2f * H, 0.18f * W, col(0x55F4F1E0))
        disc(cv, 0.72f * W, 0.2f * H, 0.065f * W, col(0xFFF4F1E0))
        ridge(cv, W, H, 0.80f * H, 0.035f * H, 1.5f, 0.5f, col(0xFF0A1128))
        ridge(cv, W, H, 0.90f * H, 0.03f * H, 2f, 2f, col(0xFF050A1A))
    }

    private fun desert(cv: Canvas, W: Float, H: Float) {
        fillGrad(cv, W, 0f, H, cols(0xFF2B1B54, 0xFFB5476B, 0xFFFF9A5A, 0xFFFFD08A))
        glow(cv, 0.5f * W, 0.55f * H, 0.45f * W, col(0x66FFD9A0))
        disc(cv, 0.5f * W, 0.55f * H, 0.12f * W, col(0xFFFFE6B0))
        ridge(cv, W, H, 0.62f * H, 0.03f * H, 1.2f, 0.3f, col(0xFF8A3E3A))
        ridge(cv, W, H, 0.74f * H, 0.035f * H, 1.6f, 1.8f, col(0xFF5E2B3B))
        ridge(cv, W, H, 0.86f * H, 0.03f * H, 1.3f, 4f, col(0xFF2E1530))
    }

    private fun mountains(cv: Canvas, W: Float, H: Float, r: Random) {
        fillGrad(cv, W, 0f, H, cols(0xFF2E4A73, 0xFF8FB0D0, 0xFFE8D8C4))
        glow(cv, 0.3f * W, 0.3f * H, 0.3f * W, col(0x44FFFFFF))
        peaks(cv, W, H, 0.55f * H, 0.16f * H, 6, col(0xFF9DB4CF), r)
        peaks(cv, W, H, 0.65f * H, 0.17f * H, 7, col(0xFF6F8BAE), r)
        peaks(cv, W, H, 0.75f * H, 0.17f * H, 8, col(0xFF47628A), r)
        peaks(cv, W, H, 0.86f * H, 0.15f * H, 9, col(0xFF22344F), r)
    }

    private fun city(cv: Canvas, W: Float, H: Float, r: Random) {
        fillGrad(cv, W, 0f, H, cols(0xFF0B1026, 0xFF1C2550, 0xFF3B3566))
        stars(cv, W, H, r, 90, 0.5f)
        glow(cv, 0.25f * W, 0.18f * H, 0.16f * W, col(0x44F4F1E0))
        disc(cv, 0.25f * W, 0.18f * H, 0.05f * W, col(0xFFF4F1E0))
        val p = Paint()
        for (layer in 0..1) {
            p.color = if (layer == 0) col(0xFF141A38) else col(0xFF080B18)
            var x = -10f
            while (x < W) {
                val bw = W * (0.05f + 0.07f * r.nextFloat())
                val bh = H * (if (layer == 0) 0.18f + 0.28f * r.nextFloat() else 0.08f + 0.25f * r.nextFloat())
                p.color = if (layer == 0) col(0xFF141A38) else col(0xFF080B18)
                cv.drawRect(x, H - bh, x + bw, H, p)
                if (layer == 1) {
                    val ws = W * 0.012f
                    var wy = H - bh + ws * 2
                    while (wy < H - ws * 2) {
                        var wx = x + ws
                        while (wx < x + bw - ws * 1.5f) {
                            if (r.nextFloat() < 0.35f) {
                                p.color = Color.argb(200, 255, 214, 120)
                                cv.drawRect(wx, wy, wx + ws, wy + ws * 1.4f, p)
                            }
                            wx += ws * 2.2f
                        }
                        wy += ws * 2.8f
                    }
                }
                x += bw + W * 0.004f
            }
        }
    }

    private fun sea(cv: Canvas, W: Float, H: Float, r: Random) {
        val hz = 0.6f * H
        fillGrad(cv, W, 0f, hz, cols(0xFF1B2A5C, 0xFFE0607E, 0xFFFFB067))
        glow(cv, 0.5f * W, hz, 0.4f * W, col(0x66FFD9A0))
        cv.save()
        cv.clipRect(0f, 0f, W, hz)
        disc(cv, 0.5f * W, hz - 0.02f * H, 0.09f * W, col(0xFFFFE9C2))
        cv.restore()
        fillGrad(cv, W, hz, H, cols(0xFF3A2E5A, 0xFF0E1630))
        val p = Paint()
        for (i in 0 until 40) {
            val t = i / 40f
            val y = hz + t * t * (H - hz) * 0.9f + 4f
            val wd = W * (0.28f - t * 0.1f) * (0.5f + 0.5f * r.nextFloat())
            p.color = Color.argb(maxOf(0, 200 - i * 5), 255, 214, 150)
            cv.drawRect(0.5f * W - wd / 2f, y, 0.5f * W + wd / 2f, y + H * 0.004f, p)
        }
    }

    private fun forest(cv: Canvas, W: Float, H: Float, r: Random) {
        fillGrad(cv, W, 0f, H, cols(0xFFCFE3C3, 0xFF6FA384, 0xFF1F4A3A))
        val bases = floatArrayOf(0.62f, 0.74f, 0.88f)
        val colors = cols(0xFF4F8A6A, 0xFF2E6149, 0xFF123326)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (l in 0..2) {
            p.color = colors[l]
            val baseY = bases[l] * H
            cv.drawRect(0f, baseY, W, H, p)
            val n = 8 + l * 4
            for (i in 0..n) {
                val x = W * (i + r.nextFloat() * 0.6f) / n
                val th = H * (0.12f + 0.1f * r.nextFloat()) * (1f + l * 0.25f)
                val tw = th * 0.45f
                for (k in 0..2) {
                    val top = baseY - th + k * th * 0.28f
                    val bot = baseY - th * 0.25f + k * th * 0.28f
                    val path = Path()
                    path.moveTo(x, top)
                    path.lineTo(x - tw * (0.55f + k * 0.2f), bot)
                    path.lineTo(x + tw * (0.55f + k * 0.2f), bot)
                    path.close()
                    cv.drawPath(path, p)
                }
                cv.drawRect(x - tw * 0.05f, baseY - th * 0.3f, x + tw * 0.05f, baseY + 4f, p)
            }
        }
    }

    private fun sky(cv: Canvas, W: Float, H: Float, r: Random) {
        fillGrad(cv, W, 0f, H, cols(0xFF2E86F0, 0xFF8CC8FF, 0xFFEAF6FF))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.argb(210, 255, 255, 255)
        repeat(9) {
            val cx = r.nextFloat() * W
            val cy = r.nextFloat() * H * 0.8f
            for (k in 0..5) {
                cv.drawCircle(cx + (k - 2) * W * 0.05f, cy + sin(k * 1.7f) * W * 0.02f, W * (0.05f + 0.04f * r.nextFloat()), p)
            }
        }
    }

    private fun purple(cv: Canvas, W: Float, H: Float, r: Random) {
        fillGrad(cv, W, 0f, H, cols(0xFF1A0B3B, 0xFF5B2A86, 0xFFD0538A))
        val cs = cols(0x66FF7AC6, 0x667AA2FF, 0x66B57AFF)
        repeat(6) {
            glow(cv, r.nextFloat() * W, r.nextFloat() * H, W * (0.3f + 0.3f * r.nextFloat()), cs[r.nextInt(cs.size)])
        }
    }

    private fun storm(cv: Canvas, W: Float, H: Float, r: Random) {
        fillGrad(cv, W, 0f, H, cols(0xFF161B26, 0xFF2D3748, 0xFF4A5568))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(12) {
            val shade = 30 + r.nextInt(40)
            p.color = Color.argb(150, shade, shade + 6, shade + 16)
            val cx = r.nextFloat() * W
            val cy = r.nextFloat() * H * 0.5f
            for (k in 0..5) {
                cv.drawCircle(cx + (k - 2) * W * 0.07f, cy + sin(k * 1.3f) * W * 0.03f, W * (0.08f + 0.06f * r.nextFloat()), p)
            }
        }
        ridge(cv, W, H, 0.9f * H, 0.025f * H, 2f, 1f, col(0xFF0B0E14))
    }
}
