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

object CityPicker {
    fun show(a: Activity, onDone: () -> Unit) {
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(Ui.dp(a, 20), Ui.dp(a, 8), Ui.dp(a, 20), 0)
        }
        val input = EditText(a).apply {
            hint = "ابحث عن أي مدينة في العالم..."
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(a).apply { addView(list) }
        root.addView(input)
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 340)))
        val dlg = AlertDialog.Builder(a).setTitle("اختر المدينة").setView(root)
            .setNegativeButton("إغلاق", null).create()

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

        fun choose(p: Place) {
            Core.setCity(a, p.name, p.lat, p.lon)
            dlg.dismiss()
            onDone()
        }

        fun fillPresets() {
            list.removeAllViews()
            row("📍 موقعي الحالي", "يستخدم موقع الجهاز") {
                val l = Core.lastLocation(a)
                if (l == null) {
                    a.requestPermissions(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION), 7)
                    Toast.makeText(a, "اسمح بالوصول للموقع وتأكد من تفعيل GPS، ثم اختر مرة ثانية.", Toast.LENGTH_LONG).show()
                } else {
                    Core.setCity(a, "موقعي الحالي", l.latitude, l.longitude)
                    dlg.dismiss()
                    onDone()
                }
            }
            Weather.presets.forEach { p -> row(p.name, p.sub) { choose(p) } }
        }

        fun fillResults(ps: List<Place>?) {
            list.removeAllViews()
            if (ps == null) { row("تعذّر البحث", "تأكد من الإنترنت") {}; return }
            if (ps.isEmpty()) { row("لا توجد نتائج", "جرّب كتابة الاسم بشكل آخر") {}; return }
            ps.forEach { p -> row(p.name, p.sub) { choose(p) } }
        }

        fillPresets()
        val h = Handler(Looper.getMainLooper())
        var pending: Runnable? = null
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                pending?.let { h.removeCallbacks(it) }
                val q = s.toString().trim()
                if (q.length < 2) { fillPresets(); return }
                val r = Runnable {
                    Thread {
                        val res = try { Weather.search(q) } catch (e: Throwable) { null }
                        a.runOnUiThread { if (input.text.toString().trim() == q) fillResults(res) }
                    }.start()
                }
                pending = r
                h.postDelayed(r, 450)
            }
        })
        dlg.show()
    }
}
