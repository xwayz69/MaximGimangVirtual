package com.onebitmonochrome.blacksbbox.data

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import androidx.lifecycle.MutableLiveData
import org.json.JSONObject
import top.niunaijun.blackbox.BlackBoxCore
import com.onebitmonochrome.blacksbbox.R
import com.onebitmonochrome.blacksbbox.app.AppManager
import com.onebitmonochrome.blacksbbox.bean.GmsBean
import com.onebitmonochrome.blacksbbox.bean.GmsInstallBean
import com.onebitmonochrome.blacksbbox.util.getString
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory


class GmsRepository {

    companion object {
        private val GMS_PACKAGES = listOf(
            Triple(
                "com.google.android.gsf",
                "gsf.apk",
                "Google Services Framework" to "https://github.com/microg/GsfProxy/releases/download/v0.1.0/GsfProxy.apk"
            ),
            Triple(
                "com.google.android.gms",
                "gms.apk",
                "microG Services Core" to "https://github.com/microg/GmsCore/releases/download/v0.3.19.252432/com.google.android.gms-252432038.apk"
            ),
            Triple(
                "com.android.vending",
                "vending.apk",
                "microG Companion (Play Store)" to "https://github.com/microg/GmsCore/releases/download/v0.3.19.252432/com.android.vending-85222538.apk"
            )
        )

        fun hasCachedGms(ctx: Context): Boolean {
            val cacheDir = File(ctx.filesDir, "microg_cache")
            return GMS_PACKAGES.all { (_, fileName, _) ->
                val f = File(cacheDir, fileName)
                f.exists() && f.length() > 1024L
            }
        }
    }

    private fun resolveViaDoh(host: String): String? {
        val dohUrls = listOf(
            "https://8.8.8.8/resolve?name=$host&type=A",
            "https://1.1.1.1/dns-query?name=$host&type=A"
        )
        for (u in dohUrls) {
            try {
                val c = (URL(u).openConnection() as HttpsURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    setRequestProperty("Accept", "application/dns-json")
                }
                val body = c.inputStream.bufferedReader().use { it.readText() }
                c.disconnect()
                val ans = JSONObject(body).optJSONArray("Answer") ?: continue
                for (i in 0 until ans.length()) {
                    val obj = ans.getJSONObject(i)
                    if (obj.optInt("type") == 1) {
                        val ip = obj.optString("data")
                        if (ip.isNotBlank()) return ip
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun dohSocketFactory(host: String, ip: String): SSLSocketFactory {
        val base = HttpsURLConnection.getDefaultSSLSocketFactory()
        return object : SSLSocketFactory() {
            override fun getDefaultCipherSuites() = base.defaultCipherSuites
            override fun getSupportedCipherSuites() = base.supportedCipherSuites
            private fun connect(port: Int): Socket {
                val s = Socket()
                s.connect(InetSocketAddress(ip, port), 20_000)
                return base.createSocket(s, host, port, true)
            }
            override fun createSocket(s: Socket?, h: String?, p: Int, autoClose: Boolean) =
                base.createSocket(s, h, p, autoClose)
            override fun createSocket(h: String?, p: Int) = connect(p)
            override fun createSocket(h: String?, p: Int, lh: InetAddress?, lp: Int) = connect(p)
            override fun createSocket(h: InetAddress?, p: Int) = connect(p)
            override fun createSocket(h: InetAddress?, p: Int, lh: InetAddress?, lp: Int) = connect(p)
        }
    }

    private fun openWithRedirects(urlString: String, rangeStart: Long = 0L): HttpURLConnection {
        var currentUrl = urlString
        for (redirect in 0..6) {
            val url = URL(currentUrl)
            val host = url.host
            var useDohIp: String? = null
            for (attempt in 0..1) {
                val c = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    setRequestProperty("User-Agent", "MaximGimangVirtual/1.0")
                    if (rangeStart > 0L) {
                        setRequestProperty("Range", "bytes=$rangeStart-")
                    }
                    if (this is HttpsURLConnection && useDohIp != null) {
                        sslSocketFactory = dohSocketFactory(host, useDohIp!!)
                    }
                }
                try {
                    val code = c.responseCode
                    if (code in 300..399) {
                        val location = c.getHeaderField("Location")
                        c.disconnect()
                        if (location.isNullOrBlank()) {
                            throw IllegalStateException("Redirect without Location ($code)")
                        }
                        currentUrl = URL(url, location).toString()
                        break
                    }
                    return c
                } catch (e: UnknownHostException) {
                    c.disconnect()
                    if (attempt == 0) {
                        useDohIp = resolveViaDoh(host)
                        if (useDohIp != null) continue
                    }
                    throw e
                }
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun downloadApk(
        urlString: String,
        targetFile: File,
        stepLabel: String,
        onProgress: (String, Int) -> Unit
    ) {
        if (targetFile.exists() && targetFile.length() > 1024L) {
            onProgress("Downloading $stepLabel... 100%", 100)
            return
        }
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")
        var lastError: Throwable? = null

        for (retry in 1..5) {
            var conn: HttpURLConnection? = null
            try {
                val existing = if (tempFile.exists()) tempFile.length() else 0L
                conn = openWithRedirects(urlString, existing)
                val code = conn.responseCode
                if (code == 416) {
                    conn.disconnect()
                    tempFile.delete()
                    continue
                }
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code for ${targetFile.name}")
                }
                val isResume = (code == 206 && existing > 0L)
                val startBytes = if (isResume) existing else 0L
                val remaining = conn.contentLengthLong
                val total = if (remaining > 0L) startBytes + remaining else -1L
                var downloaded = startBytes
                var lastPct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                onProgress("Downloading $stepLabel... $lastPct%", lastPct)

                conn.inputStream.use { input ->
                    FileOutputStream(tempFile, isResume).use { output ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (total > 0L) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress("Downloading $stepLabel... $pct%", pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    throw IllegalStateException("Failed to save ${targetFile.name}")
                }
                return
            } catch (t: Throwable) {
                lastError = t
                if (retry < 5) {
                    try { Thread.sleep(1200L * retry) } catch (_: InterruptedException) {}
                }
            } finally {
                conn?.disconnect()
            }
        }
        throw lastError ?: IllegalStateException("Download failed")
    }

    fun getGmsInstalledList(mInstalledLiveData: MutableLiveData<List<GmsBean>>) {
        val userList = arrayListOf<GmsBean>()

        BlackBoxCore.get().users.forEach {
            val userId = it.id
            val userName =
                AppManager.mRemarkSharedPreferences.getString("Remark$userId", "User $userId") ?: ""
            val isInstalled = BlackBoxCore.get().isInstallGms(userId)
            val hasTraces = BlackBoxCore.get().hasGmsTraces(userId)
            val bean = GmsBean(userId, userName, isInstalled, hasTraces)
            userList.add(bean)
        }

        mInstalledLiveData.postValue(userList)
    }

    fun installGms(
        userID: Int,
        mUpdateInstalledLiveData: MutableLiveData<GmsInstallBean>,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ) {
        val core = BlackBoxCore.get()
        val ctx = BlackBoxCore.getContext()
        val cacheDir = File(ctx.filesDir, "microg_cache")
        var success = true
        var errorMsg = ""

        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MaximVirtual:GmsInstall")
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        val wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "MaximVirtual:GmsWifi")

        try {
            wakeLock?.acquire(30 * 60 * 1000L)
            wifiLock?.acquire()

            val totalSteps = GMS_PACKAGES.size
            for ((idx, entry) in GMS_PACKAGES.withIndex()) {
                val (pkg, fileName, labelAndUrl) = entry
                val (label, url) = labelAndUrl
                if (core.isInstalled(pkg, userID)) {
                    continue
                }
                val stepLabel = "(${idx + 1}/$totalSteps) $label"
                val apkFile = File(cacheDir, fileName)
                downloadApk(url, apkFile, stepLabel, onProgress)
                onProgress("Installing $stepLabel...", 100)
                val res = core.installPackageAsUser(apkFile, userID)
                if (!res.success && !core.isInstalled(pkg, userID)) {
                    success = false
                    errorMsg = res.msg ?: "Failed installing $pkg"
                    break
                }
            }
        } catch (t: Throwable) {
            success = false
            errorMsg = t.message ?: t.javaClass.simpleName
        } finally {
            try { if (wifiLock?.isHeld == true) wifiLock.release() } catch (_: Throwable) {}
            try { if (wakeLock?.isHeld == true) wakeLock.release() } catch (_: Throwable) {}
        }

        val installedNow = core.isInstallGms(userID)
        val hasTracesNow = core.hasGmsTraces(userID)
        val finalSuccess = success && installedNow

        val result = if (finalSuccess) {
            getString(R.string.install_success)
        } else {
            val msg = if (errorMsg.isNotBlank()) errorMsg else "GMS not installed"
            getString(R.string.install_fail, msg)
        }

        val bean = GmsInstallBean(userID, finalSuccess, result, installedNow, hasTracesNow)
        mUpdateInstalledLiveData.postValue(bean)
    }

    fun installHostGms(
        userID: Int,
        mUpdateInstalledLiveData: MutableLiveData<GmsInstallBean>
    ) {
        val core = BlackBoxCore.get()
        var success = false
        var errorMsg = ""
        try {
            val res = core.installGms(userID)
            success = res != null && res.success
            if (!success) {
                errorMsg = res?.msg ?: "Host GMS install failed"
            }
        } catch (t: Throwable) {
            success = false
            errorMsg = t.message ?: t.javaClass.simpleName
        }
        val installedNow = core.isInstallGms(userID)
        val hasTracesNow = core.hasGmsTraces(userID)
        val finalSuccess = success && installedNow
        val result = if (finalSuccess) {
            getString(R.string.install_success)
        } else {
            val msg = if (errorMsg.isNotBlank()) errorMsg else "Host GMS not installed"
            getString(R.string.install_fail, msg)
        }
        mUpdateInstalledLiveData.postValue(
            GmsInstallBean(userID, finalSuccess, result, installedNow, hasTracesNow)
        )
    }

    fun uninstallGms(
        userID: Int,
        mUpdateInstalledLiveData: MutableLiveData<GmsInstallBean>
    ) {
        var isSuccess = false
        if (BlackBoxCore.get().isInstallGms(userID)) {
            isSuccess = BlackBoxCore.get().uninstallGms(userID)
        }

        val installedNow = BlackBoxCore.get().isInstallGms(userID)
        val hasTracesNow = BlackBoxCore.get().hasGmsTraces(userID)

        val result = if (isSuccess) {
            getString(R.string.uninstall_success)
        } else {
            getString(R.string.uninstall_fail)
        }

        val bean = GmsInstallBean(userID, isSuccess, result, installedNow, hasTracesNow)

        mUpdateInstalledLiveData.postValue(bean)
    }

    fun wipeGms(
        userID: Int,
        mUpdateInstalledLiveData: MutableLiveData<GmsInstallBean>
    ) {
        val isSuccess = BlackBoxCore.get().wipeGms(userID)

        val installedNow = BlackBoxCore.get().isInstallGms(userID)
        val hasTracesNow = BlackBoxCore.get().hasGmsTraces(userID)

        val result = if (isSuccess) {
            getString(R.string.uninstall_success)
        } else {
            getString(R.string.uninstall_fail)
        }

        val bean = GmsInstallBean(userID, isSuccess, result, installedNow, hasTracesNow)
        mUpdateInstalledLiveData.postValue(bean)
    }
}