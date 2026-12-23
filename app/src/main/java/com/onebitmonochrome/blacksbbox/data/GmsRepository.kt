package com.onebitmonochrome.blacksbbox.data

import androidx.lifecycle.MutableLiveData
import top.niunaijun.blackbox.BlackBoxCore
import com.onebitmonochrome.blacksbbox.R
import com.onebitmonochrome.blacksbbox.app.AppManager
import com.onebitmonochrome.blacksbbox.bean.GmsBean
import com.onebitmonochrome.blacksbbox.bean.GmsInstallBean
import com.onebitmonochrome.blacksbbox.util.getString
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL


class GmsRepository {

    companion object {
        private const val GMS_RELEASE_BASE =
            "https://github.com/xwayz69/Gmsv1/releases/download/Gmsv1/"

        private val GMS_PACKAGES = listOf(
            "com.google.android.gsf" to "gsf.apk",
            "com.google.android.gms" to "gms.apk",
            "com.android.vending" to "vending.apk"
        )
    }

    private fun downloadApk(urlString: String, targetFile: File) {
        if (targetFile.exists() && targetFile.length() > 1024L) {
            return
        }
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")
        if (tempFile.exists()) {
            tempFile.delete()
        }

        var currentUrl = urlString
        var conn: HttpURLConnection? = null
        try {
            for (redirect in 0..6) {
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    setRequestProperty("User-Agent", "MaximGimangVirtual/1.0")
                }
                val code = c.responseCode
                if (code in 300..399) {
                    val location = c.getHeaderField("Location")
                    c.disconnect()
                    if (location.isNullOrBlank()) {
                        throw IllegalStateException("Redirect without Location ($code)")
                    }
                    currentUrl = URL(URL(currentUrl), location).toString()
                    continue
                }
                conn = c
                break
            }

            val activeConn = conn ?: throw IllegalStateException("Too many redirects")
            val code = activeConn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code for ${targetFile.name}")
            }

            activeConn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                    }
                    output.flush()
                }
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                throw IllegalStateException("Failed to save ${targetFile.name}")
            }
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        } finally {
            conn?.disconnect()
        }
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
        mUpdateInstalledLiveData: MutableLiveData<GmsInstallBean>
    ) {
        val core = BlackBoxCore.get()
        val cacheDir = File(BlackBoxCore.getContext().filesDir, "gms_cache")
        var success = true
        var errorMsg = ""

        try {
            for ((pkg, fileName) in GMS_PACKAGES) {
                if (core.isInstalled(pkg, userID)) {
                    continue
                }
                val apkFile = File(cacheDir, fileName)
                downloadApk(GMS_RELEASE_BASE + fileName, apkFile)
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