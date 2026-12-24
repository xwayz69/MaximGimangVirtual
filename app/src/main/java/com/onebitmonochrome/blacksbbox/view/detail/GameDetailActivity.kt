package com.onebitmonochrome.blacksbbox.view.detail

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.onebitmonochrome.blacksbbox.data.ModAssetHelper
import com.onebitmonochrome.blacksbbox.data.ModCatalog
import com.onebitmonochrome.blacksbbox.data.ModInfo
import top.niunaijun.blackbox.BlackBoxCore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Aadil-style game detail page: header, info card, INSTALL THE MOD / LAUNCH NOW, Manage, details, screenshots. */
class GameDetailActivity : AppCompatActivity() {

    private val BG = "#0B0F19"
    private val SURFACE = "#141A29"
    private val ACCENT = "#A8C7FA"
    private val ON_ACCENT = "#0A2350"
    private val TEXT2 = "#AEB4C2"
    private val DIVIDER = "#262D3D"

    private lateinit var pkg: String
    private var userId = 0
    private lateinit var mod: ModInfo

    private lateinit var mainBtn: TextView
    private lateinit var installNoteTv: TextView
    private lateinit var manageCard: View
    private var busy = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun c(h: String) = Color.parseColor(h)
    private fun round(fill: String, r: Int, stroke: String? = null) = GradientDrawable().apply {
        setColor(c(fill)); cornerRadius = dp(r).toFloat()
        if (stroke != null) setStroke(dp(1), c(stroke))
    }
    private fun tv(s: String, sp: Float, color: String = "#FFFFFF", bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = sp; setTextColor(c(color))
        typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.BOLD) else Typeface.DEFAULT
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = c(BG)
        window.navigationBarColor = c(BG)
        pkg = intent.getStringExtra(EXTRA_PKG) ?: run { finish(); return }
        userId = intent.getIntExtra(EXTRA_USER, 0)
        mod = ModCatalog.find(pkg) ?: ModInfo(
            intent.getStringExtra(EXTRA_NAME) ?: pkg, pkg, "Arm64", "All", "Maxim Mods",
            "", "Free", "", emptyList(), "", emptyList()
        )
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        if (::mainBtn.isInitialized) refreshState()
    }

    // ---------- state ----------
    private fun hostInfo() = try { packageManager.getApplicationInfo(pkg, 0) } catch (_: Exception) { null }
    private fun inVirtual() = try { BlackBoxCore.get().isInstalled(pkg, userId) } catch (_: Exception) { false }

    private fun refreshState() {
        if (busy) return
        Thread {
            val inV = inVirtual()
            runOnUiThread {
                mainBtn.text = if (inV) "LAUNCH NOW" else "INSTALL THE MOD"
                installNoteTv.visibility = if (inV) View.GONE else View.VISIBLE
                manageCard.visibility = if (inV) View.VISIBLE else View.GONE
            }
        }.start()
    }

    // ---------- UI ----------
    private fun buildUi(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(c(BG)) }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(8), dp(4))
        }
        bar.addView(tv("←", 24f).apply { setPadding(dp(12), 0, dp(12), 0); setOnClickListener { finish() } })
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(tv("⋮", 22f).apply {
            setPadding(dp(14), 0, dp(10), 0)
            setOnClickListener { v -> showMenu(v) }
        })
        root.addView(bar)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(28))
        }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Header
        val host = hostInfo()
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val icon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = round(SURFACE, 18)
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            host?.let { setImageDrawable(it.loadIcon(packageManager)) }
        }
        if (mod.icon.isNotBlank()) ModCatalog.loadImage(this, mod.icon, icon, 256)
        head.addView(icon, LinearLayout.LayoutParams(dp(80), dp(80)).apply { rightMargin = dp(14) })
        val hInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        hInfo.addView(tv(mod.name, 22f, bold = true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        hInfo.addView(tv("$pkg (${mod.arch})", 13f, TEXT2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        hInfo.addView(tv(mod.price, 11f, "#B6F2C2", bold = true).apply {
            background = round("#1E5B2E", 4)
            setPadding(dp(6), dp(1), dp(6), dp(1))
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        head.addView(hInfo, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })

        // Info card
        val published = mod.published.ifBlank {
            try {
                SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    .format(Date(packageManager.getPackageInfo(pkg, 0).lastUpdateTime))
            } catch (_: Exception) { "-" }
        }
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = round(SURFACE, 14)
            setPadding(dp(8), dp(16), dp(8), dp(16))
        }
        fun stat(glyph: String, value: String, label: String) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            addView(tv(glyph, 16f, TEXT2).apply { gravity = Gravity.CENTER })
            addView(tv(value, 14f, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0); maxLines = 1 })
            addView(tv(label, 12f, TEXT2).apply { gravity = Gravity.CENTER })
        }
        info.addView(stat("▣", mod.target, "Target"), LinearLayout.LayoutParams(0, -2, 1f))
        info.addView(stat("\uD83D\uDC64", mod.publisher, "Publisher"), LinearLayout.LayoutParams(0, -2, 1f))
        info.addView(stat("\uD83D\uDD52", published, "Published"), LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(info, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })

        // Main button
        mainBtn = tv(if (inVirtual()) "LAUNCH NOW" else "INSTALL THE MOD", 15f, ON_ACCENT).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.06f
            background = round(ACCENT, 26)
            setPadding(0, dp(15), 0, dp(15))
            setOnClickListener { onMainClick() }
        }
        body.addView(mainBtn, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        installNoteTv = tv("Copy data & OBB from device (not use internet)", 12f, TEXT2).apply {
            gravity = Gravity.CENTER
            visibility = if (inVirtual()) View.GONE else View.VISIBLE
        }
        body.addView(installNoteTv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Manage
        val manage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(SURFACE, 14)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        manage.addView(tv("Manage", 15f, bold = true).apply { setPadding(dp(2), 0, 0, dp(8)) })
        val mRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun mBtn(label: String, onClick: () -> Unit) = tv(label, 13f).apply {
            gravity = Gravity.CENTER
            background = round(BG, 6, "#3A4152")
            setPadding(0, dp(9), 0, dp(9))
            setOnClickListener { onClick() }
        }
        mRow.addView(mBtn("Uninstall") { confirmUninstall() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        mRow.addView(mBtn("Reinstall") { reinstall() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        mRow.addView(mBtn("Clear data") { clearData() }, LinearLayout.LayoutParams(0, -2, 1f))
        manage.addView(mRow)
        manageCard = manage
        manage.visibility = if (inVirtual()) View.VISIBLE else View.GONE
        body.addView(manage, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })

        // More details
        val desc = mod.description.ifBlank { "No description yet." }
        val descTv = tv(desc, 15f, "#D5DAE3").apply { maxLines = 6; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f) }
        val mdHead = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        mdHead.addView(tv("More Details", 20f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        val arrow = tv("→", 18f, BG, bold = true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c("#E6E8EC")) }
        }
        mdHead.addView(arrow, LinearLayout.LayoutParams(dp(36), dp(36)))
        val toggle = View.OnClickListener {
            val expanded = descTv.maxLines == Int.MAX_VALUE
            descTv.maxLines = if (expanded) 6 else Int.MAX_VALUE
            arrow.text = if (expanded) "→" else "↓"
        }
        mdHead.setOnClickListener(toggle); descTv.setOnClickListener(toggle)
        body.addView(mdHead, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        body.addView(descTv)

        // Features
        if (mod.features.isNotEmpty()) {
            body.addView(divider())
            body.addView(tv("Mod Features", 20f, bold = true), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            mod.features.forEach { f ->
                body.addView(tv("•  $f", 14f, "#D5DAE3").apply { setPadding(dp(2), dp(3), 0, dp(3)) })
            }
        }

        // Screenshots
        if (mod.screenshots.isNotEmpty()) {
            body.addView(divider())
            body.addView(tv("Screenshots", 20f, bold = true))
            body.addView(tv("The screenshots may depict the mod in an earlier version, but the mod you're downloading is the latest.",
                12f, TEXT2).apply { setPadding(0, dp(2), 0, dp(10)) })
            val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
            val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            hs.addView(strip)
            mod.screenshots.forEach { url ->
                val iv = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = round(SURFACE, 8)
                    clipToOutline = true
                    outlineProvider = ViewOutlineProvider.BACKGROUND
                    setOnClickListener { openUrl(url) }
                }
                strip.addView(iv, LinearLayout.LayoutParams(dp(110), dp(200)).apply { rightMargin = dp(8) })
                ModCatalog.loadImage(this, url, iv, 720)
            }
            body.addView(hs)
        }
        return root
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(c(DIVIDER))
        layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(18); bottomMargin = dp(18) }
    }

    // ---------- actions ----------
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun onMainClick() {
        if (busy) return
        if (inVirtual()) {
            com.onebitmonochrome.blacksbbox.view.main.SimpleTabsHelper.launchGameWithGmsCheck(this, pkg, userId)
            return
        }
        if (hostInfo() == null) {
            AlertDialog.Builder(this)
                .setTitle("Game not found")
                .setMessage("${mod.name} belum terpasang di HP. Install dulu dari Play Store, lalu kembali dan tekan INSTALL THE MOD.")
                .setPositiveButton("Open Play Store") { _, _ -> openPlayStore() }
                .setNegativeButton("Cancel", null).show()
            return
        }
        installIntoVirtual()
    }

    private fun installIntoVirtual(after: (() -> Unit)? = null) {
        busy = true
        mainBtn.text = "INSTALLING GAME..."
        mainBtn.alpha = 0.7f
        Thread {
            val res = try { BlackBoxCore.get().installPackageAsUser(pkg, userId) } catch (t: Throwable) { null }
            var copyRes: ModAssetHelper.CopyResult? = null
            if (res?.success == true) {
                runOnUiThread { mainBtn.text = "DOWNLOADING MOD & DATA..." }
                copyRes = try { ModAssetHelper.prepareGameDataAndMods(this, pkg, userId) } catch (_: Throwable) { null }
            }
            runOnUiThread {
                busy = false
                mainBtn.alpha = 1f
                if (res?.success == true) {
                    val parts = mutableListOf<String>()
                    if (copyRes != null && copyRes.modSos > 0) parts.add("Mod: ${copyRes.modSos}")
                    if (copyRes != null && copyRes.obbFiles > 0) parts.add("OBB: ${copyRes.obbFiles}")
                    if (copyRes != null && copyRes.dataFiles > 0) parts.add("Data: ${copyRes.dataFiles}")
                    val extra = if (parts.isNotEmpty()) " (${parts.joinToString(", ")})" else ""
                    toast("${mod.name} installed$extra")
                } else {
                    toast("Install failed: ${res?.msg ?: "unknown error"}")
                }
                refreshState()
                after?.invoke()
            }
        }.start()
    }

    private fun confirmUninstall() {
        AlertDialog.Builder(this)
            .setTitle("Uninstall ${mod.name}?")
            .setMessage("The game and its data will be removed from Slot $userId.")
            .setPositiveButton("Uninstall") { _, _ ->
                Thread {
                    BlackBoxCore.get().uninstallPackageAsUser(pkg, userId)
                    runOnUiThread { toast("Uninstalled"); refreshState() }
                }.start()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun reinstall() {
        if (hostInfo() == null) { toast("Game not installed on device"); return }
        busy = true
        mainBtn.text = "REINSTALLING..."
        Thread {
            try { BlackBoxCore.get().stopPackage(pkg, userId) } catch (_: Exception) {}
            runOnUiThread { busy = false; installIntoVirtual() }
        }.start()
    }

    private fun clearData() {
        AlertDialog.Builder(this)
            .setTitle("Clear data?")
            .setMessage("All game data in Slot $userId will be deleted.")
            .setPositiveButton("Clear") { _, _ ->
                Thread {
                    try { BlackBoxCore.get().stopPackage(pkg, userId) } catch (_: Exception) {}
                    BlackBoxCore.get().clearPackage(pkg, userId)
                    runOnUiThread { toast("Data cleared") }
                }.start()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "Open in Play Store")
        pm.menu.add(0, 2, 1, "Force stop")
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> openPlayStore()
                2 -> Thread { BlackBoxCore.get().stopPackage(pkg, userId); runOnUiThread { toast("Stopped") } }.start()
            }
            true
        }
        pm.show()
    }

    private fun openPlayStore() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
        } catch (_: Exception) {
            openUrl("https://play.google.com/store/apps/details?id=$pkg")
        }
    }

    private fun openUrl(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {}
    }

    companion object {
        private const val EXTRA_PKG = "pkg"
        private const val EXTRA_USER = "user"
        private const val EXTRA_NAME = "name"

        fun start(ctx: Context, pkg: String, userId: Int, name: String? = null) {
            ctx.startActivity(Intent(ctx, GameDetailActivity::class.java)
                .putExtra(EXTRA_PKG, pkg).putExtra(EXTRA_USER, userId).putExtra(EXTRA_NAME, name))
        }
    }
}
