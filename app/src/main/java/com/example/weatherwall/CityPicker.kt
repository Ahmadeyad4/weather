package com.example.weatherwall

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Shared bits for the two pickers (search box + scrolling list in a dialog). */
private class PickerUi(val a: Activity, hintText: String) {
    val root = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(Ui.dp(a, 20), Ui.dp(a, 8), Ui.dp(a, 20), 0)
    }
    val input = EditText(a).apply {
        hint = hintText
        setSingleLine()
        imeOptions = EditorInfo.IME_ACTION_SEARCH
    }
    val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }

    init {
        root.addView(input)
        root.addView(ScrollView(a).apply { addView(list) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 340)))
    }

    fun row(title: String, sub: String, click: () -> Unit) {
        val r = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 12))
        }
        r.addView(TextView(a).apply { text = title; textSize = 17f })
        if (sub.isNotEmpty()) r.addView(TextView(a).apply { text = sub; textSize = 13f; alpha = 0.6f })
        Ui.press(r, click)
        list.addView(r)
    }
}

object CityPicker {
    fun show(a: Activity, onDone: () -> Unit) {
        val cc = Core.countryCode(a)
        val countryName = Core.countryName(a)
        val ui = PickerUi(a, if (countryName.isNotEmpty()) "ابحث عن مدينة في $countryName..." else "ابحث عن أي مدينة في العالم...")
        val dlg = AlertDialog.Builder(a)
            .setTitle(if (countryName.isNotEmpty()) "اختر المدينة — $countryName" else "اختر المدينة")
            .setView(ui.root)
            .setNegativeButton("إغلاق", null).create()

        fun choose(p: Place) {
            Core.setCity(a, p.name, p.lat, p.lon)
            if (p.cc.isNotEmpty()) Core.setCountry(a, p.cc.uppercase(), p.country)
            dlg.dismiss()
            onDone()
        }

        var gen = 0

        fun fillResults(ps: List<Place>?) {
            gen++
            ui.list.removeAllViews()
            if (ps == null) { ui.row("تعذّر البحث", "تأكد من الإنترنت") {}; return }
            if (ps.isEmpty()) { ui.row("لا توجد نتائج", "جرّب كتابة الاسم بشكل آخر") {}; return }
            ps.forEach { p -> ui.row(p.name, p.sub) { choose(p) } }
        }

        fun topRows() {
            ui.row("🌍 الدولة: " + (if (countryName.isNotEmpty()) countryName else "كل الدول"), "اضغط لتغيير الدولة") {
                dlg.dismiss()
                CountryPicker.show(a, onDone)
            }
            ui.row("📍 موقعي الحالي", "يستخدم موقع الجهاز") {
                val l = Core.lastLocation(a)
                if (l == null) {
                    a.requestPermissions(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION), 7)
                    Toast.makeText(a, "اسمح بالوصول للموقع وتأكد من تفعيل GPS، ثم اختر مرة ثانية.", Toast.LENGTH_LONG).show()
                } else {
                    Core.setCity(a, "موقعي الحالي", l.latitude, l.longitude)
                    Core.setCountry(a, "", "")
                    dlg.dismiss()
                    onDone()
                }
            }
        }

        fun searchAsync(q: String, then: (List<Place>?) -> Unit) {
            Thread {
                val res = try { Weather.search(q, cc) } catch (e: Throwable) { null }
                a.runOnUiThread { then(res) }
            }.start()
        }

        fun fillPresets() {
            val my = ++gen
            ui.list.removeAllViews()
            topRows()
            if (cc.isEmpty() || cc == "IQ") {
                Weather.presets.forEach { p -> ui.row(p.name, p.sub) { choose(p) } }
            } else {
                // other country: suggest its capital first, the rest by searching
                val cap = Countries.byCode(cc)?.capital
                ui.row("اكتب اسم المدينة للبحث", "داخل $countryName") {}
                if (cap != null) searchAsync(cap) { res ->
                    if (my == gen && ui.input.text.toString().trim().length < 2 && res != null) {
                        res.forEach { p -> ui.row(p.name, p.sub) { choose(p) } }
                    }
                }
            }
        }

        fillPresets()
        val h = Handler(Looper.getMainLooper())
        var pending: Runnable? = null
        ui.input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                pending?.let { h.removeCallbacks(it) }
                val q = s.toString().trim()
                if (q.length < 2) { fillPresets(); return }
                val r = Runnable {
                    searchAsync(q) { res -> if (ui.input.text.toString().trim() == q) fillResults(res) }
                }
                pending = r
                h.postDelayed(r, 450)
            }
        })
        dlg.show()
    }
}

object CountryPicker {
    /** Pick a country, then go straight on to picking a city in it. */
    fun show(a: Activity, onDone: () -> Unit) {
        val ui = PickerUi(a, "ابحث عن دولة...")
        val dlg = AlertDialog.Builder(a).setTitle("اختر الدولة").setView(ui.root)
            .setNegativeButton("إغلاق", null).create()

        fun fill(q: String) {
            ui.list.removeAllViews()
            val cur = Core.countryCode(a)
            if (q.isEmpty()) ui.row((if (cur.isEmpty()) "● " else "○ ") + "🌐 كل الدول", "بحث عام عن أي مدينة") {
                Core.setCountry(a, "", "")
                dlg.dismiss()
                CityPicker.show(a, onDone)
            }
            Countries.all.filter { q.isEmpty() || it.name.contains(q) }.forEach { c ->
                ui.row((if (c.cc == cur) "● " else "○ ") + c.name, "") {
                    Core.setCountry(a, c.cc, c.name)
                    dlg.dismiss()
                    CityPicker.show(a, onDone)
                }
            }
            if (ui.list.childCount == 0) ui.row("لا توجد نتائج", "جرّب اسماً آخر") {}
        }

        fill("")
        ui.input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { fill(s.toString().trim()) }
        })
        dlg.show()
    }
}
