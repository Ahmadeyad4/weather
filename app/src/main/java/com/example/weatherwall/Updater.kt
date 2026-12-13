package com.example.weatherwall

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Checks GitHub Releases for a newer APK, downloads it and hands it to the system installer. */
object Updater {
    private const val REPO = "Ahmadeyad4/weather"

    class Info(val code: Int, val url: String)

    @Suppress("DEPRECATION")
    fun currentCode(c: Context): Int = c.packageManager.getPackageInfo(c.packageName, 0).versionCode

    private fun open(u: String): HttpURLConnection {
        val con = URL(u).openConnection() as HttpURLConnection
        con.connectTimeout = 15000
        con.readTimeout = 30000
        con.setRequestProperty("Accept", "application/vnd.github+json")
        return con
    }

    /** Returns the latest release if it is newer than the installed version, otherwise null. */
    fun check(c: Context): Info? {
        val txt = open("https://api.github.com/repos/$REPO/releases/latest")
            .inputStream.bufferedReader().use { it.readText() }
        val j = JSONObject(txt)
        val code = j.getString("tag_name").removePrefix("v").toInt()
        if (code <= currentCode(c)) return null
        val assets = j.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.getString("name").endsWith(".apk")) return Info(code, a.getString("browser_download_url"))
        }
        return null
    }

    fun download(c: Context, info: Info): File {
        val dir = File(c.cacheDir, "updates").apply { mkdirs() }
        val f = File(dir, "update.apk")
        open(info.url).inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return f
    }

    /** Must be called on the UI thread. */
    fun install(c: Context, f: File) {
        if (!c.packageManager.canRequestPackageInstalls()) {
            c.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        val uri = FileProvider.getUriForFile(c, c.packageName + ".fp", f)
        c.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
