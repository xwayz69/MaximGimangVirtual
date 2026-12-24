package com.onebitmonochrome.blacksbbox.view.gms

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.ViewModelProvider
import com.afollestad.materialdialogs.MaterialDialog
import com.onebitmonochrome.blacksbbox.R
import com.onebitmonochrome.blacksbbox.bean.GmsBean
import com.onebitmonochrome.blacksbbox.data.GmsRepository
import com.onebitmonochrome.blacksbbox.util.InjectionUtil
import com.onebitmonochrome.blacksbbox.util.toast
import com.onebitmonochrome.blacksbbox.view.base.LoadingActivity
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.fake.frameworks.BAccountManager


/** Aadil-style "Manage Google Services" screen (built programmatically). */
class GmsManagerActivity : LoadingActivity() {

    private lateinit var viewModel: GmsViewModel
    private lateinit var listLayout: LinearLayout
    private var items: List<GmsBean> = emptyList()
    private var progressDialog: AlertDialog? = null
    private var progressText: TextView? = null
    private var progressBar: ProgressBar? = null

    private val BG = "#0B0F19"
    private val SURFACE = "#141A29"
    private val ACCENT = "#A8C7FA"
    private val ON_ACCENT = "#0A2350"
    private val TEXT2 = "#AEB4C2"
    private val DEV_SLOT_ID = 1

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
        window.statusBarColor = c(BG)
        window.navigationBarColor = c(BG)
        setContentView(buildUi())
        initViewModel()
    }

    override fun onResume() {
        super.onResume()
        if (::viewModel.isInitialized) {
            refresh()
        }
        val crashFile = java.io.File(BlackBoxCore.getContext().filesDir, "last_guest_crash.txt")
        val traceFile = java.io.File(BlackBoxCore.getContext().filesDir, "guest_trace.txt")
        if (traceFile.exists()) traceFile.delete()
        if (!crashFile.exists()) return
        val crashText = try { crashFile.readText() } catch (_: Throwable) { "" }
        crashFile.delete()

        Thread {
            val log = try {
                val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "threadtime"))
                val lines = p.inputStream.bufferedReader().readLines()
                p.destroy()
                saveFullLog(lines.joinToString("\n"))
                crashText.ifBlank {
                    lines.filter {
                        !it.contains("\tat ") && (
                            it.contains("FATAL", true) || it.contains("Caused by", true) ||
                            it.contains("IllegalStateException", true) || it.contains("AppInstrumentation", true) ||
                            it.contains("SIGSEGV", true) || it.contains("SIGABRT", true)
                        )
                    }.takeLast(25).joinToString("\n")
                }
            } catch (t: Throwable) {
                crashText.ifBlank { "logcat err: ${t.message}" }
            }
            if (log.isNotBlank()) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        AlertDialog.Builder(this)
                            .setTitle("microG Logcat")
                            .setMessage(log.take(2500))
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            }
        }.start()
    }

    /** Saves the unfiltered log (all processes of this app) to the Download folder. */
    private fun saveFullLog(text: String) {
        val name = "microg_log_${System.currentTimeMillis()}.txt"
        val saved = try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                }
                val uri = contentResolver.insert(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
                )!!
                contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
                "Download/$name"
            } else {
                val file = java.io.File(getExternalFilesDir(null), name)
                file.writeText(text)
                file.absolutePath
            }
        } catch (t: Throwable) {
            "gagal: ${t.message}"
        }
        runOnUiThread { toast("Log: $saved") }
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c(BG))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(14), dp(16), dp(10))
        }
        bar.addView(tv("←", 24f).apply {
            setPadding(dp(12), 0, dp(16), 0)
            setOnClickListener { finish() }
        })
        bar.addView(tv("Manage Google Services", 20f, bold = true),
            LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(tv("Save Log", 13f, ACCENT, bold = true).apply {
            background = round(SURFACE, 10, "#4A5163")
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { dumpLogNow() }
        })
        root.addView(bar)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(4), dp(14), dp(24))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        content.addView(tv(
            "Each slot is a separate space with its own Google account. Add Google services to a slot, then sign in with your Google account. Games use the slot marked 'Used by Mods'. Developer slots are only used in Developer mode.",
            13f, TEXT2
        ).apply {
            background = round(SURFACE, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        listLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(listLayout)

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottom.addView(filledBtn("New account slot") { newSlot() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        bottom.addView(outlineBtn("Refresh") { refresh() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        content.addView(bottom, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        return root
    }

    private fun filledBtn(label: String, onClick: () -> Unit) = tv(label, 14f, ON_ACCENT).apply {
        gravity = Gravity.CENTER
        background = round(ACCENT, 14)
        setPadding(0, dp(12), 0, dp(12))
        setOnClickListener { onClick() }
    }

    private fun outlineBtn(label: String, onClick: () -> Unit) = tv(label, 14f).apply {
        gravity = Gravity.CENTER
        background = round(BG, 14, "#4A5163")
        setPadding(0, dp(12), 0, dp(12))
        setOnClickListener { onClick() }
    }

    private fun sectionLabel(s: String) = tv(s, 12f, TEXT2, bold = true).apply {
        letterSpacing = 0.05f
        setPadding(dp(4), dp(14), 0, dp(8))
    }

    private fun badge(s: String, bg: String, fg: String) = tv(s, 10f, fg, bold = true).apply {
        letterSpacing = 0.05f
        background = round(bg, 12)
        setPadding(dp(10), dp(3), dp(10), dp(3))
    }

    private fun slotCard(bean: GmsBean): View {
        val isDev = bean.userID == DEV_SLOT_ID
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(SURFACE, 16)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(tv(if (isDev) "</>" else "▯", 15f, ACCENT).apply {
            gravity = Gravity.CENTER
            background = round("#16336B", 10)
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(12) })
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val name = when (bean.userID) {
            0 -> "Default"
            DEV_SLOT_ID -> "Developer 1"
            else -> bean.userName.ifBlank { "Slot ${bean.userID}" }
        }
        info.addView(tv(name, 16f, bold = true))
        info.addView(tv("Slot ${bean.userID}", 12f, TEXT2))
        head.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        when {
            bean.userID == 0 -> head.addView(badge("USED BY MODS", "#1E5B2E", "#B6F2C2"))
            isDev -> head.addView(badge("DEVELOPER MODE", "#1E5B2E", "#B6F2C2"))
        }
        card.addView(head)

        val accName = if (bean.isInstalledGms) {
            try {
                BAccountManager.get().getAccountsForUser("com.google", bean.userID)?.firstOrNull()?.name
            } catch (_: Throwable) { null }
        } else null
        card.addView(tv(
            when {
                !bean.isInstalledGms -> "Google services are not added to this slot yet"
                !accName.isNullOrBlank() -> "Signed in: $accName"
                else -> "Google services added, no Google account yet"
            },
            13f, TEXT2
        ).apply { setPadding(0, dp(10), 0, dp(10)) })

        if (bean.isInstalledGms) {
            card.addView(filledBtn("Add account") { openAddGoogleAccount(bean.userID) },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(outlineBtn("Restart services") { restartServices(bean.userID) },
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5) })
            row.addView(outlineBtn("Clean reinstall") { confirmCleanReinstall(bean.userID) },
                LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(5) })
            card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            card.addView(tv("Remove Google services", 14f, "#EF4444").apply {
                gravity = Gravity.CENTER
                background = round(BG, 14, "#EF4444")
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { confirmUninstall(bean.userID) }
            }, LinearLayout.LayoutParams(-1, -2))
        } else {
            card.addView(filledBtn("Add Google services") { confirmInstall(bean.userID) },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            if (isDev) {
                card.addView(outlineBtn("Add Host GMS (Experimental)") { confirmInstallHostGms(bean.userID) },
                    LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            }
            card.addView(outlineBtn("Restart services") { restartServices(bean.userID) },
                LinearLayout.LayoutParams(-1, -2))
        }

        val wrap = FrameLayout(this)
        wrap.addView(card, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        return wrap
    }

    private fun render() {
        listLayout.removeAllViews()
        val normal = items.filter { it.userID != DEV_SLOT_ID }
        val dev = items.filter { it.userID == DEV_SLOT_ID }
        listLayout.addView(sectionLabel("NORMAL SLOTS"))
        normal.forEach { listLayout.addView(slotCard(it)) }
        if (dev.isNotEmpty()) {
            listLayout.addView(sectionLabel("DEVELOPER SLOTS"))
            dev.forEach { listLayout.addView(slotCard(it)) }
        }
    }

    private fun initViewModel() {
        viewModel = ViewModelProvider(this, InjectionUtil.getGmsFactory())[GmsViewModel::class.java]
        showLoading()
        viewModel.mInstalledLiveData.observe(this) {
            hideLoading()
            items = it.sortedBy { b -> b.userID }
            render()
        }
        viewModel.mProgressLiveData.observe(this) { (msg, pct) ->
            progressText?.text = msg
            progressBar?.progress = pct
        }
        viewModel.mUpdateInstalledLiveData.observe(this) { result ->
            if (result == null) return@observe
            hideLoading()
            dismissProgressDialog()
            items.firstOrNull { it.userID == result.userID }?.let {
                it.isInstalledGms = result.isInstalledGms
                it.hasGmsTraces = result.hasGmsTraces
            }
            render()
            if (result.success) toast(result.msg)
            else MaterialDialog(this).show {
                title(R.string.gms_manager)
                message(text = result.msg)
                positiveButton(R.string.done)
            }
        }
        refresh()
    }

    private fun refresh() {
        Thread {
            try {
                val core = BlackBoxCore.get()
                if (core.users.none { it.id == 0 }) core.createUser(0)
                if (core.users.none { it.id == DEV_SLOT_ID }) core.createUser(DEV_SLOT_ID)
            } catch (_: Exception) {}
            runOnUiThread { viewModel.getInstalledUser() }
        }.start()
    }

    private fun newSlot() {
        Thread {
            try {
                val core = BlackBoxCore.get()
                val next = (core.users.maxOfOrNull { it.id } ?: 0) + 1
                core.createUser(next)
            } catch (_: Exception) {}
            runOnUiThread { refresh() }
        }.start()
    }

    private fun openAddGoogleAccount(userID: Int) {
        val crashFile = java.io.File(BlackBoxCore.getContext().filesDir, "last_guest_crash.txt")
        if (crashFile.exists()) crashFile.delete()
        val traceFile = java.io.File(BlackBoxCore.getContext().filesDir, "guest_trace.txt")
        if (traceFile.exists()) traceFile.delete()
        toast("Opening microG...")
        Thread {
            val bpm = BlackBoxCore.getBPackageManager()
            val bam = BlackBoxCore.getBActivityManager()
            val candidates = mutableListOf(
                Intent().setClassName("com.google.android.gms", "org.microg.gms.auth.login.LoginActivity"),
                Intent().setClassName("com.google.android.gms", "org.microg.gms.ui.SettingsActivity"),
                Intent("android.settings.ADD_ACCOUNT_SETTINGS").setPackage("com.google.android.gms")
            )
            bpm.getLaunchIntentForPackage("com.google.android.gms", userID)?.let { candidates.add(it) }
            bpm.getLaunchIntentForPackage("com.android.vending", userID)?.let { candidates.add(it) }

            var launched = false
            var lastInfo = "none"
            for (intent in candidates) {
                val ri = try { bpm.resolveActivity(intent, 0, null, userID) } catch (_: Throwable) { null }
                if (ri?.activityInfo != null) {
                    intent.setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val code = try { bam.startActivityWithResult(intent, userID) } catch (t: Throwable) { -99 }
                    lastInfo = "${ri.activityInfo.name} code=$code"
                    if (code == 0) {
                        launched = true
                        break
                    }
                }
            }
            if (!launched) {
                runOnUiThread {
                    toast("Failed: $lastInfo")
                }
            }
        }.start()
    }

    private fun confirmCleanReinstall(userID: Int) {
        MaterialDialog(this).show {
            title(text = "Clean reinstall?")
            message(text = "Remove Google services data in Slot $userID and reinstall?")
            positiveButton(R.string.done) {
                showProgressDialog("Downloading Google Services Framework... 0%")
                Thread {
                    try { BlackBoxCore.get().wipeGms(userID) } catch (_: Throwable) {}
                    runOnUiThread { viewModel.installGms(userID) }
                }.start()
            }
            negativeButton(R.string.cancel)
        }
    }

    private fun dumpLogNow() {
        Thread {
            try {
                val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "threadtime"))
                val text = p.inputStream.bufferedReader().readText()
                p.destroy()
                saveFullLog(text)
            } catch (t: Throwable) {
                runOnUiThread { toast("Log err: ${t.message}") }
            }
        }.start()
    }

    private fun restartServices(userID: Int) {
        Thread {
            val core = BlackBoxCore.get()
            try {
                val playGamesPkg = "com.google.android.play.games"
                if (core.isInstalled(playGamesPkg, userID)) {
                    core.uninstallPackageAsUser(playGamesPkg, userID)
                }
            } catch (_: Throwable) {}
            listOf("com.google.android.gms", "com.google.android.gsf", "com.android.vending").forEach {
                try { core.stopPackage(it, userID) } catch (_: Exception) {}
            }
            runOnUiThread { toast("Google services restarted") }
        }.start()
    }

    private fun showProgressDialog(initialMsg: String) {
        dismissProgressDialog()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(SURFACE, 20)
            setPadding(dp(22), dp(22), dp(22), dp(24))
        }
        val titleTv = tv(initialMsg, 15f, bold = true).apply {
            gravity = Gravity.CENTER
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(c(ACCENT))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(c("#3A4152"))
        }
        box.addView(titleTv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
        box.addView(bar, LinearLayout.LayoutParams(-1, dp(8)))
        progressText = titleTv
        progressBar = bar
        progressDialog = AlertDialog.Builder(this)
            .setView(box)
            .setCancelable(false)
            .create().apply {
                window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                show()
            }
    }

    private fun dismissProgressDialog() {
        try { progressDialog?.dismiss() } catch (_: Exception) {}
        progressDialog = null
        progressText = null
        progressBar = null
    }

    private fun confirmInstallHostGms(userID: Int) {
        MaterialDialog(this).show {
            title(text = "Install Host GMS (Experimental)?")
            message(text = "Clone official Google Play Services from this phone into Slot $userID. Slot 0 (microG) will not be affected.")
            positiveButton(R.string.done) {
                showLoading()
                viewModel.installHostGms(userID)
            }
            negativeButton(R.string.cancel)
        }
    }

    private fun confirmInstall(userID: Int) {
        val cached = GmsRepository.hasCachedGms(this)
        if (cached) {
            showProgressDialog("Installing Google services from cache...")
            progressBar?.progress = 100
            viewModel.installGms(userID)
            return
        }
        MaterialDialog(this).show {
            title(R.string.enable_gms)
            message(text = "Download & add microG Google services (≈100 MB) to Slot $userID?")
            positiveButton(R.string.done) {
                showProgressDialog("Downloading (1/3) Google Services Framework... 0%")
                viewModel.installGms(userID)
            }
            negativeButton(R.string.cancel)
        }
    }

    private fun confirmUninstall(userID: Int) {
        MaterialDialog(this).show {
            title(R.string.disable_gms)
            message(R.string.disable_gms_hint)
            positiveButton(R.string.done) {
                showLoading()
                viewModel.uninstallGms(userID)
            }
            negativeButton(R.string.cancel)
        }
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, GmsManagerActivity::class.java))
        }
    }
}
