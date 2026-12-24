package com.onebitmonochrome.blacksbbox.data

import android.content.Context
import android.os.Environment
import top.niunaijun.blackbox.core.env.BEnvironment
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object ModAssetHelper {

    data class CopyResult(val obbFiles: Int, val dataFiles: Int, val modSos: Int)

    /**
     * Copies OBB & external data from the host device into the virtual slot (offline, no internet),
     * and extracts any bundled or local native .so mods into filesDir/mods/<pkg>/.
     */
    fun prepareGameDataAndMods(ctx: Context, pkg: String, userId: Int): CopyResult {
        val modSos = extractNativeMods(ctx, pkg)
        val obbCount = copyHostObb(pkg, userId)
        val dataCount = copyHostExternalData(pkg, userId)
        return CopyResult(obbCount, dataCount, modSos)
    }

    fun hasLocalMod(ctx: Context, pkg: String): Boolean {
        val dir = File(ctx.filesDir, "mods/$pkg")
        val files = dir.listFiles() ?: return false
        return files.any { it != null && it.isFile && it.name.endsWith(".so") && it.length() > 0L }
    }

    fun extractNativeMods(ctx: Context, pkg: String): Int {
        val outDir = File(ctx.filesDir, "mods/$pkg").apply { mkdirs() }
        var count = 0

        // 0. Download per-game mod.so from GitHub (mod_url in catalog/mods.json)
        val modInfo = ModCatalog.find(pkg) ?: ModCatalog.load(ctx).firstOrNull { it.pkg == pkg }
        val modUrl = modInfo?.modUrl?.trim().orEmpty()
        if (modUrl.isNotEmpty()) {
            val dst = File(outDir, "libmod.so")
            val tmp = File(outDir, "libmod.so.tmp")
            val ok = try {
                val conn = (URL(modUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 20000
                    instanceFollowRedirects = true
                }
                if (conn.responseCode in 200..299) {
                    conn.inputStream.use { input ->
                        FileOutputStream(tmp).use { output -> input.copyTo(output) }
                    }
                    if (tmp.length() > 1024L) {
                        if (dst.exists()) dst.delete()
                        tmp.renameTo(dst)
                        dst.setReadable(true, false)
                        dst.setExecutable(true, false)
                        true
                    } else {
                        tmp.delete()
                        false
                    }
                } else {
                    conn.disconnect()
                    false
                }
            } catch (_: Throwable) {
                tmp.delete()
                false
            }
            if (ok || (dst.isFile && dst.length() > 0L)) {
                count++
            }
        }

        // 1. Extract bundled .so from APK assets/mods/<pkg>/arm64-v8a or assets/mods/<pkg>/
        val assetPaths = listOf("mods/$pkg/arm64-v8a", "mods/$pkg")
        for (assetDir in assetPaths) {
            val entries = try { ctx.assets.list(assetDir) } catch (_: Throwable) { null } ?: continue
            for (name in entries) {
                if (!name.endsWith(".so")) continue
                try {
                    val dst = File(outDir, name)
                    ctx.assets.open("$assetDir/$name").use { input ->
                        FileOutputStream(dst).use { output -> input.copyTo(output) }
                    }
                    dst.setReadable(true, false)
                    dst.setExecutable(true, false)
                    count++
                } catch (_: Throwable) {
                }
            }
        }

        // 2. Also check /sdcard/Download/maxim_mods/<pkg>/*.so if user placed custom .so mods
        val dlDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "maxim_mods/$pkg")
        val dlFiles = try { dlDir.listFiles() } catch (_: Throwable) { null }
        if (dlFiles != null) {
            for (f in dlFiles) {
                if (f != null && f.isFile && f.name.endsWith(".so")) {
                    try {
                        val dst = File(outDir, f.name)
                        f.inputStream().use { input ->
                            FileOutputStream(dst).use { output -> input.copyTo(output) }
                        }
                        dst.setReadable(true, false)
                        dst.setExecutable(true, false)
                        count++
                    } catch (_: Throwable) {
                    }
                }
            }
        }
        return count
    }

    private fun copyHostObb(pkg: String, userId: Int): Int {
        val virtualObbDir = BEnvironment.getExternalObbDir(pkg, userId)
        val existing = virtualObbDir.listFiles()
        if (existing != null && existing.isNotEmpty()) return 0

        val hostObbDir = File("/storage/emulated/0/Android/obb/$pkg")
        return copyDirIfReadable(hostObbDir, virtualObbDir)
    }

    private fun copyHostExternalData(pkg: String, userId: Int): Int {
        val virtualDataDir = File(BEnvironment.getExternalUserDir(userId), "Android/data/$pkg")
        val existing = virtualDataDir.listFiles()
        if (existing != null && existing.isNotEmpty()) return 0

        val hostDataDir = File("/storage/emulated/0/Android/data/$pkg")
        return copyDirIfReadable(hostDataDir, virtualDataDir)
    }

    private fun copyDirIfReadable(src: File, dst: File): Int {
        val files = try { src.listFiles() } catch (_: Throwable) { null }
        if (files == null || files.isEmpty()) return 0
        if (!dst.exists()) dst.mkdirs()
        var copied = 0
        for (f in files) {
            if (f == null) continue
            val target = File(dst, f.name)
            if (f.isDirectory) {
                copied += copyDirIfReadable(f, target)
            } else if (f.isFile && f.canRead()) {
                try {
                    f.inputStream().use { input ->
                        FileOutputStream(target).use { output -> input.copyTo(output) }
                    }
                    copied++
                } catch (_: Throwable) {
                }
            }
        }
        return copied
    }
}
