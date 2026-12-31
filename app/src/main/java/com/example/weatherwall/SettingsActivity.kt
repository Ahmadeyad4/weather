package com.example.weatherwall

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {
    private lateinit var box: LinearLayout
    private lateinit var scroll: ScrollView
    private var page: String? = null
    private val bgc = 0xFF0E131A.toInt()
    private val cardc = 0xFF1B2330.toInt()
    private val muted = 0xFF9AA7B8.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        window.setBackgroundDrawable(ColorDrawable(bgc))
        window.statusBarColor = bgc
        box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 8), Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 32))
        }
        scroll = ScrollView(this).apply { addView(box) }
        setContentView(scroll)
        page = savedInstanceState?.getString("page")
        build(true)
        if (savedInstanceState == null && intent.getBooleanExtra("do_update", false)) updateApp()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("page", page)
    }

    /** Back inside a topic goes to the topics list; back on the list closes settings. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (page != null) { page = null; build(true) } else super.onBackPressed()
    }

    private fun p() = Core.prefs(this)

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = Ui.dp(this@SettingsActivity, top) }

    private fun row(title: String, sub: String, click: (() -> Unit)?): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 14), Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 14))
        }
        r.addView(Ui.text(this, title, 17f))
        if (sub.isNotEmpty()) r.addView(Ui.text(this, sub, 13f, muted))
        if (click != null) Ui.press(r, click)
        return r
    }

    private fun switchRow(title: String, sub: String, checked: Boolean, change: (Boolean) -> Unit): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 12))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(this, title, 17f))
        if (sub.isNotEmpty()) col.addView(Ui.text(this, sub, 13f, muted))
        r.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this)
        sw.isChecked = checked
        sw.setOnCheckedChangeListener { _, v -> change(v) }
        r.addView(sw)
        return r
    }

    private fun sliderRow(title: String, sub: String, value: Float, change: (Float) -> Unit): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 8))
        }
        val label = Ui.text(this, title + "  ‎" + Math.round(value * 100) + "%", 17f)
        r.addView(label)
        if (sub.isNotEmpty()) r.addView(Ui.text(this, sub, 13f, muted))
        r.addView(SeekBar(this).apply {
            max = 100
            progress = Math.round(value * 100)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    label.text = title + "  ‎" + p + "%"
                    change(p / 100f)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}

                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        return r
    }

    /** Greys out a row and makes it unusable while the option it depends on is off. */
    private fun dimIf(off: Boolean, v: View): View {
        if (off) {
            v.alpha = 0.4f
            lock(v)
        }
        return v
    }

    private fun lock(v: View) {
        v.setOnClickListener(null)
        v.isClickable = false
        v.isEnabled = false
        if (v is ViewGroup) for (i in 0 until v.childCount) lock(v.getChildAt(i))
    }

    private fun hourLabel(h: Int) = "‎" + (if (h % 12 == 0) 12 else h % 12) + (if (h < 12) " ص" else " م")

    private fun pickHour(key: String, def: Int) {
        val cur = p().getInt(key, def)
        TimePickerDialog(this, { _, h, _ -> p().edit().putInt(key, h).apply(); build() }, cur, 0, false).show()
    }

    private fun resetSettings() {
        AlertDialog.Builder(this)
            .setTitle("إعادة ضبط الإعدادات؟")
            .setMessage("كل الخيارات ترجع للافتراضي. مدينتك وصورة الخلفية تبقى.")
            .setPositiveButton("إعادة ضبط") { _, _ ->
                val e = p().edit()
                listOf(
                    "rain_style", "tod", "dim", "dust_on", "lightning", "saver", "farm_on", "earth_on", "earth_view", "earth_view_lock", "earth_home_blur", "earth_home_dark", "earth_fixed", "earth_lights", "sound", "snd_vol",
                    "quiet_on", "quiet_from", "quiet_to", "wunit", "unit", "home", "src", "src_used"
                ).forEach { e.remove(it) }
                e.putString("last", "").apply()
                build()
                toast("تمت إعادة الضبط")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun section(title: String, rows: List<View>) {
        if (title.isNotEmpty()) box.addView(Ui.text(this, title, 14f, muted, bold = true).apply {
            setPadding(Ui.dp(this@SettingsActivity, 6), 0, 0, Ui.dp(this@SettingsActivity, 8))
        }, lp(22))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.card(this@SettingsActivity, cardc)
        }
        rows.forEachIndexed { i, v ->
            if (i > 0) card.addView(View(this).apply { setBackgroundColor(0xFF2C3646.toInt()) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            card.addView(v)
        }
        box.addView(card, lp(if (title.isEmpty()) 16 else 0))
    }

    private fun chips(): LinearLayout {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 14), Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 14))
        }
        wrap.addView(Ui.text(this, "تجربة شكل الخلفية", 17f))
        wrap.addView(Ui.text(this, "تطبّق الحالة فوراً لمعاينتها", 13f, muted))
        val all = listOf("rain" to "🌧️ مطر", "snow" to "❄️ ثلج", "storm" to "⛈️ عاصفة", "fog" to "🌫️ ضباب", "dust" to "🏜️ غبار", "clear" to "☀️ صحو")
        all.chunked(3).forEachIndexed { r, rowItems ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { (k, n) ->
                line.addView(Ui.text(this, n, 13f).apply {
                    gravity = Gravity.CENTER
                    background = Ui.card(this@SettingsActivity, 0xFF2C3646.toInt(), 14)
                    setPadding(Ui.dp(this@SettingsActivity, 4), Ui.dp(this@SettingsActivity, 10), Ui.dp(this@SettingsActivity, 4), Ui.dp(this@SettingsActivity, 10))
                    Ui.press(this) { test(k) }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = Ui.dp(this@SettingsActivity, 6)
                })
            }
            wrap.addView(line, lp(if (r == 0) 12 else 6))
        }
        return wrap
    }

    /** Thumbnail of the wallpaper: tap it to watch the weather animated on it, full screen. */
    private fun previewCard(): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 12))
        }
        val frame = FrameLayout(this).apply {
            background = Ui.card(this@SettingsActivity, 0xFF2C3646.toInt(), 16)
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            Ui.press(this) { startActivity(Intent(this@SettingsActivity, PreviewActivity::class.java)) }
        }
        val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(Ui.text(this, "👁  اضغط لمعاينة الطقس مباشرة على خلفيتك", 14f, bold = true).apply {
            gravity = Gravity.CENTER
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
            setBackgroundColor(Color.argb(110, 0, 0, 0))
            setPadding(Ui.dp(this@SettingsActivity, 8), Ui.dp(this@SettingsActivity, 10), Ui.dp(this@SettingsActivity, 8), Ui.dp(this@SettingsActivity, 10))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        wrap.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 190)))
        Thread {
            val bmp = Fx.loadThumb(this, 600)
            runOnUiThread { if (!isFinishing && bmp != null) iv.setImageBitmap(bmp) }
        }.start()
        return wrap
    }

    private fun styleRows(): List<View> {
        val cur = Fx.style(this)
        val rows = ArrayList<View>()
        Fx.styles.forEach { st ->
            rows.add(row((if (st.id == cur) "●  " else "○  ") + st.name, st.desc) {
                Fx.setStyle(this, st.id)
                toast("تم اختيار: " + st.name)
                build()
            })
        }
        val k = Fx.intensity(this)
        rows.add(row("غزارة المطر", "تتبع الطقس الحقيقي. آخر قراءة: " +
            Fx.levelName(k) + " (" + Math.round(k * 100) + "%)", null))
        return rows
    }

    private fun build(reset: Boolean = false) {
        val y = scroll.scrollY
        box.removeAllViews()
        val pg = page
        if (pg == null) buildHome() else buildPage(pg)
        scroll.post { scroll.scrollTo(0, if (reset) 0 else y) }
    }

    private fun header(title: String, back: () -> Unit) {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(Ui.text(this, "→", 28f).apply {
            setPadding(0, Ui.dp(this@SettingsActivity, 8), Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 8))
            contentDescription = "رجوع"
            Ui.press(this) { back() }
        })
        bar.addView(Ui.text(this, title, 24f, bold = true))
        box.addView(bar, lp())
    }

    private fun openPage(id: String) {
        page = id
        build(true)
    }

    /** One topic on the main list: icon, title, a live summary of its current state, and an arrow. */
    private fun topicRow(icon: String, title: String, sub: String, id: String) {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.card(this@SettingsActivity, cardc)
            setPadding(Ui.dp(this@SettingsActivity, 14), Ui.dp(this@SettingsActivity, 14), Ui.dp(this@SettingsActivity, 14), Ui.dp(this@SettingsActivity, 14))
        }
        r.addView(Ui.text(this, icon, 22f).apply {
            gravity = Gravity.CENTER
            background = Ui.card(this@SettingsActivity, 0xFF2C3646.toInt(), 14)
        }, LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(this, title, 17f, bold = true))
        if (sub.isNotEmpty()) col.addView(Ui.text(this, sub, 13f, muted))
        r.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = Ui.dp(this@SettingsActivity, 14)
            marginEnd = Ui.dp(this@SettingsActivity, 8)
        })
        r.addView(Ui.text(this, "‹", 26f, muted))
        Ui.press(r) { openPage(id) }
        box.addView(r, lp(10))
    }

    private fun buildHome() {
        header("الإعدادات") { finish() }

        val country = Core.countryName(this)
        val celsius = p().getString("unit", "c") != "f"
        val ms = p().getString("wunit", "kmh") == "ms"
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }
        val sound = ArrayList<String>()
        if (RainSound.enabled(this)) sound.add("الأصوات")
        if (Alerts.isOn(this)) sound.add("تنبيه المطر")
        val run = ArrayList<String>()
        run.add(if (Core.isLive(this)) "خلفية متحركة" else "خلفية ثابتة")
        if (p().getBoolean("auto", false)) run.add("تحديث تلقائي")

        box.addView(View(this), lp(6))
        topicRow("📍", "الموقع", Core.city(this) + (if (country.isNotEmpty()) "، $country" else ""), "location")
        topicRow("🌐", "مصدر الطقس", Weather.sourceLabel(Weather.source(this)), "source")
        topicRow("👁", "المعاينة", "شاهد الطقس على خلفيتك وجرّب الحالات", "preview")
        topicRow("🖼️", "الخلفية",
            when {
                Fx.earthOn(this) -> "🌍 الكرة الأرضية (متحركة)"
                Fx.farmOn(this) -> "🎬 مزرعة القصة (متحركة)"
                Core.hasBase(this) -> "صورة جاهزة"
                else -> "تلقائي: خلفية الجهاز"
            }, "wallpaper")
        topicRow("✨", "المؤثرات", Fx.styleName(Fx.style(this)), "effects")
        topicRow("⚡", "التشغيل", run.joinToString(" · "), "run")
        topicRow("🔔", "الصوت والتنبيه", if (sound.isEmpty()) "مغلق" else sound.joinToString(" · "), "sound")
        topicRow("📏", "الوحدات", (if (celsius) "°C" else "°F") + " · " + (if (ms) "م/ث" else "كم/س"), "units")
        topicRow("ℹ️", "حول التطبيق", "الإصدار $ver", "about")

        box.addView(Ui.text(this, "بيانات الطقس من " + Weather.sourceName(this), 12f, muted).apply { gravity = Gravity.CENTER }, lp(24))
    }

    private fun buildPage(id: String) {
        when (id) {
            "location" -> {
                header("الموقع") { page = null; build(true) }
                val country = Core.countryName(this)
                section("", listOf(
                    row("الدولة", if (country.isNotEmpty()) country else "كل الدول") {
                        CountryPicker.show(this) { build() }
                    },
                    row("المدينة", Core.city(this)) { CityPicker.show(this) { build() } },
                    row("📍 موقعي الحالي", "يحدد مكانك بدقة عبر GPS ويحدّث الطقس") { useGps() }
                ))
                box.addView(Ui.text(this, "اختر الدولة وبعدها المدينة، أو اضغط على المدينة مباشرة وابحث بالاسم.", 12f, muted).apply {
                    setPadding(Ui.dp(this@SettingsActivity, 6), 0, 0, 0)
                }, lp(10))
            }

            "preview" -> {
                header("المعاينة") { page = null; build(true) }
                section("", listOf(previewCard()))
                section("🧪  تجربة الحالات", listOf(chips()))
            }

            "wallpaper" -> {
                header("الخلفية") { page = null; build(true) }
                section("", listOf(
                    row("معرض الخلفيات", "ثابتة ومتحركة (مزرعة القصة، الكرة الأرضية)") {
                        startActivityForResult(Intent(this, GalleryActivity::class.java), 2)
                    },
                    row("صورة الخلفية",
                        if (Core.hasBase(this)) "جاهزة — اضغط لاختيار صورة أخرى" else "تلقائي: خلفية جهازك الحالية. اضغط لاختيار صورة أخرى") { pick() },
                    row("استخدام خلفية الجهاز الحالية", "ياخذ الخلفية الموجودة الآن ويضيف عليها المؤثرات") {
                        bg { if (Core.captureCurrent(this)) "تم أخذ خلفية جهازك." else "تعذّر: ارجع لخلفية عادية من إعدادات الجهاز أو اختر صورة." }
                    }
                ))
                if (Fx.earthOn(this)) {
                    section("🌍  خلفية الكرة الأرضية", listOf(
                        sliderRow(
                            "ضبابية الشاشة الرئيسية",
                            "الكرة ثابتة نفسها بالقفل والرئيسية: القفل واضح والرئيسية ضبابية حتى الأيقونات تنقري، وتنزل بنعومة ويا فتح القفل. اسحب لليمين تزيد ولليسار تقل",
                            p().getInt("earth_home_blur", 55).coerceIn(0, 100) / 100f
                        ) { v -> p().edit().putInt("earth_home_blur", Math.round(v * 100)).apply() },
                        sliderRow(
                            "تعتيم الشاشة الرئيسية",
                            "تعتيم خفيف فوق الضبابية حتى الأيقونات وأسماؤها تنقري، يتحكم بيه وحده بدون ما يأثر على الضبابية",
                            p().getInt("earth_home_dark", 30).coerceIn(0, 100) / 100f
                        ) { v -> p().edit().putInt("earth_home_dark", Math.round(v * 100)).apply() },
                        row("👁 معاينة الضبابية على الكرة", "تختفي الإعدادات ويبقى بس الكرة والمنزلق، حتى تشوف الوضوح وتخلي اللي يناسبك") {
                            startActivity(Intent(this@SettingsActivity, PreviewActivity::class.java).putExtra("blur_mode", true))
                        },
                        row("شكل الكرة وباقي إعداداتها", "كاملة أو أفق أو مائلة، الإضاءة وأضواء المدن، بشاشة معاينة الكرة") {
                            startActivity(Intent(this@SettingsActivity, PreviewActivity::class.java))
                        }
                    ))
                }
            }

            "effects" -> {
                header("المؤثرات") { page = null; build(true) }
                val todOn = Fx.todOn(this)
                if (Fx.earthOn(this)) {
                    section("🌍  الكرة الأرضية", listOf(
                        row("إعدادات الكرة", "شكل الكرة الثابت والإضاءة وأضواء المدن والوقت بشاشة معاينة الكرة، والضبابية بإعدادات الخلفية") {
                            startActivity(Intent(this@SettingsActivity, PreviewActivity::class.java))
                        }
                    ))
                }
                section("شكل المطر", styleRows())
                section("خيارات إضافية", listOf(
                    switchRow("تدرّج الوقت", "تغمق بالليل وتتلوّن عند الفجر والغروب", todOn) { v ->
                        Fx.setTodOn(this, v)
                        build()
                    },
                    dimIf(!todOn, sliderRow("قوة التعتيم الليلي", "", Fx.dim(this)) { Fx.setDim(this, it) }),
                    switchRow("الغبار", "يظهر لما يكون الغبار عالي بمدينتك", Fx.dustOn(this)) { v -> Fx.setFlag(this, "dust_on", v) },
                    switchRow("البرق", "وميض وصاعقة بالعاصفة الرعدية", Fx.lightningOn(this)) { v -> Fx.setFlag(this, "lightning", v) },
                    switchRow("توفير البطارية", "نصف الجسيمات و15 إطار بالثانية بالخلفية المتحركة", Fx.saverOn(this)) { v -> Fx.setFlag(this, "saver", v) }
                ))
            }

            "run" -> {
                header("التشغيل") { page = null; build(true) }
                val live = Core.isLive(this)
                section("", listOf(
                    switchRow("خلفية متحركة", "للقفل فقط: اختر «شاشة القفل» عند التعيين", live) { on ->
                        if (on) enableLive() else disableLive()
                        build()
                    },
                    dimIf(live, switchRow("تطبيق على الشاشة الرئيسية أيضاً", "للخلفية الثابتة فقط", p().getBoolean("home", false)) { v ->
                        p().edit().putBoolean("home", v).apply()
                    }),
                    switchRow("تحديث تلقائي حسب الطقس", "كل 15 دقيقة تقريباً", p().getBoolean("auto", false)) { v ->
                        Core.setAuto(this, v)
                        toast(if (v) "تم تفعيل التحديث التلقائي" else "تم إيقاف التحديث التلقائي")
                    },
                    row("تحديث الخلفية الآن", "حسب طقس مدينتك الحالية") { updateNow() }
                ))
            }

            "sound" -> {
                header("الصوت والتنبيه") { page = null; build(true) }
                val alertOn = Alerts.isOn(this)
                val quiet = Alerts.quietOn(this)
                section("🔊  الصوت", listOf(
                    switchRow("الأصوات", "المطر وأصوات المزرعة · داخل التطبيق فقط", RainSound.enabled(this)) { v ->
                        RainSound.setEnabled(this, v)
                        build()
                    },
                    dimIf(!RainSound.enabled(this), sliderRow("مستوى الصوت", "لكل الأصوات", RainSound.volume(this)) { RainSound.setVolume(this, it) })
                ))
                section("🔔  التنبيه", listOf(
                    switchRow("تنبيه قبل المطر", "إشعار قبله بساعة أو ساعتين", alertOn) { v ->
                        setAlert(v)
                        build()
                    },
                    dimIf(!alertOn, switchRow("ساعات الهدوء", "بدون إشعارات خلال هذه الفترة", quiet) { v ->
                        p().edit().putBoolean("quiet_on", v).apply()
                        build()
                    }),
                    dimIf(!alertOn || !quiet, row("من الساعة", hourLabel(Alerts.quietFrom(this))) { pickHour("quiet_from", 23) }),
                    dimIf(!alertOn || !quiet, row("إلى الساعة", hourLabel(Alerts.quietTo(this))) { pickHour("quiet_to", 7) }),
                    row("جرّب الإشعار", "يرسل إشعار تجريبي الآن") { testAlert() }
                ))
                section("☀️  الصبح والهواء", listOf(
                    switchRow("تنبيه الصبح", "ملخص جو اليوم", Daily.morningOn(this)) { v -> setDaily("morning_on", v) },
                    row("وقت تنبيه الصبح", hourLabel(Daily.morningHour(this))) { pickHour("morning_hour", 7) },
                    switchRow("تنبيه الغبار", "عند تلوث الهواء أو العجاج", Daily.dustOn(this)) { v -> setDaily("dust_alert", v) },
                    row("جودة الهواء الآن", "اضغط للفحص") { bg { Daily.air(this).text() } }
                ))
                section("🔭  السماء", listOf(
                    switchRow("الخسوف والكسوف والشهب", "إشعار قبل الحدث", Sky.eventsOn(this)) { v -> setDaily("sky_on", v) },
                    switchRow("محطة الفضاء", "نقطة على الكرة وتنبيه عند مرورها", Sky.issOn(this)) { v -> setDaily("iss_on", v) }
                ))
            }

            "source" -> {
                header("مصدر الطقس") { page = null; build(true) }
                val cur = Weather.source(this)
                section("", Weather.sources.map { src ->
                    row((if (src.id == cur) "✓  " else "") + src.name, src.desc) {
                        p().edit().putString("src", src.id).putString("src_used", src.id).remove("cache").apply()
                        build()
                    }
                })
                box.addView(Ui.text(this, "المصدر يؤثر على الحرارة وحالة الجو. إذا تعذّر المصدر المختار يرجع التطبيق تلقائياً إلى Open-Meteo.", 12f, muted).apply {
                    setPadding(Ui.dp(this@SettingsActivity, 6), 0, 0, 0)
                }, lp(10))
            }

            "units" -> {
                header("الوحدات") { page = null; build(true) }
                val celsius = p().getString("unit", "c") != "f"
                val ms = p().getString("wunit", "kmh") == "ms"
                section("", listOf(
                    row("وحدة الحرارة", if (celsius) "مئوية (°C) — اضغط للتغيير" else "فهرنهايت (°F) — اضغط للتغيير") {
                        p().edit().putString("unit", if (celsius) "f" else "c").apply()
                        build()
                    },
                    row("وحدة الريح", if (ms) "متر/ثانية (م/ث) — اضغط للتغيير" else "كم/ساعة (كم/س) — اضغط للتغيير") {
                        p().edit().putString("wunit", if (ms) "kmh" else "ms").apply()
                        build()
                    }
                ))
            }

            else -> {
                header("حول التطبيق") { page = null; build(true) }
                val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }
                section("", listOf(
                    row("البحث عن تحديث", "الإصدار الحالي: $ver") { updateApp() },
                    row("إعادة ضبط الإعدادات", "يرجّع الخيارات للافتراضي") { resetSettings() }
                ))
                box.addView(Ui.text(this, "بيانات الطقس من " + Weather.sourceName(this), 12f, muted).apply { gravity = Gravity.CENTER }, lp(24))
            }
        }
    }

    private fun useGps() = Core.useMyLocation(this) { build() }

    private fun setAlert(on: Boolean) {
        if (on && !Alerts.canNotify(this)) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 6)
        Alerts.setOn(this, on)
        toast(if (on) "تم تفعيل تنبيه المطر" else "تم إيقاف تنبيه المطر")
    }

    private fun setDaily(key: String, on: Boolean) {
        if (on && !Alerts.canNotify(this)) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 6)
        Daily.set(this, key, on)
        build()
    }

    private fun testAlert() {
        if (!Alerts.canNotify(this)) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 6)
            toast("اسمح بالإشعارات ثم اضغط «جرّب الإشعار» مرة ثانية.")
        } else {
            Alerts.notifyRain(this, 1, Fx.intensity(this), Core.city(this))
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun bg(work: () -> String) {
        Thread {
            val m = try { work() } catch (e: Throwable) { "تعذّر: " + e.message }
            runOnUiThread { toast(m) }
        }.start()
    }

    private fun test(cond: String) = bg {
        if (!Core.ensureBase(this)) "اختر صورة أولاً."
        else { Core.show(this, cond); "تم تطبيق: " + Core.name(cond) }
    }

    private fun updateNow() = bg {
        if (!Core.ensureBase(this)) "اختر صورة أولاً."
        else {
            val c = Core.update(this, true)
            if (c == null) "تعذّر جلب الطقس، تأكد من الإنترنت." else "الحالة الآن: " + Core.name(c)
        }
    }

    private fun pick() {
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }, 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2 && resultCode == RESULT_OK) {
            build()
            if (data?.getBooleanExtra("farm", false) == true || data?.getBooleanExtra("earth", false) == true) startLive()
        }
        val uri = data?.data
        if (requestCode == 1 && resultCode == RESULT_OK && uri != null) {
            Thread {
                val m = try { Core.saveBase(this, uri); "تم حفظ الصورة." } catch (e: Throwable) { "تعذّر حفظ الصورة: " + e.message }
                runOnUiThread { toast(m); build() }
            }.start()
        }
    }

    private var permAsked = false

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 5) enableLive()
        if (requestCode == 7 && grantResults.any { it == android.content.pm.PackageManager.PERMISSION_GRANTED }) useGps()
        if (requestCode == 6 && grantResults.firstOrNull() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Alerts.setOn(this, false)
            Daily.set(this, "morning_on", false)
            Daily.set(this, "dust_alert", false)
            Daily.set(this, "sky_on", false)
            Daily.set(this, "iss_on", false)
            toast("بدون إذن الإشعارات ما يوصلك التنبيه.")
            build()
        }
    }

    private fun enableLive() {
        if (Core.hasBase(this)) { startLive(); return }
        if (android.os.Build.VERSION.SDK_INT < 33 && !permAsked &&
            checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            permAsked = true
            requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 5)
            return
        }
        Thread {
            val ok = Core.captureCurrent(this)
            runOnUiThread {
                if (ok) startLive()
                else {
                    toast("ما قدرت آخذ خلفية جهازك تلقائياً. اختر صورة من «صورة الخلفية» ثم فعّل المتحركة.")
                    build()
                }
            }
        }.start()
    }

    private fun startLive() {
        p().edit().putBoolean("live", true).apply()
        bg { Core.update(this, true); "في الشاشة الجاية اختر «شاشة القفل» فقط ثم اضغط تعيين، حتى تبقى خلفية الشاشة الرئيسية كما هي." }
        try {
            startActivity(
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(this, RainWallpaperService::class.java)
                )
            )
        } catch (e: Exception) {
            startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        }
    }

    private fun disableLive() {
        p().edit().putBoolean("live", false).apply()
        bg {
            if (Core.hasBase(this)) Core.apply(this, p().getString("cond", "clear") ?: "clear")
            "رجعت للخلفية الثابتة."
        }
    }

    private fun updateApp() {
        toast("جارٍ البحث عن تحديث...")
        Thread {
            try {
                val info = Updater.check(this)
                if (info == null) {
                    runOnUiThread { toast("أنت على آخر إصدار.") }
                } else {
                    runOnUiThread { toast("جارٍ تنزيل الإصدار ${info.code}...") }
                    val f = Updater.download(this, info)
                    runOnUiThread {
                        toast("تم التنزيل. اضغط «تثبيت» في الشاشة الجاية.")
                        Updater.install(this, f)
                    }
                }
            } catch (e: Throwable) {
                runOnUiThread { toast("تعذّر التحديث: " + e.message) }
            }
        }.start()
    }
}
