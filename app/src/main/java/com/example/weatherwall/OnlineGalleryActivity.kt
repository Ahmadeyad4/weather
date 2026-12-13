package com.example.weatherwall

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** Wallpapers from Pexels (free API key typed once in the app). Tap a picture to use it as the base wallpaper. */
class OnlineGalleryActivity : Activity() {
    private class Photo(val by: String, val thumb: String, val full: String)

    private val bgc = 0xFF0E131A.toInt()
    private val cardc = 0xFF1B2330.toInt()
    private val muted = 0xFF9AA7B8.toInt()
    private lateinit var cols: Array<LinearLayout>
    private lateinit var status: TextView
    private lateinit var more: TextView
    private lateinit var input: EditText
    private val pool = Executors.newFixedThreadPool(4)
    private var query = ""
    private var page = 0
    private var added = 0
    private var gen = 0
    private var loading = false
    private var cellH = 0

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun key() = Core.prefs(this).getString("pexels_key", "")?.trim() ?: ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        window.setBackgroundDrawable(ColorDrawable(bgc))
        window.statusBarColor = bgc
        val dm = resources.displayMetrics
        val gap = dp(12)
        cellH = (((dm.widthPixels - dp(32) - gap) / 2) * 1.5f).toInt()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(box) })

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(Ui.text(this, "→", 28f).apply {
            setPadding(0, dp(8), dp(16), dp(8))
            contentDescription = "رجوع"
            Ui.press(this) { finish() }
        })
        bar.addView(Ui.text(this, "صور من الإنترنت", 24f, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(Ui.text(this, "🔑", 24f).apply {
            setPadding(dp(12), dp(8), dp(4), dp(8))
            contentDescription = "مفتاح Pexels"
            Ui.press(this) { keyDialog() }
        })
        box.addView(bar)

        val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        input = EditText(this).apply {
            hint = "ابحث بالإنجليزي: rain, sky, mountains..."
            setHintTextColor(muted)
            setTextColor(Color.WHITE)
            textSize = 15f
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = Ui.card(this@OnlineGalleryActivity, cardc, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnEditorActionListener { _, a, _ ->
                if (a == EditorInfo.IME_ACTION_SEARCH) { startSearch(text.toString()); true } else false
            }
        }
        searchRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchRow.addView(Ui.text(this, "🔍", 24f).apply {
            setPadding(dp(14), dp(8), dp(6), dp(8))
            contentDescription = "بحث"
            Ui.press(this) { startSearch(input.text.toString()) }
        })
        box.addView(searchRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("🌿 طبيعة" to "nature", "🌧️ مطر" to "rain", "☁️ سماء" to "sky clouds", "⛰️ جبال" to "mountains",
            "🌊 بحر" to "sea", "🌃 مدينة" to "city night", "🏜️ صحراء" to "desert", "🌌 نجوم" to "stars").forEach { (label, q) ->
            chipRow.addView(Ui.text(this, label, 14f).apply {
                background = Ui.card(this@OnlineGalleryActivity, 0xFF2C3646.toInt(), 14)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                Ui.press(this) { input.setText(q); startSearch(q) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
        box.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        status = Ui.text(this, "", 14f, muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) }
        box.addView(status)

        val grid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        cols = Array(2) { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
        grid.addView(cols[0], LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = gap })
        grid.addView(cols[1], LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(grid)

        more = Ui.text(this, "عرض المزيد", 16f, bold = true).apply {
            gravity = Gravity.CENTER
            background = Ui.card(this@OnlineGalleryActivity, 0xFF2C3646.toInt(), 14)
            setPadding(0, dp(12), 0, dp(12))
            visibility = View.GONE
            Ui.press(this) { loadPage() }
        }
        box.addView(more, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })

        box.addView(Ui.text(this, "الصور من Pexels", 12f, muted).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
            Ui.press(this) { open("https://www.pexels.com") }
        })

        if (key().isEmpty()) {
            status.text = "ما أكو مفتاح. اضغط 🔑 وأدخل مفتاح Pexels المجاني."
            keyDialog()
        } else startSearch("")
    }

    private fun open(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Throwable) {}
    }

    private fun keyDialog() {
        val et = EditText(this).apply {
            setText(key())
            setSingleLine()
            hint = "Pexels API key"
        }
        AlertDialog.Builder(this)
            .setTitle("مفتاح Pexels")
            .setMessage("سجّل مجاناً بموقع Pexels (قسم API) وانسخ المفتاح هنا. يُحفظ على جهازك فقط.")
            .setView(et)
            .setPositiveButton("حفظ") { _, _ ->
                Core.prefs(this).edit().putString("pexels_key", et.text.toString().trim()).apply()
                startSearch(input.text.toString())
            }
            .setNeutralButton("الحصول على مفتاح") { _, _ -> open("https://www.pexels.com/api/") }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun startSearch(q: String) {
        gen++
        query = q.trim()
        page = 0
        added = 0
        loading = false
        cols.forEach { it.removeAllViews() }
        more.visibility = View.GONE
        loadPage()
    }

    private fun loadPage() {
        if (loading) return
        val k = key()
        if (k.isEmpty()) {
            status.text = "ما أكو مفتاح. اضغط 🔑 وأدخل مفتاح Pexels المجاني."
            return
        }
        loading = true
        val my = gen
        page++
        val pg = page
        status.text = "جارٍ التحميل..."
        more.visibility = View.GONE
        Thread {
            try {
                val base = if (query.isEmpty()) "https://api.pexels.com/v1/curated?"
                else "https://api.pexels.com/v1/search?query=" + URLEncoder.encode(query, "UTF-8") + "&orientation=portrait&"
                val con = URL(base + "per_page=20&page=" + pg).openConnection() as HttpURLConnection
                con.setRequestProperty("Authorization", k)
                con.connectTimeout = 15000
                con.readTimeout = 15000
                when (con.responseCode) {
                    401, 403 -> throw IllegalStateException("المفتاح غير صحيح")
                    429 -> throw IllegalStateException("طلبات كثيرة، جرّب بعد شوي")
                }
                val txt = con.inputStream.bufferedReader().use { it.readText() }
                val arr = JSONObject(txt).getJSONArray("photos")
                val list = ArrayList<Photo>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val s = o.getJSONObject("src")
                    list.add(Photo(o.optString("photographer"), s.getString("medium"), s.getString("portrait")))
                }
                runOnUiThread {
                    if (my != gen) return@runOnUiThread
                    loading = false
                    show(list)
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    if (my != gen) return@runOnUiThread
                    loading = false
                    page--
                    status.text = "تعذّر: " + (e.message ?: "تحقق من الإنترنت")
                    if (added > 0) more.visibility = View.VISIBLE
                }
            }
        }.start()
    }

    private fun show(list: List<Photo>) {
        status.text = if (list.isEmpty() && added == 0) "ما لقيت نتائج." else ""
        list.forEach { addCell(it) }
        more.visibility = if (list.size >= 20 && page < 5) View.VISIBLE else View.GONE
    }

    private fun addCell(p: Photo) {
        val col = cols[added % 2]
        added++
        val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Ui.card(this@OnlineGalleryActivity, cardc, 16)
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            contentDescription = p.by
            Ui.press(this) { choose(p) }
        }
        cell.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cellH))
        cell.addView(Ui.text(this, "📷 " + p.by, 12f, muted).apply {
            setSingleLine()
            setPadding(dp(4), dp(4), 0, 0)
        })
        col.addView(cell, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        pool.execute {
            try {
                val bmp = URL(p.thumb).openStream().use { BitmapFactory.decodeStream(it) }
                if (bmp != null) runOnUiThread { if (isFinishing) bmp.recycle() else iv.setImageBitmap(bmp) }
            } catch (e: Throwable) {
            }
        }
    }

    private fun choose(p: Photo) {
        Toast.makeText(this, "جارٍ التحميل...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val bmp = URL(p.full).openStream().use { BitmapFactory.decodeStream(it) }
                    ?: throw IllegalStateException("تعذّر فتح الصورة")
                Core.saveBitmap(this, bmp)
                runOnUiThread {
                    Toast.makeText(this, "تم اختيار الخلفية. تصوير: " + p.by + " (Pexels)", Toast.LENGTH_LONG).show()
                    setResult(RESULT_OK)
                    finish()
                }
            } catch (e: Throwable) {
                runOnUiThread { Toast.makeText(this, "تعذّر: " + e.message, Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    override fun onDestroy() {
        pool.shutdownNow()
        super.onDestroy()
    }
}
