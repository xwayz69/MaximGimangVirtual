package com.onebitmonochrome.blacksbbox.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/** One entry of catalog/mods.json on GitHub. */
data class ModInfo(
    val name: String,
    val pkg: String,
    val arch: String,
    val target: String,
    val publisher: String,
    val published: String,
    val price: String,
    val icon: String,
    val features: List<String>,
    val description: String,
    val screenshots: List<String>,
    val modUrl: String = ""
)

/**
 * Mod list + descriptions are hosted on GitHub so they can be edited without a new APK:
 * https://github.com/xwayz69/MaximGimangVirtual/blob/main/catalog/mods.json
 */
object ModCatalog {
    const val CATALOG_URL =
        "https://raw.githubusercontent.com/xwayz69/MaximGimangVirtual/main/catalog/mods.json"
    private const val CACHE_FILE = "mods_catalog.json"

    @Volatile private var mods: List<ModInfo>? = null
    @Volatile var section: String = "MAXIM MODS"; private set

    private val FALLBACK = listOf(
        "Hero Strike" to "com.wolffun.herostrike",
        "Craft of Survival" to "com.action.survival.craft.rpg",
        "Mech Arena" to "com.plarium.mechlegion",
        "Gridpunk" to "com.NeverGames.Gridpunk",
        "LuvPlace" to "com.hayagames.luvplace",
        "Legend of Neverland" to "com.gameark.ggplay.lonsea",
        "Free Fire MAX" to "com.dts.freefiremax",
        "Oxide Survival Island" to "com.catsbit.survival"
    ).map { (n, p) ->
        ModInfo(n, p, "Arm64", "All", "Maxim Mods", "", "Free", "", emptyList(), "", emptyList())
    }

    fun cached(): List<ModInfo> = mods ?: FALLBACK

    fun find(pkg: String): ModInfo? = cached().firstOrNull { it.pkg == pkg }

    /** Blocking: call from a background thread. Uses network, then disk cache, then fallback. */
    fun load(ctx: Context, forceRefresh: Boolean = false): List<ModInfo> {
        mods?.let { if (!forceRefresh) return it }
        val cacheFile = File(ctx.filesDir, CACHE_FILE)
        val json = try {
            val text = httpGetText("$CATALOG_URL?t=${System.currentTimeMillis() / 60000}")
            cacheFile.writeText(text)
            text
        } catch (_: Throwable) {
            if (cacheFile.exists()) cacheFile.readText() else null
        }
        val parsed = json?.let { runCatching { parse(it) }.getOrNull() }
        val result = if (parsed.isNullOrEmpty()) FALLBACK else parsed
        mods = result
        return result
    }

    private fun parse(text: String): List<ModInfo> {
        val root = JSONObject(text)
        section = root.optString("section", "MAXIM MODS")
        val arr = root.getJSONArray("mods")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ModInfo(
                name = o.optString("name"),
                pkg = o.optString("package"),
                arch = o.optString("arch", "Arm64"),
                target = o.optString("target", "All"),
                publisher = o.optString("publisher", "Maxim Mods"),
                published = o.optString("published", ""),
                price = o.optString("price", "Free"),
                icon = o.optString("icon", ""),
                features = o.optJSONArray("features").toStrings(),
                description = o.optString("description", ""),
                screenshots = o.optJSONArray("screenshots").toStrings(),
                modUrl = o.optString("mod_url", "")
            )
        }.filter { it.pkg.isNotBlank() }
    }

    private fun JSONArray?.toStrings(): List<String> =
        if (this == null) emptyList() else (0 until length()).map { optString(it) }.filter { it.isNotBlank() }

    private fun httpGetText(url: String): String {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000
            setRequestProperty("User-Agent", "MaximVirtual")
        }
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    // ---------- tiny image loader (no extra deps) ----------
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private val mem = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun loadImage(ctx: Context, url: String, into: ImageView, maxPx: Int = 1080) {
        if (url.isBlank()) return
        into.tag = url
        mem.get(url)?.let { into.setImageBitmap(it); return }
        val dir = File(ctx.cacheDir, "img").apply { mkdirs() }
        val f = File(dir, md5(url))
        pool.execute {
            try {
                if (!f.exists()) {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout = 10_000; c.readTimeout = 20_000
                    c.inputStream.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                    c.disconnect()
                }
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, opts)
                var sample = 1
                while (opts.outWidth / sample > maxPx || opts.outHeight / sample > maxPx) sample *= 2
                val bmp = BitmapFactory.decodeFile(f.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@execute
                mem.put(url, bmp)
                main.post { if (into.tag == url) into.setImageBitmap(bmp) }
            } catch (_: Throwable) { f.delete() }
        }
    }

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
