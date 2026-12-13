package com.example.weatherwall

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView

object Ui {
    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun card(c: Context, color: Int, radius: Int = 20): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(c, radius).toFloat()
        }

    fun glass(c: Context) = card(c, Color.argb(48, 255, 255, 255))

    /** Sky for each rain class: the heavier the rain, the darker and lower the sky. */
    private fun rainSky(kind: Int, day: Boolean): IntArray = when (kind) {
        1 -> if (day) intArrayOf(0xFF5A6B7F.toInt(), 0xFF9FB0C2.toInt()) else intArrayOf(0xFF1D2733.toInt(), 0xFF47566B.toInt())
        2 -> if (day) intArrayOf(0xFF2F4259.toInt(), 0xFF5F7A99.toInt()) else intArrayOf(0xFF141E2E.toInt(), 0xFF33465F.toInt())
        3 -> if (day) intArrayOf(0xFF1B2638.toInt(), 0xFF3A506B.toInt()) else intArrayOf(0xFF0C121E.toInt(), 0xFF22324A.toInt())
        else -> intArrayOf(0xFF0A0D18.toInt(), 0xFF262A44.toInt())
    }

    fun sky(code: Int, day: Boolean, mm: Double = Double.NaN): GradientDrawable {
        val rk = Weather.rainKind(code, mm)
        val cols = if (rk > 0) rainSky(rk, day) else when (code) {
            0 -> if (day) intArrayOf(0xFF1E8BFF.toInt(), 0xFF6FC3FF.toInt()) else intArrayOf(0xFF070B1F.toInt(), 0xFF1D2D5C.toInt())
            1, 2, 3, 45, 48 -> if (day) intArrayOf(0xFF5F7390.toInt(), 0xFFA9B8C9.toInt()) else intArrayOf(0xFF1F2733.toInt(), 0xFF4A566A.toInt())
            in 51..67, in 80..82 -> intArrayOf(0xFF1B2A41.toInt(), 0xFF3D5A80.toInt())
            in 71..77, 85, 86 -> intArrayOf(0xFF4F6B8D.toInt(), 0xFFB9C9DC.toInt())
            in 95..99 -> intArrayOf(0xFF0F1220.toInt(), 0xFF2B2F4A.toInt())
            else -> intArrayOf(0xFF1E8BFF.toInt(), 0xFF6FC3FF.toInt())
        }
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, cols)
    }

    fun text(c: Context, s: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false, light: Boolean = false): TextView =
        TextView(c).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            if (light) typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }

    fun temp(c: Context, v: Double): String {
        if (v.isNaN()) return "—"
        val f = Core.prefs(c).getString("unit", "c") == "f"
        val n = Math.round(if (f) v * 1.8 + 32 else v)
        return "‎$n°"
    }

    /** Wind speed in the chosen unit (km/h or m/s). */
    fun wind(c: Context, kmh: Double): String =
        if (Core.prefs(c).getString("wunit", "kmh") == "ms") "‎" + Math.round(kmh / 3.6) + " م/ث"
        else "‎" + Math.round(kmh) + " كم/س"

    fun press(v: View, f: () -> Unit) {
        v.isClickable = true
        v.setOnClickListener { f() }
    }
}
