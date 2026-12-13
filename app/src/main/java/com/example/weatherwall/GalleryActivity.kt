package com.example.weatherwall

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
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
        Scenes.list.forEach { items.add(Item("s", it.id, it.name)) }
        Scenes.assetNames(this).forEach { items.add(Item("a", it, it.substringBeforeLast('.'))) }

        val views = ArrayList<ImageView>()
        var i = 0
        while (i < items.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in 0..1) {
                val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                if (i + k < items.size) {
                    val it = items[i + k]
                    val iv = ImageView(this).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = Ui.card(this@GalleryActivity, 0xFF1B2330.toInt(), 16)
                        outlineProvider = ViewOutlineProvider.BACKGROUND
                        clipToOutline = true
                        contentDescription = it.name
                        Ui.press(this) { choose(it) }
                    }
                    views.add(iv)
                    cell.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cellH))
                    cell.addView(Ui.text(this, it.name, 14f).apply {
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

        Thread {
            val tw = 260
            val th = (tw * ratio).toInt()
            items.forEachIndexed { idx, it ->
                val bmp: Bitmap? = try {
                    if (it.kind == "s") Scenes.render(it.key, tw, th) else Scenes.loadAsset(this, it.key, tw)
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

    private fun choose(it: Item) {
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
