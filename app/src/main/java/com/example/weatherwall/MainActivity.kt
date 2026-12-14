package com.example.weatherwall

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var content: LinearLayout
    private lateinit var bg: PreviewView
    private var curCond = "clear"
    private var curLevel = 0.5f
    private var shown: Forecast? = null
    private var gen = 0

    // fixed header + bottom sheet (hours sideways, days up/down) that is dragged up and down
    private lateinit var headerBox: LinearLayout
    private lateinit var sheet: LinearLayout
    private lateinit var hoursScroll: HorizontalScrollView
    private lateinit var hoursBox: LinearLayout
    private lateinit var daysBox: LinearLayout
    private var expanded = false
    private var collapsedTy = 0f
    private var sheetPlaced = false
    private var dragging = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        window.statusBarColor = Color.TRANSPARENT
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 4), Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 28))
        }
        headerBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 16), 0)
        }
        // animated weather behind the content: the user's wallpaper (or the sky gradient) with rain/snow/fog on it
        bg = PreviewView(this).apply { skyCode = 0; skyDay = true }
        val root = FrameLayout(this)
        root.addView(bg, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(View(this).apply { setBackgroundColor(Color.argb(55, 0, 0, 0)) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(headerBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        buildSheet(root)
        setContentView(root)
        UpdateReminder.schedule(this)
        if (!Alerts.canNotify(this) && !Core.prefs(this).getBoolean("notif_asked", false)) {
            Core.prefs(this).edit().putBoolean("notif_asked", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 8)
        }
        bg.setSource(null)
        Thread {
            val bmp: Bitmap? = try {
                val f = java.io.File(filesDir, "base.jpg")
                if (f.exists()) BitmapFactory.decodeFile(f.path) else null
            } catch (e: Throwable) { null }
            runOnUiThread { if (bmp != null) { if (isFinishing) bmp.recycle() else bg.setSource(bmp) } }
        }.start()
        val cached = Weather.cached(this)
        if (cached != null) render(cached, null) else render(null, "جارٍ تحميل الطقس...")
    }

    override fun onResume() {
        super.onResume()
        bg.running = true
        bg.invalidate()
        applySound()
        refresh()
    }

    private fun applySound() = RainSound.update(this, curCond, curLevel)

    override fun onPause() {
        bg.running = false
        RainSound.stop()
        super.onPause()
    }

    override fun onDestroy() {
        bg.release()
        super.onDestroy()
    }

    private fun refresh() {
        val my = ++gen
        Thread {
            try {
                val f = Weather.load(this)
                try { Core.onWeather(this, f.code, f.precip, f.wind, f.windDir) } catch (e: Throwable) {}
                runOnUiThread { if (my == gen) render(f, null) }
            } catch (e: Throwable) {
                runOnUiThread {
                    if (my != gen) return@runOnUiThread
                    if (shown == null) render(null, "تعذّر جلب الطقس. تأكد من الإنترنت ثم اضغط إعادة المحاولة.", true)
                    else Toast.makeText(this, "تعذّر التحديث، تُعرض آخر بيانات محفوظة.", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun cityChanged() {
        shown = null
        render(null, "جارٍ تحميل الطقس...")
        refresh()
    }

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = Ui.dp(this@MainActivity, top) }

    private fun render(f: Forecast?, msg: String?, retry: Boolean = false) {
        shown = f
        bg.fx.lightning = Fx.lightningOn(this)
        bg.fx.lite = Fx.saverOn(this)
        content.removeAllViews()
        headerBox.removeAllViews()
        hoursBox.removeAllViews()
        daysBox.removeAllViews()
        if (f == null) sheet.visibility = View.GONE
        window.setBackgroundDrawable(if (f != null) Ui.sky(f.code, f.isDay, f.precip) else Ui.sky(0, true))
        if (f != null) {
            bg.setSky(f.code, f.isDay, f.precip)
            curCond = Fx.condFor(this, f.code)
            curLevel = if (curCond == "dust") Fx.levelOf(this, curCond) else Fx.levelFor(this, f.code, f.precip)
            bg.fx.configure(curCond, Fx.style(this), curLevel, Fx.wind01Of(f.wind), Fx.eastOf(f.windDir))
        } else {
            curCond = "clear"
            bg.fx.configure(curCond, Fx.style(this), Fx.intensity(this), Fx.wind01(this), Fx.windEast(this))
        }
        applySound()
        header()
        if (f != null) body(f) else message(msg ?: "", retry)
    }

    private fun iconBtn(s: String, click: () -> Unit): TextView =
        Ui.text(this, s, 24f).apply {
            setPadding(Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 10), Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 10))
            contentDescription = s
            Ui.press(this, click)
        }

    private fun header() {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val city = Ui.text(this, "📍 " + Core.city(this) + " ▾", 20f, bold = true).apply {
            setPadding(0, Ui.dp(this@MainActivity, 10), Ui.dp(this@MainActivity, 8), Ui.dp(this@MainActivity, 10))
            Ui.press(this) { CityPicker.show(this@MainActivity) { cityChanged() } }
        }
        bar.addView(city, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val snd = iconBtn(if (RainSound.enabled(this)) "🔊" else "🔇") { }
        snd.setOnClickListener {
            val on = !RainSound.enabled(this)
            RainSound.setEnabled(this, on)
            snd.text = if (on) "🔊" else "🔇"
            applySound()
        }
        bar.addView(snd)
        bar.addView(iconBtn("👁") { startActivity(Intent(this, PreviewActivity::class.java)) })
        bar.addView(iconBtn("⟳") { refresh(); Toast.makeText(this, "جارٍ التحديث...", Toast.LENGTH_SHORT).show() })
        bar.addView(iconBtn("⚙") { startActivity(Intent(this, SettingsActivity::class.java)) })
        headerBox.addView(bar, lp())
    }

    private fun message(msg: String, retry: Boolean) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.glass(this@MainActivity)
            setPadding(Ui.dp(this@MainActivity, 20), Ui.dp(this@MainActivity, 24), Ui.dp(this@MainActivity, 20), Ui.dp(this@MainActivity, 24))
        }
        card.addView(Ui.text(this, msg, 17f).apply { gravity = Gravity.CENTER })
        if (retry) {
            card.addView(Ui.text(this, "إعادة المحاولة", 17f, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(this@MainActivity, 18), 0, 0)
                Ui.press(this) { render(null, "جارٍ تحميل الطقس..."); refresh() }
            })
        }
        content.addView(card, lp(60))
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    /** Bottom sheet: drag its top handle up to read the days, down to get back to the weather summary. */
    private fun buildSheet(root: FrameLayout) {
        val r = dp(26).toFloat()
        sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.argb(238, 14, 20, 32))
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            elevation = dp(8).toFloat()
            visibility = View.GONE
        }
        val drag = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(10), dp(16), dp(2))
        }
        drag.addView(View(this).apply { background = Ui.card(this@MainActivity, Color.argb(130, 255, 255, 255), 3) },
            LinearLayout.LayoutParams(dp(44), dp(5)))
        drag.addView(Ui.text(this, "الساعات القادمة", 14f).apply {
            alpha = 0.8f
            setPadding(0, dp(10), 0, dp(4))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        sheet.addView(drag, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        hoursBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        hoursScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(dp(10), 0, dp(10), 0)
            clipToPadding = false
            addView(hoursBox)
        }
        sheet.addView(hoursScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        sheet.addView(Ui.text(this, "الأيام القادمة", 14f).apply {
            alpha = 0.8f
            setPadding(dp(16), dp(18), dp(16), dp(4))
        })
        daysBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(28))
        }
        sheet.addView(ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(daysBox)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(sheet, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300), Gravity.BOTTOM))

        // the sheet fills the screen below the fixed header when pulled all the way up
        root.addOnLayoutChangeListener { _, _, t, _, b, _, _, _, _ ->
            val want = (b - t) - headerBox.bottom
            val lp = sheet.layoutParams
            if (want > 0 && lp.height != want) {
                lp.height = want
                sheet.layoutParams = lp
            }
        }
        // collapsed = only the handle and the hours row stay visible
        sheet.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (hoursScroll.height > 0 && sheet.height > 0) {
                val ty = (sheet.height - hoursScroll.bottom - dp(14)).toFloat().coerceAtLeast(0f)
                if (ty != collapsedTy || !sheetPlaced) {
                    collapsedTy = ty
                    sheetPlaced = true
                    if (!dragging) sheet.translationY = if (expanded) 0f else collapsedTy
                    content.setPadding(content.paddingLeft, content.paddingTop, content.paddingRight, (sheet.height - ty).toInt() + dp(8))
                }
            }
        }

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downY = 0f
        var startTy = 0f
        var moved = false
        var vt: VelocityTracker? = null
        drag.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = e.rawY
                    startTy = sheet.translationY
                    moved = false
                    dragging = true
                    vt?.recycle()
                    vt = VelocityTracker.obtain().also { it.addMovement(e) }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(e)
                    val dy = e.rawY - downY
                    if (Math.abs(dy) > slop) moved = true
                    sheet.translationY = (startTy + dy).coerceIn(0f, collapsedTy)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    vt?.addMovement(e)
                    vt?.computeCurrentVelocity(1000)
                    val vy = vt?.yVelocity ?: 0f
                    vt?.recycle()
                    vt = null
                    val up = when {
                        !moved -> !expanded
                        Math.abs(vy) > 800f -> vy < 0f
                        else -> sheet.translationY < collapsedTy / 2f
                    }
                    snapSheet(up)
                    true
                }
                else -> false
            }
        }
    }

    private fun snapSheet(up: Boolean) {
        expanded = up
        sheet.animate().translationY(if (up) 0f else collapsedTy).setDuration(220).start()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (expanded) snapSheet(false) else super.onBackPressed()
    }

    private fun stat(value: String, label: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(Ui.text(this@MainActivity, value, 19f, bold = true))
            addView(Ui.text(this@MainActivity, label, 13f).apply { alpha = 0.8f })
        }

    private fun body(f: Forecast) {
        content.addView(Ui.text(this, (if (curCond == "dust") "🏜️" else Weather.emoji(f.code, f.isDay, f.precip)), 64f).apply { gravity = Gravity.CENTER }, lp(16))
        content.addView(Ui.text(this, Ui.temp(this, f.temp), 84f, light = true).apply { gravity = Gravity.CENTER }, lp())
        content.addView(Ui.text(this, (if (curCond == "dust") Fx.dustName(curLevel) else Weather.label(f.code, f.isDay, f.precip)), 22f, bold = true).apply { gravity = Gravity.CENTER }, lp())
        val today = f.days.firstOrNull()
        if (today != null) {
            content.addView(
                Ui.text(this, "العظمى " + Ui.temp(this, today.max) + "  ·  الصغرى " + Ui.temp(this, today.min), 15f)
                    .apply { gravity = Gravity.CENTER; alpha = 0.9f }, lp(4)
            )
        }

        val stats = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.glass(this@MainActivity)
            setPadding(0, Ui.dp(this@MainActivity, 16), 0, Ui.dp(this@MainActivity, 16))
        }
        val w = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        stats.addView(stat(Ui.temp(this, f.feels), "الإحساس"), w)
        stats.addView(stat("‎" + f.humidity + "%", "الرطوبة"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        stats.addView(stat(Ui.wind(this, f.wind), "الرياح"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(stats, lp(22))

        f.hours.forEachIndexed { i, h ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), 0, dp(8), 0)
                addView(Ui.text(this@MainActivity, if (i == 0) "الآن" else "‎" + h.time.substring(11, 16), 13f).apply { alpha = 0.85f })
                addView(Ui.text(this@MainActivity, Weather.emoji(h.code, h.day), 24f).apply { setPadding(0, dp(6), 0, dp(6)) })
                addView(Ui.text(this@MainActivity, Ui.temp(this@MainActivity, h.temp), 16f, bold = true))
            }
            hoursBox.addView(item, LinearLayout.LayoutParams(dp(62), ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        f.days.forEachIndexed { i, d ->
            val name = if (i == 0) "اليوم"
            else LocalDate.parse(d.date).dayOfWeek.getDisplayName(TextStyle.FULL, Locale("ar"))
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
            }
            r.addView(Ui.text(this, name, 16f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(Ui.text(this, Weather.emoji(d.code), 22f).apply { setPadding(dp(8), 0, dp(16), 0) })
            r.addView(Ui.text(this, Ui.temp(this, d.max), 16f, bold = true))
            r.addView(Ui.text(this, Ui.temp(this, d.min), 16f).apply {
                alpha = 0.65f
                setPadding(dp(14), 0, 0, 0)
            })
            daysBox.addView(r)
        }
        sheet.visibility = if (f.hours.isNotEmpty() || f.days.isNotEmpty()) View.VISIBLE else View.GONE

        val t = Core.prefs(this).getLong("cache_time", 0L)
        if (t > 0) {
            content.addView(
                Ui.text(this, "آخر تحديث: " + SimpleDateFormat("HH:mm", Locale.US).format(Date(t)) + "  ·  " + Weather.sourceName(this), 12f)
                    .apply { gravity = Gravity.CENTER; alpha = 0.7f }, lp(18)
            )
        }
    }
}
