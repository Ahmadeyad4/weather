package com.example.weatherwall

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File

/** The wallpaper picture with the weather animated on it, shown full screen inside the app. */
class PreviewView(ctx: Context) : View(ctx) {
    val fx = WeatherRenderer(ctx.resources.displayMetrics.density).also { r ->
        val app = ctx.applicationContext
        r.onThunder = { far -> RainSound.thunder(app, far) }
        if (Fx.farmOn(app)) r.farm = FarmScene().also {
            it.sync(app)
            it.onSound = { k -> FarmSound.play(app, k) }
            it.onAmbient = { d, n, f -> FarmSound.ambient(app, d, n, f) }
        } else if (Fx.earthOn(app)) r.earth = EarthScene().also { it.sync(app) }
    }
    private var raw: Bitmap? = null
    private var fitted: Bitmap? = null
    private var sourceSet = false
    var running = true

    /** When set (>= 0) and there is no picture, the weather gradient of this code is used instead of the demo scene. */
    var skyCode = -1
    var skyDay = true
    var skyMm = Double.NaN

    /** Changes the sky gradient (used when there is no picture) and redraws it only if something changed. */
    fun setSky(code: Int, day: Boolean, mm: Double) {
        val same = code == skyCode && day == skyDay && (mm == skyMm || (mm.isNaN() && skyMm.isNaN()))
        skyCode = code
        skyDay = day
        skyMm = mm
        if (!same && raw == null && sourceSet) fit()
    }

    /** [src] is the user's picture, or null to use a demo scene / sky gradient. */
    fun setSource(src: Bitmap?) {
        val old = raw
        raw = src
        sourceSet = true
        fit()
        if (old != null && old !== src) old.recycle()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        fx.resize(w, h)
        fit()
    }

    /** Crops the picture to exactly this view's size so it is never stretched. */
    private fun fit() {
        if (width == 0 || height == 0 || !sourceSet) return
        var src: Bitmap? = raw
        if (src == null) src = try {
            if (skyCode >= 0) {
                val g = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val d = Ui.sky(skyCode, skyDay, skyMm)
                d.setBounds(0, 0, width, height)
                d.draw(Canvas(g))
                g
            } else Scenes.render("city", width, height, context)
        } catch (e: Throwable) { null }
        if (src == null) return
        try {
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val sc = maxOf(width.toFloat() / src.width, height.toFloat() / src.height)
            val m = Matrix()
            m.postScale(sc, sc)
            m.postTranslate((width - src.width * sc) / 2f, (height - src.height * sc) / 2f)
            Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
            fx.setBase(null)
            fitted?.recycle()
            fitted = out
            fx.setBase(out)
        } catch (e: Throwable) {
        }
        if (raw == null) src.recycle()
    }

    override fun onDraw(canvas: Canvas) {
        fx.step()
        fx.draw(canvas)
        if (running) postInvalidateDelayed(33)
    }

    fun release() {
        running = false
        fx.setBase(null)
        fx.release()
        fitted?.recycle()
        fitted = null
        raw?.recycle()
        raw = null
    }
}

class PreviewActivity : Activity() {
    private lateinit var pv: PreviewView
    private lateinit var panel: LinearLayout
    private lateinit var status: TextView
    private lateinit var levelText: TextView
    private val condChips = LinkedHashMap<String, TextView>()
    private val styleChips = LinkedHashMap<String, TextView>()
    private var cond = "clear"
    private var style = "glass"
    private var level = 0.5f
    private var wind = 0.2f
    private var east = 0f
    private lateinit var windText: TextView
    private var lastApply = 0L
    private var todMode = "auto"
    private val todChips = LinkedHashMap<String, TextView>()
    private val on = 0xFF3D7BD9.toInt()
    private val off = 0xFF2C3646.toInt()

    private fun dp(v: Int) = Ui.dp(this, v)

    private var onPvTap: () -> Unit = {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
        hideBars()

        cond = Core.prefs(this).getString("cond", "clear") ?: "clear"
        if (cond != "rain" && cond != "storm" && cond != "snow" && cond != "dust") cond = "rain"
        // over the Earth the real weather is shown (clouds above the person's place), not a test one
        if (Fx.earthOn(this)) cond = Core.prefs(this).getString("cond", "clear") ?: "clear"
        style = Fx.style(this)
        level = Fx.intensity(this)
        wind = Fx.wind01(this)
        east = Fx.windEast(this)

        pv = PreviewView(this)
        // a tap on the picture: show/hide the buttons (over the Earth it only brings the buttons back from the full view)
        onPvTap = { panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        pv.setOnClickListener { onPvTap() }

        val root = FrameLayout(this)
        root.addView(pv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // top bar
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(28), dp(16), dp(8))
        }
        top.addView(Ui.text(this, "→", 28f).apply {
            setPadding(dp(8), dp(6), dp(16), dp(6))
            contentDescription = "رجوع"
            Ui.press(this) { finish() }
        })
        status = Ui.text(this, "", 16f, bold = true).apply { setShadowLayer(6f, 0f, 2f, Color.BLACK) }
        top.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val snd = Ui.text(this, if (RainSound.enabled(this)) "🔊" else "🔇", 24f).apply {
            setPadding(dp(12), dp(6), dp(12), dp(6))
            contentDescription = "صوت المطر"
        }
        snd.setOnClickListener {
            val on = !RainSound.enabled(this)
            RainSound.setEnabled(this, on)
            snd.text = if (on) "🔊" else "🔇"
            RainSound.update(this, cond, level)
        }
        top.addView(snd)
        root.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        // bottom panel
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.card(this@PreviewActivity, Color.argb(215, 12, 18, 28), 22)
            setPadding(dp(14), dp(14), dp(14), dp(12))
        }
        panel.addView(Ui.text(this, "الجو (للمعاينة فقط)", 12f, 0xFF9AA7B8.toInt()))
        val pickCond = { k: String ->
            if (k == "storm" && cond == "storm") pv.fx.strike() else { cond = k; applyFx() }
        }
        panel.addView(chipRow(listOf("rain" to "🌧️ مطر", "storm" to "⛈️ عاصفة", "snow" to "❄️ ثلج"), condChips, pickCond))
        panel.addView(chipRow(listOf("fog" to "🌫️ ضباب", "dust" to "🏜️ غبار", "clear" to "☀️ صحو"), condChips, pickCond))

        panel.addView(Ui.text(this, "الوقت (للمعاينة فقط)", 12f, 0xFF9AA7B8.toInt()).apply { setPadding(0, dp(10), 0, 0) })
        panel.addView(chipRow(
            listOf("auto" to "تلقائي", "dawn" to "🌅 فجر", "day" to "☀️ نهار", "dusk" to "🌇 غروب", "night" to "🌙 ليل"),
            todChips
        ) { k -> todMode = k; applyFx() })

        panel.addView(Ui.text(this, "شكل المطر (يُحفظ)", 12f, 0xFF9AA7B8.toInt()).apply { setPadding(0, dp(10), 0, 0) })
        panel.addView(chipRow(Fx.styles.map { it.id to it.short }, styleChips) { k ->
            style = k
            Fx.setStyle(this, k)
            applyFx()
        })

        levelText = Ui.text(this, "", 14f).apply { setPadding(0, dp(12), 0, 0) }
        panel.addView(levelText)
        panel.addView(SeekBar(this).apply {
            max = 100
            progress = (level * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    level = maxOf(0.05f, p / 100f)
                    updateTexts()
                    val now = System.currentTimeMillis()
                    if (now - lastApply > 150) applyFx()
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}

                override fun onStopTrackingTouch(sb: SeekBar?) { applyFx() }
            })
        })
        windText = Ui.text(this, "", 14f).apply { setPadding(0, dp(8), 0, 0) }
        panel.addView(windText)
        panel.addView(SeekBar(this).apply {
            max = 100
            progress = (wind * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    wind = p / 100f
                    updateTexts()
                    val now = System.currentTimeMillis()
                    if (now - lastApply > 150) applyFx()
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}

                override fun onStopTrackingTouch(sb: SeekBar?) { applyFx() }
            })
        })
        panel.addView(Ui.text(this, "الغزارة وميلان المطر بالخلفية الفعلية يتبعون الطقس والريح الحقيقيين تلقائياً. اضغط ⛈️ مرة ثانية لضربة برق. اضغط على الصورة لإخفاء/إظهار الأزرار.", 11f, 0xFF9AA7B8.toInt()).apply {
            setPadding(0, dp(6), 0, 0)
        })

        root.addView(panel, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        ).apply { setMargins(dp(12), 0, dp(12), dp(16)) })

        if (Fx.earthOn(this)) {
            // over the Earth: choose the hour of the day and the shape of the globe; a tap flies in to the person's place
            panel.visibility = View.GONE
            val e = pv.fx.earth
            val timeChips = LinkedHashMap<String, TextView>()
            val shapeChips = LinkedHashMap<String, TextView>()
            val screenChips = LinkedHashMap<String, TextView>()
            val lightChips = LinkedHashMap<String, TextView>()
            val fixedChips = LinkedHashMap<String, TextView>()
            var curTime = "auto"
            var curFixed = if (Core.prefs(this).getBoolean("earth_fixed", false)) "1" else "0"
            var curLights = if (Core.prefs(this).getBoolean("earth_lights", false)) "1" else "0"
            val oldView = Core.prefs(this).getInt("earth_view", 0)
            var curShape = Core.prefs(this).getInt("earth_view_lock", oldView).toString()
            var curScreen = "lock"
            e?.setLocked(true, false)
            val hours = mapOf("dawn" to 6.5f, "day" to 12f, "dusk" to 17.5f, "night" to 0f)
            val grey = 0xFF9AA7B8.toInt()
            val timeText = Ui.text(this, "", 14f).apply { setPadding(0, dp(10), 0, 0) }
            val seek = SeekBar(this).apply { max = 287 }
            val hourText = { h: Float ->
                val m = Math.round(h * 60f) % 1440
                String.format("%02d:%02d", m / 60, m % 60)
            }
            val repaint = {
                timeChips.forEach { (k, v) -> v.background = Ui.card(this, if (k == curTime) on else off, 14) }
                shapeChips.forEach { (k, v) -> v.background = Ui.card(this, if (k == curShape) on else off, 14) }
                screenChips.forEach { (k, v) -> v.background = Ui.card(this, if (k == curScreen) on else off, 14) }
                lightChips.forEach { (k, v) -> v.background = Ui.card(this, if (k == curLights) on else off, 14) }
                fixedChips.forEach { (k, v) -> v.background = Ui.card(this, if (k == curFixed) on else off, 14) }
            }
            val pickTime = { k: String ->
                curTime = k
                val h = hours[k]
                if (h == null) {
                    e?.clearLocalHour()
                    timeText.text = "الوقت: تلقائي (الوقت الحقيقي)"
                } else {
                    e?.setLocalHour(h)
                    timeText.text = "الوقت عند موقعك: " + hourText(h)
                    seek.progress = Math.round(h * 12f).coerceIn(0, 287)
                }
                repaint()
            }
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val h = p / 12f
                    curTime = "manual"
                    e?.setLocalHour(h)
                    timeText.text = "الوقت عند موقعك: " + hourText(h)
                    repaint()
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}

                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })

            val earthPanel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.card(this@PreviewActivity, Color.argb(215, 12, 18, 28), 22)
                setPadding(dp(14), dp(14), dp(14), dp(12))
            }
            earthPanel.addView(Ui.text(this, "الجو فوق موقعك (للمعاينة فقط)", 12f, grey))
            earthPanel.addView(chipRow(
                listOf("clear" to "☀️ صحو", "rain" to "🌧️ مطر", "storm" to "⛈️ عاصفة", "snow" to "❄️ ثلج", "fog" to "🌫️ ضباب"),
                condChips
            ) { k -> cond = k; applyFx() })
            earthPanel.addView(Ui.text(this, "الوقت (للمعاينة فقط)", 12f, grey).apply { setPadding(0, dp(10), 0, 0) })
            earthPanel.addView(chipRow(
                listOf("auto" to "تلقائي", "dawn" to "🌅 فجر", "day" to "☀️ نهار", "dusk" to "🌇 غروب", "night" to "🌙 ليل"),
                timeChips
            ) { k -> pickTime(k) })
            earthPanel.addView(timeText)
            earthPanel.addView(seek)
            val shapes = listOf("0" to "كاملة", "1" to "الأفق", "2" to "مائلة")
            earthPanel.addView(Ui.text(this, "شكل الكرة، ثابت بالقفل والرئيسية (يُحفظ)", 12f, grey).apply { setPadding(0, dp(10), 0, 0) })
            earthPanel.addView(chipRow(shapes, shapeChips) { k ->
                curShape = k
                Core.prefs(this).edit().putInt("earth_view_lock", k.toInt()).apply()
                e?.sync(this)
                repaint()
            })
            earthPanel.addView(Ui.text(this, "المعاينة: القفل واضحة، والرئيسية ضبابية حتى الأيقونات تنقري", 12f, grey).apply { setPadding(0, dp(10), 0, 0) })
            earthPanel.addView(chipRow(listOf("lock" to "🔒 شاشة القفل", "home" to "🏠 الشاشة الرئيسية"), screenChips) { k ->
                curScreen = k
                e?.setLocked(k == "lock", true)
                repaint()
            })
            val blurText = Ui.text(this, "", 14f).apply { setPadding(0, dp(10), 0, 0) }
            val blurSeek = SeekBar(this).apply {
                max = 100
                progress = Core.prefs(this@PreviewActivity).getInt("earth_home_blur", 55).coerceIn(0, 100)
            }
            blurText.text = "ضبابية الشاشة الرئيسية: " + blurSeek.progress + "٪ (يُحفظ)"
            blurSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    blurText.text = "ضبابية الشاشة الرئيسية: " + p + "٪ (يُحفظ)"
                    Core.prefs(this@PreviewActivity).edit().putInt("earth_home_blur", p).apply()
                    curScreen = "home"
                    e?.setLocked(false, false)
                    e?.setHomeBlur(p / 100f)
                    repaint()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
            earthPanel.addView(blurText)
            earthPanel.addView(Ui.text(this, "اضغط المنزلق حتى تختفي الإعدادات وتبقى الكرة والمنزلقات بس", 11f, grey))
            earthPanel.addView(blurSeek)
            val darkText = Ui.text(this, "", 14f).apply { setPadding(0, dp(10), 0, 0) }
            val darkSeek = SeekBar(this).apply {
                max = 100
                progress = Core.prefs(this@PreviewActivity).getInt("earth_home_dark", 30).coerceIn(0, 100)
            }
            darkText.text = "تعتيم الشاشة الرئيسية: " + darkSeek.progress + "٪ (يُحفظ)"
            earthPanel.addView(darkText)
            earthPanel.addView(darkSeek)

            // Fog-adjust mode: everything else disappears, only the globe and this
            // slider stay, so the clarity can be judged on the real picture.
            val blurOnlyText = Ui.text(this, "", 16f, bold = true)
            val blurOnlySeek = SeekBar(this).apply { max = 100 }
            val darkOnlyText = Ui.text(this, "", 16f, bold = true)
            val darkOnlySeek = SeekBar(this).apply { max = 100 }
            val blurOnly = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.card(this@PreviewActivity, Color.argb(190, 12, 18, 28), 22)
                setPadding(dp(16), dp(12), dp(16), dp(10))
                visibility = View.GONE
            }
            val applyBlur = { p: Int ->
                blurText.text = "ضبابية الشاشة الرئيسية: " + p + "٪ (يُحفظ)"
                blurOnlyText.text = "ضبابية الشاشة الرئيسية: " + p + "٪"
                if (blurSeek.progress != p) blurSeek.progress = p
                if (blurOnlySeek.progress != p) blurOnlySeek.progress = p
                Core.prefs(this@PreviewActivity).edit().putInt("earth_home_blur", p).apply()
                curScreen = "home"
                e?.setLocked(false, false)
                e?.setHomeBlur(p / 100f)
                repaint()
            }
            blurOnlySeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) applyBlur(p)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
            val applyDark = { p: Int ->
                darkText.text = "تعتيم الشاشة الرئيسية: " + p + "٪ (يُحفظ)"
                darkOnlyText.text = "تعتيم الشاشة الرئيسية: " + p + "٪"
                if (darkSeek.progress != p) darkSeek.progress = p
                if (darkOnlySeek.progress != p) darkOnlySeek.progress = p
                Core.prefs(this@PreviewActivity).edit().putInt("earth_home_dark", p).apply()
                curScreen = "home"
                e?.setLocked(false, false)
                e?.setHomeDark(p / 100f)
                repaint()
            }
            darkSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) applyDark(p)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
            darkOnlySeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) applyDark(p)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
            blurOnly.addView(blurOnlyText)
            blurOnly.addView(blurOnlySeek)
            blurOnly.addView(darkOnlyText)
            blurOnly.addView(darkOnlySeek)
            // filled in once the panel and top bar exist (below)
            var showBlurOnly: () -> Unit = {}
            var hideBlurOnly: () -> Unit = {}
            blurOnly.addView(Ui.text(this, "✓ تم", 15f, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = Ui.card(this@PreviewActivity, off, 14)
                setOnClickListener { hideBlurOnly() }
            })
            // touching the panel slider switches to fog-only mode instead of dragging there
            blurSeek.setOnTouchListener { _, ev ->
                if (ev.action == MotionEvent.ACTION_DOWN) showBlurOnly()
                true
            }
            earthPanel.addView(Ui.text(this, "▶ جرّب فتح القفل", 14f).apply {
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = Ui.card(this@PreviewActivity, off, 14)
                setOnClickListener {
                    curScreen = "lock"
                    e?.setLocked(true, false)
                    repaint()
                    root.postDelayed({
                        curScreen = "home"
                        e?.setLocked(false, true)
                        repaint()
                    }, 900L)
                }
            })
            earthPanel.addView(Ui.text(this, "الإضاءة (يُحفظ)", 12f, grey).apply { setPadding(0, dp(10), 0, 0) })
            earthPanel.addView(chipRow(listOf("0" to "🌗 حسب الوقت الحقيقي", "1" to "☀️ نهار دائم"), fixedChips) { k ->
                curFixed = k
                Core.prefs(this).edit().putBoolean("earth_fixed", k == "1").apply()
                e?.sync(this)
                repaint()
            })
            earthPanel.addView(Ui.text(this, "أضواء المدن بالليل (يُحفظ)", 12f, grey).apply { setPadding(0, dp(10), 0, 0) })
            earthPanel.addView(chipRow(listOf("1" to "💡 تشغيل", "0" to "إطفاء"), lightChips) { k ->
                curLights = k
                Core.prefs(this).edit().putBoolean("earth_lights", k == "1").apply()
                e?.sync(this)
                repaint()
            })
            earthPanel.addView(Ui.text(this, "زر 👁 معاينة بالأعلى يعرض الكرة كاملة بدون الأزرار، واضغط على الشاشة لترجع الأزرار.", 11f, grey).apply {
                setPadding(0, dp(6), 0, 0)
            })
            // the panel is tall, so it scrolls inside the lower part of the screen
            val earthScroll = ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                addView(earthPanel)
            }
            root.addView(earthScroll, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.62f).toInt(), Gravity.BOTTOM
            ).apply { setMargins(dp(12), 0, dp(12), dp(16)) })
            // the full view: the whole globe with nothing over it; a tap on the screen brings the buttons back
            var previewing = false
            val setPreview = { on: Boolean ->
                previewing = on
                val vis = if (on) View.GONE else View.VISIBLE
                earthScroll.visibility = vis
                top.visibility = vis
            }
            root.addView(blurOnly, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
            ).apply { setMargins(dp(12), 0, dp(12), dp(16)) })
            showBlurOnly = {
                earthScroll.visibility = View.GONE
                top.visibility = View.GONE
                blurOnly.visibility = View.VISIBLE
                applyBlur(Core.prefs(this@PreviewActivity).getInt("earth_home_blur", 55).coerceIn(0, 100))
                applyDark(Core.prefs(this@PreviewActivity).getInt("earth_home_dark", 30).coerceIn(0, 100))
            }
            hideBlurOnly = {
                blurOnly.visibility = View.GONE
                earthScroll.visibility = View.VISIBLE
                top.visibility = View.VISIBLE
            }
            onPvTap = { if (previewing) setPreview(false) }
            if (intent.getBooleanExtra("blur_mode", false)) root.post { showBlurOnly() }
            top.addView(Ui.text(this, "👁 معاينة", 15f, bold = true).apply {
                setPadding(dp(12), dp(6), dp(12), dp(6))
                contentDescription = "معاينة الكرة كاملة بدون الأزرار"
                setOnClickListener { setPreview(true) }
            })
            pickTime("auto")
        }

        setContentView(root)
        applyFx()
        loadSource()
    }

    private fun chipRow(items: List<Pair<String, String>>, store: MutableMap<String, TextView>, pick: (String) -> Unit): LinearLayout {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }
        items.forEachIndexed { i, (key, label) ->
            val chip = Ui.text(this, label, 13f).apply {
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(10), dp(2), dp(10))
                Ui.press(this) { pick(key) }
            }
            store[key] = chip
            line.addView(chip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i < items.size - 1) marginEnd = dp(6)
            })
        }
        return line
    }

    private fun applyFx() {
        lastApply = System.currentTimeMillis()
        pv.fx.configure(cond, style, level, wind, east)
        pv.fx.setTime(Fx.tintFor(this, todMode))
        RainSound.update(this, cond, level)
        condChips.forEach { (k, v) -> v.background = Ui.card(this, if (k == cond) on else off, 14) }
        styleChips.forEach { (k, v) -> v.background = Ui.card(this, if (k == style) on else off, 14) }
        todChips.forEach { (k, v) -> v.background = Ui.card(this, if (k == todMode) on else off, 14) }
        updateTexts()
    }

    private fun updateTexts() {
        val real = Core.prefs(this).getString("cond", "clear") ?: "clear"
        status.text = "الجو الآن: " + Core.name(real) + (if (cond != real) "  ·  معاينة: " + Core.name(cond) else "")
        val hasLevel = cond == "rain" || cond == "storm" || cond == "snow" || cond == "dust"
        levelText.text = when {
            cond == "dust" -> "الغبار: " + Fx.dustName(level) + "  (" + Math.round(level * 100) + "%)"
            hasLevel -> "الغزارة: " + Fx.levelName(level) + "  (" + Math.round(level * 100) + "%)"
            else -> "الغزارة: —"
        }
        levelText.alpha = if (hasLevel) 1f else 0.5f
        windText.text = "الريح: " + Fx.windName(wind)
    }

    private fun loadSource() {
        Thread {
            var bmp: Bitmap? = null
            try {
                if (Core.ensureBase(this)) bmp = BitmapFactory.decodeFile(File(filesDir, "base.jpg").path)
            } catch (e: Throwable) {
            }
            runOnUiThread {
                if (isFinishing) {
                    bmp?.recycle()
                } else {
                    if (bmp == null) {
                        Toast.makeText(this, "ما لقيت صورة خلفية، هذه صورة تجريبية. اختر صورة من الإعدادات.", Toast.LENGTH_LONG).show()
                    }
                    pv.setSource(bmp)
                }
            }
        }.start()
    }

    @Suppress("DEPRECATION")
    private fun hideBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    override fun onResume() {
        super.onResume()
        RainSound.update(this, cond, level)
        pv.running = true
        pv.invalidate()
    }

    override fun onPause() {
        RainSound.stop()
        pv.running = false
        super.onPause()
    }

    override fun onDestroy() {
        pv.release()
        super.onDestroy()
    }
}
