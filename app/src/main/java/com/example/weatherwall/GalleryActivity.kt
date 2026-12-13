package com.example.weatherwall

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

class GalleryActivity : Activity() {
    private val bgc = 0xFF0E131A.toInt()

    private class Item(val kind: String, val key: String, val name: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        window.setBackgroundDrawable(ColorDrawable(bgc))
        window.statusBarColor = bgc
        val dm = resources.displayMetrics
        val ratio = dm.heightPixels.toFloat() / dm.widthPixels
        val gap = Ui.dp(this, 12)
        val cellW = (dm.widthPixels - Ui.dp(this, 32) - gap) / 2
        val cellH = (cellW * ratio * 0.8f).toInt()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@GalleryActivity, 16), Ui.dp(this@GalleryActivity, 8), Ui.dp(this@GalleryActivity, 16), Ui.dp(this@GalleryActivity, 32))
        }
        setContentView(ScrollView(this).apply { addView(box) })

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(Ui.text(this, "→", 28f).apply {
            setPadding(0, Ui.dp(this@GalleryActivity, 8), Ui.dp(this@GalleryActivity, 16), Ui.dp(this@GalleryActivity, 8))
            contentDescription = "رجوع"
            Ui.press(this) { finish() }
        })
        bar.addView(Ui.text(this, "معرض الخلفيات", 24f, bold = true))
        box.addView(bar)
        box.addView(Ui.text(this, "🌐  صور من الإنترنت (Pexels)", 17f).apply {
            background = Ui.card(this@GalleryActivity, 0xFF1B2330.toInt(), 16)
            setPadding(Ui.dp(this@GalleryActivity, 16), Ui.dp(this@GalleryActivity, 14), Ui.dp(this@GalleryActivity, 16), Ui.dp(this@GalleryActivity, 14))
            Ui.press(this) { startActivityForResult(Intent(this@GalleryActivity, OnlineGalleryActivity::class.java), 3) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = gap })

        val items = ArrayList<Item>()
        val views = ArrayList<ImageView>()

        fun section(title: String, list: List<Item>) {
            box.addView(Ui.text(this, title, 18f, bold = true), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = gap * 2 })
            var i = 0
            while (i < list.size) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                for (k in 0..1) {
                    val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    if (i + k < list.size) {
                        val item = list[i + k]
                        items.add(item)
                        val iv = ImageView(this).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            background = Ui.card(this@GalleryActivity, 0xFF1B2330.toInt(), 16)
                            outlineProvider = ViewOutlineProvider.BACKGROUND
                            clipToOutline = true
                            contentDescription = item.name
                            Ui.press(this) { choose(item) }
                        }
                        views.add(iv)
                        cell.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cellH))
                        cell.addView(Ui.text(this, item.name, 14f).apply {
                            gravity = Gravity.CENTER
                            setPadding(0, Ui.dp(this@GalleryActivity, 6), 0, 0)
                        })
                    }
                    val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    if (k == 0) lp.marginEnd = gap
                    row.addView(cell, lp)
                }
                box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = gap })
                i += 2
            }
        }

        val still = ArrayList<Item>()
        Scenes.list.forEach { still.add(Item("s", it.id, it.name)) }
        Scenes.assetNames(this).forEach { still.add(Item("a", it, it.substringBeforeLast('.'))) }
        section("🖼️  ثابتة", still)
        section("🎬  متحركة", listOf(Item("f", "farm", "مزرعة القصة")))

        Thread {
            val tw = 260
            val th = (tw * ratio).toInt()
            items.forEachIndexed { idx, it ->
                val bmp: Bitmap? = try {
                    when (it.kind) { "s" -> Scenes.render(it.key, tw, th); "f" -> farmThumb(tw, th); else -> Scenes.loadAsset(this, it.key, tw) }
                } catch (e: Throwable) { null }
                if (bmp != null) runOnUiThread { views[idx].setImageBitmap(bmp) }
            }
        }.start()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 3 && resultCode == RESULT_OK) {
            setResult(RESULT_OK)
            finish()
        }
    }

    private fun farmThumb(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val f = FarmScene()
        f.sync(this)
        val t = Fx.timeTint(this)
        f.setTint(t.dark, t.warm, t.dawn)
        f.setWeather("clear", 0.5f, 0.2f)
        f.tick()
        f.draw(Canvas(b), w, h)
        return b
    }

    private fun choose(it: Item) {
        if (it.kind == "f") {
            Fx.setFlag(this, "farm_on", true)
            Toast.makeText(this, "تم اختيار: " + it.name, Toast.LENGTH_LONG).show()
            setResult(RESULT_OK, Intent().putExtra("farm", true))
            finish()
            return
        }
        Toast.makeText(this, "جارٍ التطبيق...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val dm = resources.displayMetrics
                val bmp = if (it.kind == "s") Scenes.render(it.key, dm.widthPixels, dm.heightPixels)
                else Scenes.loadAsset(this, it.key, dm.widthPixels) ?: throw IllegalStateException("تعذّر فتح الصورة")
                Core.saveBitmap(this, bmp)
                runOnUiThread {
                    Toast.makeText(this, "تم اختيار الخلفية: " + it.name, Toast.LENGTH_LONG).show()
                    setResult(RESULT_OK)
                    finish()
                }
            } catch (e: Throwable) {
                runOnUiThread { Toast.makeText(this, "تعذّر: " + e.message, Toast.LENGTH_LONG).show() }
            }
        }.start()
    }
}
