package com.example.weatherwall

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast

/**
 * Receives a picture shared from another app (Pinterest, Gallery, a browser...) through the share menu
 * and makes it the base wallpaper picture, then opens the preview.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        if (uri == null) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
            val msg = if (text.contains("pin", true))
                "Pinterest أرسل رابطاً فقط، مو الصورة. نزّل الصورة منه (⋮ ← تنزيل الصورة) ثم شاركها من المعرض أو اخترها من الإعدادات."
            else "ما وصلت صورة. شارك صورة (مو رابط)."
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        Toast.makeText(this, "جارٍ اعتماد الصورة...", Toast.LENGTH_SHORT).show()
        Thread {
            val ok = try { Core.saveBase(this, uri); true } catch (e: Throwable) { false }
            runOnUiThread {
                if (ok) {
                    Toast.makeText(this, "تم اعتماد الصورة كخلفية.", Toast.LENGTH_LONG).show()
                    startActivity(Intent(this, PreviewActivity::class.java))
                } else {
                    Toast.makeText(this, "تعذّر فتح الصورة.", Toast.LENGTH_LONG).show()
                }
                finish()
            }
        }.start()
    }
}
