package com.example.weatherwall

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/**
 * Wallpaper gallery in two steps: first a choice between still and animated wallpapers,
 * then the list of the chosen kind. Animated ones: the story farm and the Earth seen from space.
 */
class GalleryActivity : Activity() {
    private val bgc = 0xFF0E131A.toInt()
    private val cardc = 0xFF1B2330.toInt()

    private class Item(val kind: String, val key: String, val name: String)

    private lateinit var box: LinearLayout
    private lateinit var scroll: ScrollView

    /** null = the choice screen, "still" = still wallpapers, "live" = animated wallpapers. */
    private var mode: String? = null
    private var gen = 0

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        window.setBackgroundDrawable(ColorDrawable(bgc))
        window.statusBarColor = bgc
        box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(32))
        }
        scroll = ScrollView(this).apply { addView(box) }
        setContentView(scroll)
        mode = savedInstanceState?.getString("mode")
        show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("mode", mode)
    }

    /** Back inside a list returns to the still/animated choice; back on the choice closes the gallery. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (mode != null) { mode = null; show() } else super.onBackPressed()
    }

    private fun show() {
        gen++
        box.removeAllViews()
        scroll.scrollTo(0, 0)
        val title = when (mode) {
            "still" -> "🖼️  ثابتة"
            "live" -> "🎬  متحركة"
            else -> "معرض الخلفيات"
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(Ui.text(this, "→", 28f).apply {
            setPadding(0, dp(8), dp(16), dp(8))
            contentDescription = "رجوع"
            Ui.press(this) { onBackPressed() }
        })
        bar.addView(Ui.text(this, title, 24f, bold = true))
        box.addView(bar)
        when (mode) {
            "still" -> buildStill()
            "live" -> buildLive()
            else -> buildChoice()
        }
    }

    // ---------------------------------------------------------------- step 1: still or animated

    private fun buildChoice() {
        box.addView(Ui.text(this, "اختر نوع الخلفية", 15f, 0xFF9AA7B8.toInt()).apply {
            setPadding(dp(4), dp(4), 0, 0)
        })
        val a = choiceCard("🖼️", "ثابتة", "صور وتصاميم تتغير مع الطقس: مطر، ثلج، ضباب", "still")
        val b = choiceCard("🎬", "متحركة", "مزرعة القصة والكرة الأرضية من الفضاء", "live")
        box.addView(a.first, lp(18).apply { height = dp(190) })
        box.addView(b.first, lp(14).apply { height = dp(190) })

        val wide = 560
        val th = 252
        val g = gen
        Thread {
            val seaBmp: Bitmap? = try { Scenes.render("sea", 360, 640, this) } catch (ex: Throwable) { null }
            val earthBmp: Bitmap? = try { earthThumb(wide, th) } catch (ex: Throwable) { null }
            runOnUiThread {
                if (g != gen || isFinishing) return@runOnUiThread
                if (seaBmp != null) a.second.setImageBitmap(seaBmp)
                if (earthBmp != null) b.second.setImageBitmap(earthBmp)
            }
        }.start()
    }

    /** A big card with a picture behind its title. Returns the card and its picture view. */
    private fun choiceCard(icon: String, title: String, sub: String, target: String): Pair<FrameLayout, ImageView> {
        val card = FrameLayout(this).apply {
            background = Ui.card(this@GalleryActivity, cardc, 22)
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            Ui.press(this) { mode = target; show() }
        }
        val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        card.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        card.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(215, 6, 10, 18))
            )
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(16))
        }
        col.addView(Ui.text(this, "$icon  $title", 26f, bold = true).apply { setShadowLayer(8f, 0f, 2f, Color.BLACK) })
        col.addView(Ui.text(this, sub, 14f, 0xFFD5DCE6.toInt()).apply { setShadowLayer(6f, 0f, 1f, Color.BLACK) })
        card.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        return Pair(card, iv)
    }

    // ---------------------------------------------------------------- step 2: the lists

    private fun buildStill() {
        box.addView(Ui.text(this, "🌐  صور من الإنترنت (Pexels)", 17f).apply {
            background = Ui.card(this@GalleryActivity, cardc, 16)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            Ui.press(this) { startActivityForResult(Intent(this@GalleryActivity, OnlineGalleryActivity::class.java), 3) }
        }, lp(12))
        val still = ArrayList<Item>()
        Scenes.list.forEach { still.add(Item("s", it.id, it.name)) }
        Scenes.assetNames(this).forEach { still.add(Item("a", it, it.substringBeforeLast('.'))) }
        grid(still)
    }

    private fun buildLive() {
        box.addView(Ui.text(this, "تتحرك وتتفاعل مع الوقت والطقس. اضغط على واحدة لتفعيلها.", 14f, 0xFF9AA7B8.toInt()).apply {
            setPadding(dp(4), dp(4), 0, 0)
        })
        grid(listOf(
            Item("e", "earth", "الكرة الأرضية"),
            Item("f", "farm", "مزرعة القصة")
        ))
    }

    /** Two thumbnails per row; each is drawn on a background thread. */
    private fun grid(list: List<Item>) {
        val dm = resources.displayMetrics
        val ratio = dm.heightPixels.toFloat() / dm.widthPixels
        val gap = dp(12)
        val cellW = (dm.widthPixels - dp(32) - gap) / 2
        val cellH = (cellW * ratio * 0.8f).toInt()
        val items = ArrayList<Item>()
        val views = ArrayList<ImageView>()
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
                        background = Ui.card(this@GalleryActivity, cardc, 16)
                        outlineProvider = ViewOutlineProvider.BACKGROUND
                        clipToOutline = true
                        contentDescription = item.name
                        Ui.press(this) { choose(item) }
                    }
                    views.add(iv)
                    val holder = FrameLayout(this)
                    holder.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    if (item.kind == "e") {
                        // the Earth's settings (shape, light, city lights) are one tap away, before the phone's own picker opens
                        holder.addView(Ui.text(this, "⚙️", 20f).apply {
                            background = Ui.card(this@GalleryActivity, Color.argb(190, 12, 18, 28), 18)
                            setPadding(dp(10), dp(6), dp(10), dp(6))
                            contentDescription = "إعدادات الكرة الأرضية"
                            Ui.press(this) {
                                Fx.chooseLive(this@GalleryActivity, "earth")
                                startActivity(Intent(this@GalleryActivity, PreviewActivity::class.java))
                            }
                        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                            setMargins(dp(8), dp(8), dp(8), dp(8))
                        })
                    }
                    cell.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cellH))
                    cell.addView(Ui.text(this, item.name, 14f).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(6), 0, 0)
                    })
                }
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                if (k == 0) lp.marginEnd = gap
                row.addView(cell, lp)
            }
            box.addView(row, lp(12))
            i += 2
        }
        val g = gen
        Thread {
            val tw = 260
            val th = (tw * ratio).toInt()
            items.forEachIndexed { idx, it ->
                if (g != gen) return@Thread
                val bmp: Bitmap? = try {
                    when (it.kind) {
                        "s" -> Scenes.render(it.key, tw, th, this)
                        "f" -> farmThumb(tw, th)
                        "e" -> earthThumb(tw, th)
                        else -> Scenes.loadAsset(this, it.key, tw)
                    }
                } catch (e: Throwable) { null }
                if (bmp != null) runOnUiThread { if (g == gen) views[idx].setImageBitmap(bmp) }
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

    /** The Earth as it looks right now (day and night line included), whole globe. */
    private fun earthThumb(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val e = EarthScene()
        try {
            e.sync(this, true)
            e.setLocked(true, false)
            e.setWeather("clear", 0.5f, 0.2f)
            e.tick()
            e.draw(Canvas(b), w, h)
        } finally {
            e.release()
        }
        return b
    }

    private fun choose(it: Item) {
        if (it.kind == "f" || it.kind == "e") {
            val which = if (it.kind == "e") "earth" else "farm"
            Fx.chooseLive(this, which)
            Toast.makeText(this, "تم اختيار: " + it.name, Toast.LENGTH_LONG).show()
            setResult(RESULT_OK, Intent().putExtra(which, true))
            finish()
            return
        }
        Toast.makeText(this, "جارٍ التطبيق...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val dm = resources.displayMetrics
                val bmp = if (it.kind == "s") Scenes.render(it.key, dm.widthPixels, dm.heightPixels, this)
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
