package com.onebitmonochrome.blacksbbox.data

import android.content.Context
import android.os.Environment
import top.niunaijun.blackbox.core.env.BEnvironment
import java.io.File
import java.io.FileOutputStream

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

    fun extractNativeMods(ctx: Context, pkg: String): Int {
        val outDir = File(ctx.filesDir, "mods/$pkg").apply { mkdirs() }
        var count = 0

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
