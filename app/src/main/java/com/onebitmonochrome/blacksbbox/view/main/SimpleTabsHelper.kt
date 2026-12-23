package com.onebitmonochrome.blacksbbox.view.main

import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager
import com.onebitmonochrome.blacksbbox.util.toast
import com.onebitmonochrome.blacksbbox.view.fake.FakeManagerActivity
import com.onebitmonochrome.blacksbbox.view.gms.GmsManagerActivity
import com.onebitmonochrome.blacksbbox.view.list.ListActivity
import com.onebitmonochrome.blacksbbox.view.setting.SettingActivity
import com.onebitmonochrome.blacksbbox.view.spoof.DeviceSpoofingActivity
import top.niunaijun.blackbox.BlackBoxCore

object SimpleTabsHelper {
    const val PREF_DEV_MODE = "developer_mode"
    const val PREF_SPACE_ACTIVE = "space_activated"

    private fun dp(act: MainActivity, v: Int): Int =
        (v * act.resources.displayMetrics.density).toInt()

    private fun roundBg(colorHex: String, radiusDp: Int, act: MainActivity): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(colorHex))
            cornerRadius = dp(act, radiusDp).toFloat()
        }

    fun isDevMode(act: MainActivity): Boolean =
        PreferenceManager.getDefaultSharedPreferences(act).getBoolean(PREF_DEV_MODE, false)

    fun isSpaceActivated(act: MainActivity): Boolean =
        PreferenceManager.getDefaultSharedPreferences(act).getBoolean(PREF_SPACE_ACTIVE, false)

    fun buildGamesTab(act: MainActivity, userId: Int): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(dp(act, 16), dp(act, 14), dp(act, 16), dp(act, 8))
        }

        val searchBox = EditText(act).apply {
            hint = "Search games & apps..."
            setHintTextColor(Color.parseColor("#8B949E"))
            setTextColor(Color.WHITE)
            textSize = 14f
            background = roundBg("#161B22", 24, act)
            setPadding(dp(act, 18), dp(act, 12), dp(act, 18), dp(act, 12))
            isSingleLine = true
        }
        root.addView(searchBox, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(act, 14)
        })

        val header = TextView(act).apply {
            text = "GAMES & APPS ON DEVICE"
            setTextColor(Color.parseColor("#8B949E"))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        root.addView(header, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(act, 8)
        })

        val scroll = ScrollView(act)
        val listLayout = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listLayout)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        fun populate(query: String) {
            listLayout.removeAllViews()
            Thread {
                val pm = act.packageManager
                val core = BlackBoxCore.get()
                val apps = pm.getInstalledApplications(0)
                    .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != act.packageName }
                    .map { Triple(it.loadLabel(pm).toString(), it.packageName, it.loadIcon(pm)) }
                    .filter { query.isBlank() || it.first.contains(query, true) || it.second.contains(query, true) }
                    .sortedBy { it.first.lowercase() }

                act.runOnUiThread {
                    if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                    listLayout.removeAllViews()
                    for ((label, pkg, icon) in apps) {
                        val installed = try { core.isInstalled(pkg, userId) } catch (_: Exception) { false }
                        listLayout.addView(makeAppRow(act, label, pkg, icon, installed, userId) {
                            populate(searchBox.text.toString())
                        })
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

    fun buildDeveloperTab(act: MainActivity, userId: Int): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(dp(act, 16), dp(act, 14), dp(act, 16), dp(act, 8))
        }

        val topBar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(act).apply {
            text = "Developer (Slot $userId)"
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
        }
        topBar.addView(title, LinearLayout.LayoutParams(0, -2, 1f))

        val addBtn = TextView(act).apply {
            text = " + Add APK "
            setTextColor(Color.parseColor("#0D1117"))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            background = roundBg("#A7C7E7", 18, act)
            setPadding(dp(act, 12), dp(act, 8), dp(act, 12), dp(act, 8))
            setOnClickListener { ListActivity.start(act, userId) }
        }
        topBar.addView(addBtn)
        root.addView(topBar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 14) })

        val scroll = ScrollView(act)
        val listLayout = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listLayout)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        fun refresh() {
            listLayout.removeAllViews()
            Thread {
                val core = BlackBoxCore.get()
                val pm = act.packageManager
                val apps = try {
                    core.getInstalledApplications(0, userId)
                        .filter { !it.packageName.startsWith("com.google.") && it.packageName != "com.android.vending" }
                } catch (_: Exception) { emptyList() }
                act.runOnUiThread {
                    if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                    listLayout.removeAllViews()
                    if (apps.isEmpty()) {
                        listLayout.addView(TextView(act).apply {
                            text = "Belum ada app di Slot $userId.\nTekan '+ Add APK' di kanan atas."
                            setTextColor(Color.parseColor("#8B949E"))
                            textSize = 14f
                            gravity = Gravity.CENTER
                            setPadding(0, dp(act, 40), 0, 0)
                        })
                    }
                    for (ai in apps) {
                        val label = try { ai.loadLabel(pm).toString() } catch (_: Exception) { ai.packageName }
                        val icon = try { ai.loadIcon(pm) } catch (_: Exception) { null }
                        listLayout.addView(makeAppRow(act, label, ai.packageName, icon, true, userId, showUninstall = true) {
                            refresh()
                        })
                    }
                }
            }.start()
        }

        refresh()
        return root
    }

    fun buildMoreTab(act: MainActivity, userId: Int, onTabsChanged: () -> Unit): View {
        val sp = PreferenceManager.getDefaultSharedPreferences(act)
        val scroll = ScrollView(act).apply {
            setBackgroundColor(Color.parseColor("#0D1117"))
        }
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 16), dp(act, 16), dp(act, 16), dp(act, 24))
        }
        scroll.addView(root)

        val active = isSpaceActivated(act)
        val profileCard = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg("#122645", 16, act)
            setPadding(dp(act, 16), dp(act, 16), dp(act, 16), dp(act, 16))
        }
        profileCard.addView(TextView(act).apply {
            text = if (active) "MaximGimang Virtual • Slot $userId" else "Not signed in"
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        })
        profileCard.addView(TextView(act).apply {
            text = if (active) "Google Play Services auto-enabled" else "Sign in / Activate to unlock Installed tab"
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 13f
            setPadding(0, dp(act, 4), 0, dp(act, 12))
        })
        val authBtn = TextView(act).apply {
            text = if (active) "Open Google Play (Slot $userId)" else "Sign in with Google"
            setTextColor(Color.parseColor("#0D1117"))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundBg("#A7C7E7", 20, act)
            setPadding(dp(act, 16), dp(act, 11), dp(act, 16), dp(act, 11))
            setOnClickListener {
                if (!active) {
                    sp.edit().putBoolean(PREF_SPACE_ACTIVE, true).apply()
                    onTabsChanged()
                    toast("Space activated!")
                } else {
                    try {
                        BlackBoxCore.get().launchApk("com.android.vending", userId)
                    } catch (_: Exception) {
                        GmsManagerActivity.start(act)
                    }
                }
            }
        }
        profileCard.addView(authBtn, LinearLayout.LayoutParams(-1, -2))
        root.addView(profileCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 14) })

        val gmsCard = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg("#161B22", 16, act)
            setPadding(dp(act, 16), dp(act, 14), dp(act, 16), dp(act, 14))
            setOnClickListener { GmsManagerActivity.start(act) }
        }
        gmsCard.addView(TextView(act).apply {
            text = "Manage Google Services"
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        })
        gmsCard.addView(TextView(act).apply {
            text = "Cek status GMS atau install ke slot lain"
            setTextColor(Color.parseColor("#8B949E"))
            textSize = 12f
        })
        root.addView(gmsCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 18) })

        root.addView(sectionLabel(act, "APPEARANCE"))
        root.addView(actionRow(act, "Theme", if (sp.getBoolean("dark_mode", true)) "Dark" else "Light") {
            val next = !sp.getBoolean("dark_mode", true)
            sp.edit().putBoolean("dark_mode", next).apply()
            AppCompatDelegate.setDefaultNightMode(
                if (next) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
            )
        })

        val devRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(act, 4), dp(act, 10), dp(act, 4), dp(act, 10))
        }
        val devText = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        devText.addView(TextView(act).apply {
            text = "Developer mode"
            setTextColor(Color.WHITE)
            textSize = 15f
        })
        devText.addView(TextView(act).apply {
            text = "Show the Developer tab"
            setTextColor(Color.parseColor("#8B949E"))
            textSize = 12f
        })
        devRow.addView(devText, LinearLayout.LayoutParams(0, -2, 1f))
        val devSwitch = Switch(act).apply {
            isChecked = isDevMode(act)
            setOnCheckedChangeListener { _, checked ->
                sp.edit().putBoolean(PREF_DEV_MODE, checked).apply()
                onTabsChanged()
            }
        }
        devRow.addView(devSwitch)
        root.addView(devRow)

        root.addView(sectionLabel(act, "TOOLS"))
        root.addView(actionRow(act, "Add APK / App", "Install APK atau clone app dari HP") { ListActivity.start(act, userId) })
        root.addView(actionRow(act, "Device Spoofing", "Ubah model device & ID virtual") { DeviceSpoofingActivity.start(act) })
        root.addView(actionRow(act, "Fake Location", "Atur lokasi GPS virtual") { FakeManagerActivity.start(act) })
        root.addView(actionRow(act, "All Settings", "Pengaturan lengkap BlackBox") { SettingActivity.start(act) })

        return scroll
    }

    private fun sectionLabel(act: MainActivity, textStr: String): TextView = TextView(act).apply {
        text = textStr
        setTextColor(Color.parseColor("#8B949E"))
        textSize = 11f
        setTypeface(null, Typeface.BOLD)
        letterSpacing = 0.08f
        setPadding(dp(act, 4), dp(act, 12), 0, dp(act, 6))
    }

    private fun actionRow(act: MainActivity, titleStr: String, subStr: String, onClick: () -> Unit): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 4), dp(act, 10), dp(act, 4), dp(act, 10))
            setOnClickListener { onClick() }
        }
        row.addView(TextView(act).apply {
            text = titleStr
            setTextColor(Color.WHITE)
            textSize = 15f
        })
        row.addView(TextView(act).apply {
            text = subStr
            setTextColor(Color.parseColor("#8B949E"))
            textSize = 12f
        })
        return row
    }

    private fun makeAppRow(
        act: MainActivity,
        label: String,
        pkg: String,
        icon: android.graphics.drawable.Drawable?,
        installed: Boolean,
        userId: Int,
        showUninstall: Boolean = false,
        onRefresh: () -> Unit
    ): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg("#161B22", 14, act)
            setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10))
        }
        val iv = ImageView(act).apply { setImageDrawable(icon) }
        card.addView(iv, LinearLayout.LayoutParams(dp(act, 44), dp(act, 44)).apply { rightMargin = dp(act, 12) })

        val info = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        info.addView(TextView(act).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
        })
        info.addView(TextView(act).apply {
            text = pkg
            setTextColor(Color.parseColor("#8B949E"))
            textSize = 11f
            maxLines = 1
        })
        card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

        val btn = TextView(act).apply {
            text = if (installed) "LAUNCH" else "INSTALL"
            setTextColor(Color.parseColor("#0D1117"))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            background = roundBg("#A7C7E7", 16, act)
            setPadding(dp(act, 14), dp(act, 7), dp(act, 14), dp(act, 7))
            setOnClickListener {
                if (installed) {
                    BlackBoxCore.get().launchApk(pkg, userId)
                } else {
                    text = "..."
                    Thread {
                        val res = BlackBoxCore.get().installPackageAsUser(pkg, userId)
                        act.runOnUiThread {
                            toast(if (res.success) "Installed $label" else "Err: ${res.msg}")
                            onRefresh()
                        }
                    }.start()
                }
            }
        }
        card.addView(btn)

        if (showUninstall && installed) {
            val delBtn = TextView(act).apply {
                text = " ✕ "
                setTextColor(Color.parseColor("#F87171"))
                textSize = 15f
                setPadding(dp(act, 8), dp(act, 6), dp(act, 4), dp(act, 6))
                setOnClickListener {
                    Thread {
                        BlackBoxCore.get().uninstallPackageAsUser(pkg, userId)
                        act.runOnUiThread { onRefresh() }
                    }.start()
                }
            }
            card.addView(delBtn)
        }

        val wrap = FrameLayout(act)
        wrap.addView(card, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(act, 8) })
        return wrap
    }
}
