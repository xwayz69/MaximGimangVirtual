package com.onebitmonochrome.blacksbbox.view.main

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.onebitmonochrome.blacksbbox.R
import com.onebitmonochrome.blacksbbox.data.ModAssetHelper
import com.onebitmonochrome.blacksbbox.data.ModCatalog
import com.onebitmonochrome.blacksbbox.data.ModInfo
import com.onebitmonochrome.blacksbbox.overlay.ModOverlayService
import com.onebitmonochrome.blacksbbox.util.toast
import com.onebitmonochrome.blacksbbox.view.detail.GameDetailActivity
import com.onebitmonochrome.blacksbbox.view.fake.FakeManagerActivity
import com.onebitmonochrome.blacksbbox.view.gms.GmsManagerActivity
import com.onebitmonochrome.blacksbbox.view.list.ListActivity
import com.onebitmonochrome.blacksbbox.view.setting.SettingActivity
import com.onebitmonochrome.blacksbbox.view.spoof.DeviceSpoofingActivity
import top.niunaijun.blackbox.BlackBoxCore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Aadil-Virtual style UI, built programmatically.
 */
object SimpleTabsHelper {
    const val PREF_DEV_MODE = "developer_mode"
    const val PREF_SPACE_ACTIVE = "space_activated"
    const val PREF_USER_EMAIL = "user_email"
    const val PREF_SKIP_LOGIN = "skip_login_prompt"
    const val PREF_DEVICE_HWID = "device_hwid"
    const val DEV_SLOT_ID = 1

    // Palette (sampled from Aadil Virtual)
    const val C_BG = "#0B0F19"
    const val C_SURFACE = "#141A29"
    const val C_SURFACE_2 = "#1B2236"
    const val C_NAV = "#171D2C"
    const val C_ACCENT = "#A8C7FA"
    const val C_ON_ACCENT = "#0A2350"
    const val C_TEXT_2 = "#AEB4C2"
    const val C_LABEL = "#8A90A0"
    const val C_GREEN_BG = "#1E5B2E"
    const val C_GREEN_TX = "#B6F2C2"

    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    // ---------- helpers ----------
    private fun c(hex: String) = Color.parseColor(hex)

    private fun dp(act: MainActivity, v: Int): Int =
        (v * act.resources.displayMetrics.density).toInt()

    private fun roundBg(colorHex: String, radiusDp: Int, act: MainActivity): GradientDrawable =
        GradientDrawable().apply {
            setColor(c(colorHex))
            cornerRadius = dp(act, radiusDp).toFloat()
        }

    private fun strokeBg(fillHex: String, strokeHex: String, radiusDp: Int, act: MainActivity) =
        GradientDrawable().apply {
            setColor(c(fillHex))
            setStroke(dp(act, 1), c(strokeHex))
            cornerRadius = dp(act, radiusDp).toFloat()
        }

    private fun tv(
        act: MainActivity, s: String, sizeSp: Float, colorHex: String = "#FFFFFF",
        bold: Boolean = false
    ) = TextView(act).apply {
        text = s
        textSize = sizeSp
        setTextColor(c(colorHex))
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        else typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private fun pillButton(act: MainActivity, label: String, radius: Int = 6, onClick: () -> Unit) =
        TextView(act).apply {
            text = label
            textSize = 12f
            letterSpacing = 0.06f
            setTextColor(c(C_ON_ACCENT))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = roundBg(C_ACCENT, radius, act)
            setPadding(dp(act, 14), dp(act, 6), dp(act, 14), dp(act, 6))
            setOnClickListener { onClick() }
        }

    private var devRefreshCallback: (() -> Unit)? = null

    fun refreshDevTab() {
        devRefreshCallback?.invoke()
    }

    private fun avatar(act: MainActivity, letter: String, sizeDp: Int, textSp: Float) =
        TextView(act).apply {
            text = letter
            textSize = textSp
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c("#4A5866"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(act, sizeDp), dp(act, sizeDp))
        }

    private fun iconView(act: MainActivity, d: Drawable?, sizeDp: Int): View {
        val frame = FrameLayout(act).apply {
            background = roundBg(C_SURFACE_2, 12, act)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        val iv = ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (d != null) setImageDrawable(d)
        }
        frame.addView(iv, FrameLayout.LayoutParams(-1, -1))
        frame.layoutParams = LinearLayout.LayoutParams(dp(act, sizeDp), dp(act, sizeDp))
        return frame
    }

    private fun goTab(act: MainActivity, id: Int) {
        act.findViewById<BottomNavigationView>(R.id.bottom_nav)?.selectedItemId = id
    }

    private fun launchApkWithOverlay(ctx: android.content.Context, pkg: String, userId: Int) {
        val core = BlackBoxCore.get()
        val modInfo = ModCatalog.find(pkg)
        if (modInfo != null) {
            val canOverlay = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M ||
                android.provider.Settings.canDrawOverlays(ctx)
            if (!canOverlay) {
                androidx.appcompat.app.AlertDialog.Builder(ctx)
                    .setTitle("Izin Overlay Diperlukan")
                    .setMessage("Aktifkan izin 'Tampilkan di atas aplikasi lain' agar UI Mod Overlay muncul di atas game.")
                    .setPositiveButton("Izinkan Overlay") { _, _ ->
                        try {
                            val i = Intent(
                                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:${ctx.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            ctx.startActivity(i)
                        } catch (_: Throwable) {}
                    }
                    .setNegativeButton("Launch Tanpa Overlay") { _, _ ->
                        core.launchApk(pkg, userId)
                    }
                    .show()
                return
            }

            val startOverlayAndLaunch = {
                try {
                    val svc = Intent(ctx, ModOverlayService::class.java)
                        .putExtra(ModOverlayService.EXTRA_PKG, pkg)
                    androidx.core.content.ContextCompat.startForegroundService(ctx, svc)
                } catch (_: Throwable) {}
                core.launchApk(pkg, userId)
            }

            if (modInfo.modUrl.isNotBlank() && !ModAssetHelper.hasLocalMod(ctx, pkg)) {
                ctx.toast("Downloading ${modInfo.name} mod...")
                Thread {
                    try { ModAssetHelper.extractNativeMods(ctx, pkg) } catch (_: Throwable) {}
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        startOverlayAndLaunch()
                    }
                }.start()
                return
            }
            Thread { try { ModAssetHelper.extractNativeMods(ctx, pkg) } catch (_: Throwable) {} }.start()
            startOverlayAndLaunch()
            return
        }
        core.launchApk(pkg, userId)
    }

    fun launchGameWithGmsCheck(ctx: android.content.Context, pkg: String, userId: Int) {
        val core = BlackBoxCore.get()
        val sp = PreferenceManager.getDefaultSharedPreferences(ctx)
        if (core.isInstallGms(userId) || sp.getBoolean("skip_gms_warn", false)) {
            launchApkWithOverlay(ctx, pkg, userId)
            return
        }
        val d = ctx.resources.displayMetrics.density
        fun dpx(v: Int) = (v * d).toInt()
        fun rbg(fill: String, r: Int, stroke: String? = null) = GradientDrawable().apply {
            setColor(Color.parseColor(fill))
            cornerRadius = dpx(r).toFloat()
            if (stroke != null) setStroke(dpx(1), Color.parseColor(stroke))
        }

        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = rbg(C_SURFACE, 24)
            setPadding(dpx(22), dpx(24), dpx(22), dpx(18))
        }
        box.addView(TextView(ctx).apply {
            text = "⚠"
            textSize = 22f
            setTextColor(Color.parseColor(C_ACCENT))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#16336B"))
                setStroke(dpx(1), Color.parseColor("#3D6FD8"))
            }
        }, LinearLayout.LayoutParams(dpx(56), dpx(56)).apply { bottomMargin = dpx(16) })

        box.addView(TextView(ctx).apply {
            text = "Google login won't work"
            textSize = 19f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpx(10) })

        box.addView(TextView(ctx).apply {
            text = "Google services are not added yet. Google sign-in inside the game won't work without adding Google services and an account. You can set it up now or launch anyway."
            textSize = 13f
            setTextColor(Color.parseColor(C_TEXT_2))
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.15f)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpx(16) })

        val cb = CheckBox(ctx).apply {
            text = "Don't show this again"
            setTextColor(Color.parseColor(C_TEXT_2))
            textSize = 13f
            buttonTintList = ColorStateList.valueOf(Color.parseColor(C_TEXT_2))
        }
        box.addView(cb, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dpx(18) })

        var dlg: androidx.appcompat.app.AlertDialog? = null
        fun saveSkip() {
            if (cb.isChecked) sp.edit().putBoolean("skip_gms_warn", true).apply()
        }

        box.addView(TextView(ctx).apply {
            text = "MANAGE GOOGLE SERVICES"
            textSize = 13f
            letterSpacing = 0.05f
            setTextColor(Color.parseColor(C_ON_ACCENT))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            background = rbg(C_ACCENT, 24)
            setPadding(0, dpx(13), 0, dpx(13))
            setOnClickListener {
                saveSkip(); dlg?.dismiss()
                GmsManagerActivity.start(ctx)
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpx(10) })

        box.addView(TextView(ctx).apply {
            text = "LAUNCH ANYWAY"
            textSize = 13f
            letterSpacing = 0.05f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            background = rbg(C_SURFACE, 24, "#4A5163")
            setPadding(0, dpx(13), 0, dpx(13))
            setOnClickListener {
                saveSkip(); dlg?.dismiss()
                launchApkWithOverlay(ctx, pkg, userId)
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpx(10) })

        box.addView(TextView(ctx).apply {
            text = "CLOSE"
            textSize = 13f
            letterSpacing = 0.05f
            setTextColor(Color.parseColor(C_TEXT_2))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dpx(10), 0, dpx(6))
            setOnClickListener { dlg?.dismiss() }
        }, LinearLayout.LayoutParams(-1, -2))

        dlg = androidx.appcompat.app.AlertDialog.Builder(ctx)
            .setView(box)
            .create().apply {
                window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                show()
            }
    }

    /** Style the bottom navigation like Aadil (icons only, label when selected). */
    fun styleBottomNav(act: MainActivity) {
        val nav = act.findViewById<BottomNavigationView>(R.id.bottom_nav) ?: return
        nav.setBackgroundColor(c(C_NAV))
        nav.labelVisibilityMode = com.google.android.material.navigation.NavigationBarView.LABEL_VISIBILITY_SELECTED
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val tint = ColorStateList(states, intArrayOf(Color.WHITE, c("#8A90A0")))
        nav.itemIconTintList = tint
        nav.itemTextColor = tint
        try {
            nav.isItemActiveIndicatorEnabled = false
        } catch (_: Throwable) {}
        act.window.navigationBarColor = c(C_NAV)
        act.window.statusBarColor = c(C_BG)
    }

    // ---------- prefs ----------
    fun isDevMode(act: MainActivity): Boolean =
        PreferenceManager.getDefaultSharedPreferences(act).getBoolean(PREF_DEV_MODE, false)

    fun isSpaceActivated(act: MainActivity): Boolean =
        PreferenceManager.getDefaultSharedPreferences(act).getBoolean(PREF_SPACE_ACTIVE, false)

    fun getUserEmail(act: MainActivity): String =
        PreferenceManager.getDefaultSharedPreferences(act).getString(PREF_USER_EMAIL, "") ?: ""

    fun setSignedInAccount(act: MainActivity, email: String) {
        PreferenceManager.getDefaultSharedPreferences(act).edit()
            .putString(PREF_USER_EMAIL, email)
            .putBoolean(PREF_SPACE_ACTIVE, true)
            .putBoolean(PREF_SKIP_LOGIN, false)
            .apply()
    }

    fun signOut(act: MainActivity) {
        PreferenceManager.getDefaultSharedPreferences(act).edit()
            .remove(PREF_USER_EMAIL)
            .putBoolean(PREF_SPACE_ACTIVE, false)
            .apply()
    }

    fun getDeviceHwid(act: MainActivity): String {
        val sp = PreferenceManager.getDefaultSharedPreferences(act)
        val cached = sp.getString(PREF_DEVICE_HWID, null)
        if (!cached.isNullOrBlank()) return cached
        val androidId = try {
            android.provider.Settings.Secure.getString(
                act.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID
            ) ?: ""
        } catch (_: Throwable) { "" }
        val seed = listOf(
            androidId,
            android.os.Build.BOARD,
            android.os.Build.BRAND,
            android.os.Build.DEVICE,
            android.os.Build.HARDWARE,
            android.os.Build.MANUFACTURER,
            android.os.Build.MODEL
        ).joinToString("|").ifBlank { java.util.UUID.randomUUID().toString() }
        val hex = java.security.MessageDigest.getInstance("SHA-256")
            .digest(seed.toByteArray())
            .joinToString("") { "%02X".format(it) }
            .take(16)
        val hwid = "MG-${hex.substring(0, 4)}-${hex.substring(4, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}"
        sp.edit().putString(PREF_DEVICE_HWID, hwid).apply()
        return hwid
    }

    private fun displayName(email: String): String {
        val local = email.substringBefore("@").replace(Regex("[._\\d]+"), " ").trim()
        if (local.isBlank()) return email
        return local.split(" ").filter { it.isNotBlank() }
            .joinToString(" ") { it.replaceFirstChar { ch -> ch.uppercase() } }
    }

    private fun initial(email: String) =
        email.firstOrNull()?.lowercase() ?: "?"

    // ---------- Sign-in gate ----------
    fun buildSignInScreen(act: MainActivity, onSignIn: () -> Unit, onNotNow: () -> Unit): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(c(C_BG))
            setPadding(dp(act, 28), dp(act, 28), dp(act, 28), dp(act, 28))
        }
        val logo = ImageView(act).apply {
            setImageResource(R.mipmap.ic_launcher)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            setPadding(dp(act, 6), dp(act, 6), dp(act, 6), dp(act, 6))
        }
        root.addView(logo, LinearLayout.LayoutParams(dp(act, 88), dp(act, 88)).apply { bottomMargin = dp(act, 14) })
        root.addView(tv(act, "Maxim Virtual", 20f, bold = true).apply { gravity = Gravity.CENTER })
        root.addView(tv(act, "Sign in to continue", 16f, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(act, 36), 0, dp(act, 6))
        })
        root.addView(tv(act, "Sign in with Google to launch games, save favorites and sync your account.", 13f, C_TEXT_2).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(act, 20))
        })
        root.addView(pillButton(act, "SIGN IN WITH GOOGLE", 24) { onSignIn() }.apply {
            textSize = 14f
            setPadding(0, dp(act, 12), 0, dp(act, 12))
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 12) })
        root.addView(tv(act, "NOT NOW", 13f, C_TEXT_2).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.06f
            setPadding(dp(act, 16), dp(act, 10), dp(act, 16), dp(act, 10))
            setOnClickListener { onNotNow() }
        })
        return root
    }

    // ---------- Flat game row (Installed + Games) ----------
    private fun gameRow(
        act: MainActivity, name: String, pkg: String, icon: Drawable?, updated: String?,
        btnLabel: String, btnEnabled: Boolean,
        remoteIconUrl: String = "",
        onRowClick: (() -> Unit)? = null,
        onBtn: (TextView) -> Unit,
        onLongPress: (() -> Unit)? = null
    ): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(act, 4), dp(act, 7), dp(act, 4), dp(act, 7))
            if (onRowClick != null) setOnClickListener { onRowClick() }
            if (onLongPress != null) setOnLongClickListener { onLongPress(); true }
        }
        val ivWrap = iconView(act, icon, 58).apply {
            (layoutParams as LinearLayout.LayoutParams).rightMargin = dp(act, 12)
        }
        if (icon == null && remoteIconUrl.isNotBlank()) {
            val iv = (ivWrap as FrameLayout).getChildAt(0) as? ImageView
            if (iv != null) ModCatalog.loadImage(act, remoteIconUrl, iv, 192)
        }
        row.addView(ivWrap)
        val info = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        info.addView(tv(act, name, 16f).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        info.addView(tv(act, "\uD83D\uDCE6 $pkg", 12f, C_TEXT_2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        info.addView(tv(act, "\uD83D\uDD52 ${updated ?: "Not on device"}", 12f, C_TEXT_2).apply { maxLines = 1 })
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

        val btn = pillButton(act, btnLabel) {}
        if (!btnEnabled) {
            btn.background = roundBg(C_SURFACE_2, 6, act)
            btn.setTextColor(c(C_LABEL))
        }
        btn.setOnClickListener { onBtn(btn) }
        row.addView(btn, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(act, 8) })
        return row
    }

    private fun updatedText(act: MainActivity, pkg: String): String? = try {
        val pi = act.packageManager.getPackageInfo(pkg, 0)
        "Updated on " + dateFmt.format(Date(pi.lastUpdateTime))
    } catch (_: Exception) { null }

    private fun listScroll(act: MainActivity, parent: LinearLayout): LinearLayout {
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false }
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        parent.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return list
    }

    private fun installedApps(userId: Int) = try {
        BlackBoxCore.get().getInstalledApplications(0, userId)
            .filter { !it.packageName.startsWith("com.google.") && it.packageName != "com.android.vending" }
    } catch (_: Exception) { emptyList() }

    // ---------- Installed ----------
    fun buildInstalledTab(act: MainActivity, userId: Int): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c(C_BG))
            setPadding(dp(act, 16), dp(act, 20), dp(act, 16), 0)
        }
        val title = tv(act, "Installed", 22f, bold = true)
        root.addView(title, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 12) })
        val list = listScroll(act, root)

        fun refresh() {
            Thread {
                val pm = act.packageManager
                val apps = installedApps(userId)
                val rows = apps.map { ai ->
                    Triple(
                        ai,
                        try { ai.loadLabel(pm).toString() } catch (_: Exception) { ai.packageName },
                        try { ai.loadIcon(pm) } catch (_: Exception) { null }
                    )
                }
                act.runOnUiThread {
                    if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                    title.text = "Installed (${rows.size})"
                    list.removeAllViews()
                    if (rows.isEmpty()) {
                        list.addView(emptyState(act, "\uD83C\uDFAE", "No installed apps",
                            "Install games from the Games tab and they will show up here.",
                            "BROWSE GAMES") { goTab(act, R.id.nav_games) })
                        return@runOnUiThread
                    }
                    for ((ai, label, icon) in rows) {
                        list.addView(gameRow(act, label, ai.packageName, icon,
                            updatedText(act, ai.packageName), "LAUNCH", true,
                            onRowClick = { GameDetailActivity.start(act, ai.packageName, userId, label) },
                            onBtn = { launchGameWithGmsCheck(act, ai.packageName, userId) },
                            onLongPress = { confirmUninstall(act, label, ai.packageName, userId) { refresh() } }
                        ))
                    }
                }
            }.start()
        }
        devRefreshCallback = { refresh() }
        refresh()
        return root
    }

    private fun emptyState(
        act: MainActivity, glyph: String, titleS: String, sub: String,
        btn: String?, onBtn: () -> Unit
    ): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(act, 24), dp(act, 180), dp(act, 24), 0)
        }
        box.addView(tv(act, glyph, 34f).apply { gravity = Gravity.CENTER; alpha = 0.6f })
        box.addView(tv(act, titleS, 16f, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(act, 10), 0, dp(act, 4)) })
        box.addView(tv(act, sub, 13f, C_TEXT_2).apply { gravity = Gravity.CENTER })
        if (btn != null) {
            box.addView(pillButton(act, btn) { onBtn() }.apply {
                setPadding(dp(act, 18), dp(act, 8), dp(act, 18), dp(act, 8))
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(act, 16) })
        }
        return box
    }

    private fun confirmUninstall(act: MainActivity, label: String, pkg: String, userId: Int, after: () -> Unit) {
        android.app.AlertDialog.Builder(act)
            .setTitle("Uninstall $label?")
            .setMessage(pkg)
            .setPositiveButton("Uninstall") { _, _ ->
                Thread {
                    BlackBoxCore.get().uninstallPackageAsUser(pkg, userId)
                    act.runOnUiThread { after() }
                }.start()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- Games ----------
    fun buildGamesTab(act: MainActivity, userId: Int): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c(C_BG))
            setPadding(dp(act, 16), dp(act, 14), dp(act, 16), 0)
        }

        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val searchWrap = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(C_SURFACE, 28, act)
            setPadding(dp(act, 16), 0, dp(act, 16), 0)
        }
        searchWrap.addView(tv(act, "\uD83D\uDD0D", 15f, C_TEXT_2).apply { alpha = 0.8f })
        val searchBox = EditText(act).apply {
            hint = "Search games..."
            setHintTextColor(c(C_LABEL))
            setTextColor(Color.WHITE)
            textSize = 15f
            background = null
            isSingleLine = true
            setPadding(dp(act, 10), dp(act, 13), 0, dp(act, 13))
        }
        searchWrap.addView(searchBox, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(searchWrap, LinearLayout.LayoutParams(0, -2, 1f))

        val email = getUserEmail(act)
        val av = if (email.isNotBlank() && isSpaceActivated(act))
            avatar(act, initial(email), 42, 18f)
        else avatar(act, "\uD83D\uDC64", 42, 16f)
        av.setOnClickListener { goTab(act, R.id.nav_more) }
        top.addView(av, LinearLayout.LayoutParams(dp(act, 42), dp(act, 42)).apply { leftMargin = dp(act, 10) })
        root.addView(top, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 18) })

        val sectionTv = tv(act, ModCatalog.section, 12f, C_LABEL, bold = true).apply {
            letterSpacing = 0.06f
        }
        root.addView(sectionTv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 6); leftMargin = dp(act, 4) })

        val list = listScroll(act, root)

        fun populate(query: String) {
            Thread {
                val pm = act.packageManager
                val core = BlackBoxCore.get()
                val catalog = ModCatalog.load(act)
                val secName = ModCatalog.section
                val rows = catalog.filter {
                    query.isBlank() || it.name.contains(query, true) || it.pkg.contains(query, true)
                }.map { mod ->
                    val host = try { pm.getApplicationInfo(mod.pkg, 0) } catch (_: Exception) { null }
                    val inVirt = try { core.isInstalled(mod.pkg, userId) } catch (_: Exception) { false }
                    val icon = try { host?.loadIcon(pm) } catch (_: Exception) { null }
                    arrayOf<Any?>(mod, host != null, inVirt, icon, updatedText(act, mod.pkg) ?: mod.published.takeIf { it.isNotBlank() }?.let { "Updated on $it" })
                }
                act.runOnUiThread {
                    if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                    sectionTv.text = secName
                    list.removeAllViews()
                    if (rows.isEmpty()) {
                        list.addView(emptyState(act, "\uD83D\uDD0E", "No games found", "Try another keyword.", null) {})
                    }
                    for (r in rows) {
                        val mod = r[0] as ModInfo
                        val onHost = r[1] as Boolean
                        val inVirt = r[2] as Boolean
                        val label = if (inVirt) "LAUNCH" else "INSTALL"
                        list.addView(gameRow(act, mod.name, mod.pkg, r[3] as Drawable?, r[4] as String?,
                            label, inVirt || onHost,
                            remoteIconUrl = mod.icon,
                            onRowClick = { GameDetailActivity.start(act, mod.pkg, userId, mod.name) },
                            onBtn = { b ->
                                when {
                                    inVirt -> launchGameWithGmsCheck(act, mod.pkg, userId)
                                    onHost -> {
                                        b.text = "..."
                                        toast("Installing & copying data (not use internet)...")
                                        Thread {
                                            val res = BlackBoxCore.get().installPackageAsUser(mod.pkg, userId)
                                            if (res.success) {
                                                try { ModAssetHelper.prepareGameDataAndMods(act, mod.pkg, userId) } catch (_: Throwable) {}
                                            }
                                            act.runOnUiThread {
                                                toast(if (res.success) "Installed ${mod.name}" else "Err: ${res.msg}")
                                                populate(searchBox.text.toString())
                                            }
                                        }.start()
                                    }
                                    else -> GameDetailActivity.start(act, mod.pkg, userId, mod.name)
                                }
                            },
                            onLongPress = if (inVirt) ({
                                confirmUninstall(act, mod.name, mod.pkg, userId) { populate(searchBox.text.toString()) }
                            }) else null
                        ))
                    }
                }
            }.start()
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) { populate(s?.toString() ?: "") }
            override fun afterTextChanged(s: Editable?) {}
        })
        populate("")
        return root
    }

    // ---------- Developer ----------
    fun buildDeveloperTab(act: MainActivity): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c(C_BG))
            setPadding(dp(act, 16), dp(act, 20), dp(act, 16), 0)
        }

        fun ensureSlot() {
            try {
                val core = BlackBoxCore.get()
                if (core.users.none { it.id == DEV_SLOT_ID }) core.createUser(DEV_SLOT_ID)
            } catch (_: Exception) {}
        }

        val topBar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(tv(act, "Developer", 22f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        fun topIcon(g: String, onClick: () -> Unit) = tv(act, g, 20f).apply {
            setPadding(dp(act, 10), dp(act, 4), dp(act, 10), dp(act, 4))
            setOnClickListener { onClick() }
        }
        topBar.addView(topIcon("\uD83D\uDCC1") { GmsManagerActivity.start(act) })
        topBar.addView(topIcon("\uD83D\uDCD6") {
            android.app.AlertDialog.Builder(act).setTitle("Developer")
                .setMessage("Slot Developer (Slot 1) dipakai untuk testing app/APK sendiri, terpisah dari Slot 0 yang dipakai Mods.\n\n• + : tambah app\n• ⋮ : uninstall / clear data")
                .setPositiveButton("OK", null).show()
        })
        topBar.addView(topIcon("＋") {
            Thread {
                ensureSlot()
                act.runOnUiThread {
                    act.setCurrentUserForDev(DEV_SLOT_ID)
                    act.showAddAppOptions(DEV_SLOT_ID)
                }
            }.start()
        })
        root.addView(topBar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 14) })

        val list = listScroll(act, root)

        fun refresh() {
            Thread {
                ensureSlot()
                val pm = act.packageManager
                val rows = installedApps(DEV_SLOT_ID).map { ai ->
                    Triple(ai.packageName,
                        try { ai.loadLabel(pm).toString() } catch (_: Exception) { ai.packageName },
                        try { ai.loadIcon(pm) } catch (_: Exception) { null })
                }
                act.runOnUiThread {
                    if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                    list.removeAllViews()
                    if (rows.isEmpty()) {
                        list.addView(emptyState(act, "</>", "No developer apps",
                            "Tap + to add an app to the Developer slot.", "ADD APP") {
                            act.setCurrentUserForDev(DEV_SLOT_ID); act.showAddAppOptions(DEV_SLOT_ID)
                        })
                    }
                    for ((pkg, label, icon) in rows) {
                        list.addView(devCard(act, label, pkg, icon) { refresh() })
                    }
                }
            }.start()
        }
        devRefreshCallback = { refresh() }
        refresh()
        return root
    }

    private fun devCard(act: MainActivity, label: String, pkg: String, icon: Drawable?, onRefresh: () -> Unit): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(C_SURFACE, 14, act)
            setPadding(dp(act, 12), dp(act, 10), dp(act, 6), dp(act, 10))
        }
        val ic = ImageView(act).apply {
            setImageDrawable(icon)
            clipToOutline = true
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c(C_SURFACE_2)) }
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        card.addView(ic, LinearLayout.LayoutParams(dp(act, 48), dp(act, 48)).apply { rightMargin = dp(act, 12) })
        val info = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        info.addView(tv(act, label, 15f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        info.addView(tv(act, pkg, 12f, C_TEXT_2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(pillButton(act, "LAUNCH", 20) { BlackBoxCore.get().launchApk(pkg, DEV_SLOT_ID) }.apply {
            textSize = 13f
            setPadding(dp(act, 16), dp(act, 8), dp(act, 16), dp(act, 8))
        })
        val more = tv(act, "⋮", 22f).apply {
            setPadding(dp(act, 10), 0, dp(act, 6), 0)
            setOnClickListener { v ->
                val pm = PopupMenu(act, v)
                pm.menu.add(0, 1, 0, "Clear data")
                pm.menu.add(0, 2, 1, "Force stop")
                pm.menu.add(0, 3, 2, "Uninstall")
                pm.setOnMenuItemClickListener { mi ->
                    when (mi.itemId) {
                        1 -> Thread { BlackBoxCore.get().clearPackage(pkg, DEV_SLOT_ID); act.runOnUiThread { toast("Data cleared") } }.start()
                        2 -> Thread { BlackBoxCore.get().stopPackage(pkg, DEV_SLOT_ID); act.runOnUiThread { toast("Stopped") } }.start()
                        3 -> confirmUninstall(act, label, pkg, DEV_SLOT_ID, onRefresh)
                    }
                    true
                }
                pm.show()
            }
        }
        card.addView(more)
        val wrap = FrameLayout(act)
        wrap.addView(card, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 10) })
        return wrap
    }

    // ---------- More ----------
    fun buildMoreTab(act: MainActivity, userId: Int, onSignInClick: () -> Unit, onTabsChanged: () -> Unit): View {
        val sp = PreferenceManager.getDefaultSharedPreferences(act)
        val scroll = ScrollView(act).apply { setBackgroundColor(c(C_BG)); isVerticalScrollBarEnabled = false }
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 14), dp(act, 14), dp(act, 14), dp(act, 24))
        }
        scroll.addView(root)

        val email = getUserEmail(act)
        val signedIn = email.isNotBlank() && isSpaceActivated(act)

        // Profile card (gradient)
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(c("#0E2D63"), c("#123A6B"), c("#0F4A66"))
            ).apply { cornerRadius = dp(act, 22).toFloat() }
            setPadding(dp(act, 18), dp(act, 20), dp(act, 18), dp(act, 20))
        }
        val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (signedIn) {
            head.addView(avatar(act, initial(email), 70, 28f).apply {
                (layoutParams as LinearLayout.LayoutParams).rightMargin = dp(act, 16)
            })
        } else {
            val logo = ImageView(act).apply {
                setImageResource(R.mipmap.ic_launcher)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
                setPadding(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4))
            }
            head.addView(logo, LinearLayout.LayoutParams(dp(act, 70), dp(act, 70)).apply { rightMargin = dp(act, 16) })
        }
        val hInfo = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        if (signedIn) {
            hInfo.addView(tv(act, displayName(email), 20f, bold = true))
            hInfo.addView(tv(act, email, 13f, "#C9D6EA"))
            hInfo.addView(tv(act, "FREE", 11f, "#DDE6F5", bold = true).apply {
                background = strokeBg("#2A3D5C", "#5C6F8F", 10, act)
                setPadding(dp(act, 10), dp(act, 2), dp(act, 10), dp(act, 2))
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(act, 6) })
        } else {
            hInfo.addView(tv(act, "Not signed in", 20f, bold = true))
            hInfo.addView(tv(act, "Sign in to install and launch games", 13f, "#C9D6EA"))
        }
        head.addView(hInfo, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(head)
        val hwid = getDeviceHwid(act)
        val hwidTv = tv(act, "HWID: $hwid  (Tap to copy)", 11f, "#9FB3D1").apply {
            setPadding(0, dp(act, 10), 0, 0)
            setOnClickListener {
                val cm = act.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("HWID", hwid))
                toast("HWID copied: $hwid")
            }
        }
        card.addView(hwidTv)
        card.addView(pillButton(act, if (signedIn) "Upgrade to VIP" else "Sign in with Google", 24) {
            if (signedIn) toast("VIP coming soon") else onSignInClick()
        }.apply {
            textSize = 14f
            letterSpacing = 0f
            setPadding(0, dp(act, 12), 0, dp(act, 12))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(act, 18) })
        if (signedIn) {
            card.addView(tv(act, "Sign out", 13f, "#C9D6EA").apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(act, 12), 0, 0)
                setOnClickListener {
                    signOut(act); onTabsChanged(); toast("Signed out")
                }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 14) })

        if (signedIn) {
            val gms = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = strokeBg("#0E2552", "#5D7FB8", 14, act)
                setPadding(dp(act, 16), dp(act, 14), dp(act, 16), dp(act, 14))
                setOnClickListener { GmsManagerActivity.start(act) }
            }
            gms.addView(tv(act, "\uD83D\uDC64", 18f).apply { setPadding(0, 0, dp(act, 16), 0) })
            val gi = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            gi.addView(tv(act, "Manage Google Services", 16f, bold = true))
            gi.addView(tv(act, "Sign in with your Google account here too. Games need it to log in.", 12f, "#C9D6EA"))
            gms.addView(gi, LinearLayout.LayoutParams(0, -2, 1f))
            root.addView(gms, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 6) })
        }

        root.addView(sectionLabel(act, "APPEARANCE"))
        val modeNames = arrayOf("System default", "Light", "Dark")
        val modeVals = intArrayOf(
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            AppCompatDelegate.MODE_NIGHT_NO,
            AppCompatDelegate.MODE_NIGHT_YES
        )
        val curMode = sp.getInt("theme_mode_idx", 0).coerceIn(0, 2)
        root.addView(settingRow(act, "◐", "Theme", modeNames[curMode]) {
            android.app.AlertDialog.Builder(act).setTitle("Theme")
                .setSingleChoiceItems(modeNames, curMode) { d, which ->
                    sp.edit().putInt("theme_mode_idx", which).apply()
                    AppCompatDelegate.setDefaultNightMode(modeVals[which])
                    d.dismiss()
                }.show()
        })

        if (signedIn) {
            val devRow = settingRow(act, "</>", "Developer mode", "Show the Developer tab") {}
            val sw = Switch(act).apply {
                isChecked = isDevMode(act)
                thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(Color.WHITE, c("#8A90A0")))
                trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(c("#3D6FD8"), c("#2A3142")))
                setOnCheckedChangeListener { _, checked ->
                    sp.edit().putBoolean(PREF_DEV_MODE, checked).apply()
                    onTabsChanged()
                }
            }
            (devRow as LinearLayout).addView(sw)
            devRow.setOnClickListener { sw.toggle() }
            root.addView(devRow)

            root.addView(sectionLabel(act, "TOOLS"))
            root.addView(settingRow(act, "\uD83D\uDCF1", "Device Spoofing", "Change virtual device model & IDs") { DeviceSpoofingActivity.start(act, userId) })
            root.addView(settingRow(act, "\uD83D\uDCCD", "Fake Location", "Set virtual GPS location") { FakeManagerActivity.start(act) })
            root.addView(settingRow(act, "⚙", "All Settings", "Advanced virtual engine settings") { SettingActivity.start(act) })

            root.addView(sectionLabel(act, "FEEDBACK"))
            root.addView(settingRow(act, "⊕", "Request New Mod or Feature", "Tell us what you want to see next") { toast("Coming soon") })
            root.addView(settingRow(act, "\uD83D\uDC1E", "Report Mods Issue", "Something isn't working? Let us know") { toast("Coming soon") })
        }

        root.addView(sectionLabel(act, "SUPPORT"))
        root.addView(settingRow(act, "?", "Help", "FAQs and guides") { toast("Coming soon") })
        root.addView(settingRow(act, "✉", "Contact Us", "Reach out for queries or feedback") { toast("Coming soon") })
        root.addView(settingRow(act, "↗", "Share", "Share this app with your friends") {
            try {
                val i = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, "Maxim Virtual")
                }
                act.startActivity(android.content.Intent.createChooser(i, "Share"))
            } catch (_: Exception) {}
        })
        return scroll
    }

    private fun sectionLabel(act: MainActivity, textStr: String): TextView =
        tv(act, textStr, 12f, C_LABEL).apply {
            letterSpacing = 0.04f
            setPadding(dp(act, 2), dp(act, 18), 0, dp(act, 4))
        }

    private fun settingRow(act: MainActivity, glyph: String, titleStr: String, subStr: String, onClick: () -> Unit): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(act, 2), dp(act, 12), dp(act, 2), dp(act, 12))
            setOnClickListener { onClick() }
        }
        row.addView(tv(act, glyph, 16f).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(dp(act, 32), ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(act, 18) })
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv(act, titleStr, 16f, bold = true))
        col.addView(tv(act, subStr, 13f, C_TEXT_2))
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }
}
