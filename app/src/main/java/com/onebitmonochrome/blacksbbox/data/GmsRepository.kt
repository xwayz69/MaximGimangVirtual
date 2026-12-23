package com.onebitmonochrome.blacksbbox.data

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
        private const val GMS_RELEASE_BASE =
            "https://github.com/xwayz69/Gmsv1/releases/download/Gmsv1/"

        private val GMS_PACKAGES = listOf(
            Triple("com.google.android.gsf", "gsf.apk", "Google Services Framework"),
            Triple("com.google.android.gms", "gms.apk", "Google Play services"),
            Triple("com.android.vending", "vending.apk", "Google Play Store")
        )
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

    private fun openWithRedirects(urlString: String): HttpURLConnection {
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
        label: String,
        onProgress: (String, Int) -> Unit
    ) {
        if (targetFile.exists() && targetFile.length() > 1024L) {
            onProgress("Downloading $label... 100%", 100)
            return
        }
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")
        var lastError: Throwable? = null

        for (retry in 1..3) {
            if (tempFile.exists()) tempFile.delete()
            var conn: HttpURLConnection? = null
            try {
                onProgress("Downloading $label... 0%", 0)
                conn = openWithRedirects(urlString)
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code for ${targetFile.name}")
                }
                val total = conn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1

                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress("Downloading $label... $pct%", pct)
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
                tempFile.delete()
                if (retry < 3) {
                    try { Thread.sleep(1000L * retry) } catch (_: InterruptedException) {}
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
        val cacheDir = File(BlackBoxCore.getContext().filesDir, "gms_cache")
        var success = true
        var errorMsg = ""

        try {
            for ((pkg, fileName, label) in GMS_PACKAGES) {
                if (core.isInstalled(pkg, userID)) {
                    continue
                }
                val apkFile = File(cacheDir, fileName)
                downloadApk(GMS_RELEASE_BASE + fileName, apkFile, label, onProgress)
                onProgress("Installing $label...", 100)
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