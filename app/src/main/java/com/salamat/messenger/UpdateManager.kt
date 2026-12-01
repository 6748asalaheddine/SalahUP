package com.salamat.messenger

import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Forced in-app updater backed by GitHub Releases.
 *
 * On launch we query the latest release of [RELEASES_LATEST_URL]. If the remote
 * `tag_name` is numerically newer than the installed `versionName`, we show a
 * non-cancelable dialog, download the APK asset, and open the system installer
 * (no skip, no cancel). If GitHub is unreachable, we log and let the user in.
 */
object UpdateManager {

    const val RELEASES_LATEST_URL =
        "https://api.github.com/repos/6748asalaheddine/Salamat/releases/latest"

    private const val APP_NAME = "Salamat"
    private const val USER_AGENT = "Salamat-Android"
    private const val TAG = "SalamatUpdate"
    private const val APK_FILE_NAME = "salamat-update.apk"
    private const val FILE_PROVIDER_SUFFIX = ".fileprovider"

    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * Check for an update. [onProceed] is called on the main thread when the app
     * may continue (no update, check failed, or update was not forced). It is
     * NOT called when a forced update has been triggered.
     */
    fun check(activity: Activity, onProceed: () -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return

        val checking = showCheckingDialog(activity)

        val request = Request.Builder()
            .url(RELEASES_LATEST_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        http.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                // GitHub unreachable: log + proceed, never block forever.
                android.util.Log.e(TAG, "Update check failed: ${e.message}", e)
                proceed(activity, checking, onProceed)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { result ->
                    try {
                        if (!result.isSuccessful) {
                            android.util.Log.e(TAG, "Update check HTTP ${result.code}")
                            proceed(activity, checking, onProceed)
                            return@use
                        }
                        val raw = result.body?.string().orEmpty()
                        val json = JSONObject(raw)
                        val remoteTag = json.optString("tag_name").ifBlank { json.optString("name") }
                        val remoteVersion = normalizeVersion(remoteTag)
                        val apkUrl = findApkAssetUrl(json.optJSONArray("assets"))
                        val currentVersion = currentVersionName(activity)

                        if (remoteVersion.isNotBlank() &&
                            isRemoteNewer(remoteVersion, currentVersion) &&
                            !apkUrl.isNullOrBlank()
                        ) {
                            // Forced update: do not call onProceed.
                            main.post {
                                safeDismiss(checking)
                                if (activity.isFinishing || activity.isDestroyed) return@post
                                startForcedUpdate(activity, apkUrl!!)
                            }
                        } else {
                            android.util.Log.i(TAG, "No update. current=$currentVersion remote=$remoteVersion")
                            proceed(activity, checking, onProceed)
                        }
                    } catch (error: Exception) {
                        android.util.Log.e(TAG, "Update parse failed: ${error.message}", error)
                        proceed(activity, checking, onProceed)
                    }
                }
            }
        })
    }

    /* ------------------------------------------------------------ */
    /* Dialogs                                                      */
    /* ------------------------------------------------------------ */

    private fun showCheckingDialog(activity: Activity): AlertDialog {
        val progress = ProgressBar(activity).apply {
            isIndeterminate = true
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(APP_NAME)
            .setMessage(activity.getString(R.string.checking_updates))
            .setView(progress)
            .setCancelable(false)
            .create()
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
        return dialog
    }

    private fun startForcedUpdate(activity: Activity, apkUrl: String) {
        val padding = (24 * activity.resources.displayMetrics.density).toInt()

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            isIndeterminate = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val progressText = TextView(activity).apply {
            text = "0%"
            gravity = Gravity.CENTER
            setPadding(0, padding / 2, 0, 0)
        }
        container.addView(progressBar)
        container.addView(progressText)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(APP_NAME)
            .setMessage(activity.getString(R.string.update_available))
            .setView(container)
            .setCancelable(false)          // forced update: no skip/cancel
            .create()
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()

        downloadApk(activity, apkUrl, progressBar, progressText, dialog)
    }

    /* ------------------------------------------------------------ */
    /* Download                                                     */
    /* ------------------------------------------------------------ */

    private fun downloadApk(
        activity: Activity,
        url: String,
        progressBar: ProgressBar,
        progressText: TextView,
        dialog: AlertDialog
    ) {
        val target = File(activity.cacheDir, APK_FILE_NAME)
        try {
            if (target.exists()) target.delete()
        } catch (_: Exception) { /* ignore */ }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/octet-stream")
            .get()
            .build()

        http.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                android.util.Log.e(TAG, "APK download failed: ${e.message}", e)
                // Download failed. We are inside a forced update; keep dialog open
                // (cannot proceed to a stale app) but there's nothing to cancel.
                main.post { progressText.text = activity.getString(R.string.update_failed) }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { result ->
                    if (!result.isSuccessful) {
                        android.util.Log.e(TAG, "APK download HTTP ${result.code}")
                        main.post { progressText.text = activity.getString(R.string.update_failed) }
                        return@use
                    }
                    try {
                        val body = result.body ?: run {
                            main.post { progressText.text = activity.getString(R.string.update_failed) }
                            return@use
                        }
                        val total = body.contentLength()
                        body.byteStream().use { input ->
                            FileOutputStream(target).use { output ->
                                val buffer = ByteArray(16 * 1024)
                                var read: Int
                                var downloaded = 0L
                                while (input.read(buffer).also { read = it } != -1) {
                                    output.write(buffer, 0, read)
                                    downloaded += read
                                    val pct = if (total > 0) {
                                        ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                                    } else 0
                                    main.post {
                                        progressBar.progress = pct
                                        progressText.text = "$pct%"
                                    }
                                }
                                output.flush()
                            }
                        }
                        main.post {
                            progressBar.progress = 100
                            progressText.text = "100%"
                            safeDismiss(dialog)
                            openInstaller(activity, target)
                        }
                    } catch (error: Exception) {
                        android.util.Log.e(TAG, "APK save failed: ${error.message}", error)
                        main.post { progressText.text = activity.getString(R.string.update_failed) }
                    }
                }
            }
        })
    }

    /* ------------------------------------------------------------ */
    /* Install                                                      */
    /* ------------------------------------------------------------ */

    private fun openInstaller(activity: Activity, apkFile: File) {
        try {
            val authority = activity.packageName + FILE_PROVIDER_SUFFIX
            val uri = FileProvider.getUriForFile(activity, authority, apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(intent)
            // After installation the app is replaced and restarted; close now.
            activity.finishAffinity()
        } catch (error: Exception) {
            android.util.Log.e(TAG, "Cannot open installer: ${error.message}", error)
        }
    }

    /* ------------------------------------------------------------ */
    /* Helpers                                                      */
    /* ------------------------------------------------------------ */

    private fun proceed(activity: Activity, checking: AlertDialog, onProceed: () -> Unit) {
        main.post {
            safeDismiss(checking)
            if (activity.isFinishing || activity.isDestroyed) return@post
            onProceed()
        }
    }

    private fun safeDismiss(dialog: AlertDialog) {
        try {
            if (dialog.isShowing) dialog.dismiss()
        } catch (_: Exception) { /* ignore */ }
    }

    private fun currentVersionName(activity: Activity): String {
        return try {
            BuildConfig.VERSION_NAME.ifBlank {
                activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
            }
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME
        }
    }

    private fun findApkAssetUrl(assets: JSONArray?): String? {
        if (assets == null) return null
        // prefer a plain *.apk asset
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            val url = asset.optString("browser_download_url")
            if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) return url
        }
        return null
    }

    /** Strip a leading `v`/`V` and anything after a `-` (pre-release/build). */
    fun normalizeVersion(raw: String): String {
        var v = raw.trim()
        if (v.startsWith("v", ignoreCase = true)) v = v.substring(1).trim()
        val dash = v.indexOf('-')
        if (dash >= 0) v = v.substring(0, dash)
        val plus = v.indexOf('+')
        if (plus >= 0) v = v.substring(0, plus)
        return v.trim()
    }

    /**
     * Numeric semver-style compare. `1.0.1` < `1.0.2`, `1.0` < `1.0.1`.
     * Returns true if [remote] is strictly newer than [current].
     */
    fun isRemoteNewer(remote: String, current: String): Boolean {
        return compareVersions(normalizeVersion(remote), normalizeVersion(current)) > 0
    }

    /** Compare dotted numeric versions; missing parts count as 0. Returns -1/0/1. */
    fun compareVersions(a: String, b: String): Int {
        val pa = numericParts(a)
        val pb = numericParts(b)
        val len = maxOf(pa.size, pb.size)
        for (i in 0 until len) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }

    private fun numericParts(version: String): List<Int> {
        if (version.isBlank()) return listOf(0)
        return version.split('.').map { part ->
            val digits = part.takeWhile { it.isDigit() }
            digits.toIntOrNull() ?: 0
        }
    }
}
