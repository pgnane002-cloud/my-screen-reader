package com.example.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

sealed class UpdateUiState {
    data object Idle : UpdateUiState()
    data object Checking : UpdateUiState()
    data class UpToDate(val currentVersionCode: Long, val currentVersionName: String) : UpdateUiState()
    data class UpdateAvailable(
        val remoteVersionCode: Long,
        val tagName: String,
        val releaseNotes: String,
        val downloadUrl: String,
        val sizeBytes: Long
    ) : UpdateUiState()
    data class Downloading(val percent: Int) : UpdateUiState()
    data class ReadyToInstall(val apkFile: File) : UpdateUiState()
    data class NeedsInstallPermission(val apkFile: File) : UpdateUiState()
    data class Error(val message: String) : UpdateUiState()
}

/**
 * Checks GitHub Releases for newer MyScreenReader.apk builds,
 * downloads with spoken progress milestones (25%, 50%, 75%, 100%),
 * and launches Android's package installer via FileProvider.
 */
class AppUpdater(
    private val context: Context,
    private val ttsManager: TtsManager
) {
    companion object {
        const val LATEST_RELEASE_API =
            "https://api.github.com/repos/pgnane002-cloud/my-screen-reader/releases/latest"
        const val APK_ASSET_NAME = "MyScreenReader.apk"
    }

    private val appContext = context.applicationContext

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    fun getCurrentVersionInfo(): Pair<Long, String> {
        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.getPackageInfo(
                    appContext.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            }
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            code to (info.versionName ?: "1.0")
        }.getOrDefault(1L to "1.0")
    }

    private fun hasInternetConnection(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun checkForUpdate() {
        val (currentCode, currentName) = getCurrentVersionInfo()
        if (!hasInternetConnection()) {
            val msg = "No internet connection. Please connect to Wi-Fi or mobile data and try again."
            _state.value = UpdateUiState.Error(msg)
            ttsManager.speak(msg)
            return
        }

        _state.value = UpdateUiState.Checking
        ttsManager.speak("Checking for updates...")

        val result = withContext(Dispatchers.IO) {
            runCatching {
                val connection = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12_000
                    readTimeout = 12_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "MyScreenReader-Android/$currentName")
                }
                try {
                    val code = connection.responseCode
                    if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                        throw IllegalStateException("No published update releases found yet on GitHub.")
                    }
                    if (code !in 200..299) {
                        throw IllegalStateException("Could not reach update server. Error code $code.")
                    }
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    JSONObject(body)
                } finally {
                    connection.disconnect()
                }
            }
        }

        result.onSuccess { json ->
            val tagName = json.optString("tag_name", "").trim()
            val releaseNotes = json.optString("body", "").trim()
            val remoteCode = parseVersionCode(tagName, json.optString("name", ""))

            val assets = json.optJSONArray("assets")
            var apkUrl = ""
            var apkSize = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    if (name.equals(APK_ASSET_NAME, ignoreCase = true) ||
                        (apkUrl.isEmpty() && name.endsWith(".apk", ignoreCase = true))
                    ) {
                        apkUrl = asset.optString("browser_download_url", "")
                        apkSize = asset.optLong("size", 0L)
                        if (name.equals(APK_ASSET_NAME, ignoreCase = true)) break
                    }
                }
            }

            if (remoteCode > currentCode && apkUrl.isNotBlank()) {
                _state.value = UpdateUiState.UpdateAvailable(
                    remoteVersionCode = remoteCode,
                    tagName = tagName.ifBlank { "v$remoteCode" },
                    releaseNotes = releaseNotes,
                    downloadUrl = apkUrl,
                    sizeBytes = apkSize
                )
                ttsManager.speak(
                    "New version available: version $remoteCode. Tap Download and Install Update."
                )
            } else if (remoteCode > currentCode && apkUrl.isBlank()) {
                val msg = "New version $tagName was found, but $APK_ASSET_NAME is missing from the release."
                _state.value = UpdateUiState.Error(msg)
                ttsManager.speak(msg)
            } else {
                _state.value = UpdateUiState.UpToDate(currentCode, currentName)
                ttsManager.speak("You are up to date. Current version is $currentName, build $currentCode.")
            }
        }.onFailure { err ->
            val msg = when (err) {
                is UnknownHostException -> "No internet connection. Could not check for updates."
                is SocketTimeoutException -> "Update check timed out. Please try again."
                else -> err.message ?: "Could not check for updates. Please try again."
            }
            _state.value = UpdateUiState.Error(msg)
            ttsManager.speak(msg)
        }
    }

    suspend fun downloadAndInstall(update: UpdateUiState.UpdateAvailable) {
        if (!hasInternetConnection()) {
            val msg = "No internet connection. Download cancelled."
            _state.value = UpdateUiState.Error(msg)
            ttsManager.speak(msg)
            return
        }

        _state.value = UpdateUiState.Downloading(0)
        ttsManager.speak("Downloading update. Please wait.")

        var lastMilestone = 0
        val downloadResult = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(appContext.cacheDir, "updates").apply { mkdirs() }
                val targetFile = File(dir, APK_ASSET_NAME)
                if (targetFile.exists()) targetFile.delete()

                val connection = openFollowingRedirects(update.downloadUrl)
                try {
                    val code = connection.responseCode
                    if (code !in 200..299) {
                        throw IllegalStateException("Download failed with server error $code.")
                    }
                    val totalBytes = connection.contentLengthLong.takeIf { it > 0L } ?: update.sizeBytes
                    var downloaded = 0L

                    BufferedInputStream(connection.inputStream).use { input ->
                        FileOutputStream(targetFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                output.write(buffer, 0, read)
                                downloaded += read
                                if (totalBytes > 0L) {
                                    val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                    _state.value = UpdateUiState.Downloading(pct)
                                    val milestone = when {
                                        pct >= 100 -> 100
                                        pct >= 75 -> 75
                                        pct >= 50 -> 50
                                        pct >= 25 -> 25
                                        else -> 0
                                    }
                                    if (milestone > lastMilestone && milestone < 100) {
                                        lastMilestone = milestone
                                        ttsManager.speak("Download $milestone percent complete.")
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                } finally {
                    connection.disconnect()
                }
                if (!targetFile.exists() || targetFile.length() == 0L) {
                    throw IllegalStateException("Downloaded file is empty. Please try again.")
                }
                targetFile
            }
        }

        downloadResult.onSuccess { apkFile ->
            _state.value = UpdateUiState.Downloading(100)
            ttsManager.speak("Download 100 percent complete. Opening installer.")
            launchInstaller(apkFile)
        }.onFailure { err ->
            val msg = when (err) {
                is UnknownHostException -> "Internet disconnected during download. Please try again."
                is SocketTimeoutException -> "Download timed out. Please try again."
                else -> "Download failed: ${err.message ?: "unknown error"}."
            }
            _state.value = UpdateUiState.Error(msg)
            ttsManager.speak(msg)
        }
    }

    fun launchInstaller(apkFile: File) {
        if (!apkFile.exists()) {
            val msg = "Update file was removed. Please download again."
            _state.value = UpdateUiState.Error(msg)
            ttsManager.speak(msg)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !appContext.packageManager.canRequestPackageInstalls()
        ) {
            _state.value = UpdateUiState.NeedsInstallPermission(apkFile)
            ttsManager.speak(
                "Please allow MyScreenReader to install updates. Tap Open Install Permission, turn on the switch, then come back and tap Install Update."
            )
            return
        }

        _state.value = UpdateUiState.ReadyToInstall(apkFile)
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            appContext.startActivity(installIntent)
        }.onFailure {
            val msg = "Could not open Android installer on this phone."
            _state.value = UpdateUiState.Error(msg)
            ttsManager.speak(msg)
        }
    }

    fun openInstallUnknownAppsSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${appContext.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appContext.startActivity(intent) }
        }
    }

    private fun openFollowingRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "MyScreenReader-Android")
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 || code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect location missing during download.")
                }
                currentUrl = location
                redirects++
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects while downloading update.")
    }

    private fun parseVersionCode(tagName: String, releaseName: String): Long {
        val cleanTag = tagName.trim().removePrefix("v").removePrefix("V")
        cleanTag.toLongOrNull()?.let { return it }
        // Match first integer after v / build / version
        val regex = Regex("""(\d+)""")
        regex.find(cleanTag)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { return it }
        regex.find(releaseName)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { return it }
        return 0L
    }
}
