package io.solidcraft.apk

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class GitHubUpdater(private val activity: Activity) {

    private val executor = Executors.newSingleThreadExecutor()

    data class ReleaseInfo(
        val version: String,
        val notes: String,
        val apkName: String,
        val downloadUrl: String,
        val sizeBytes: Long
    )

    fun checkForUpdates(silent: Boolean) {
        executor.execute {
            try {
                val release = fetchLatestRelease()
                if (release == null) {
                    if (!silent) {
                        activity.runOnUiThread {
                            Toast.makeText(activity, "No releases found on GitHub.", Toast.LENGTH_SHORT).show()
                        }
                    }
                    return@execute
                }

                val current = BuildConfig.VERSION_NAME
                if (isNewerVersion(release.version, current)) {
                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            showUpdateDialog(release, current)
                        }
                    }
                } else if (!silent) {
                    activity.runOnUiThread {
                        Toast.makeText(
                            activity,
                            "APK solidcraft v$current is up to date.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } catch (_: Exception) {
                if (!silent) {
                    activity.runOnUiThread {
                        Toast.makeText(
                            activity,
                            "Update check failed (offline or GitHub unreachable).",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
    }

    private fun fetchLatestRelease(): ReleaseInfo? {
        val apiUrl = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest"
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "APK-solidcraft/${BuildConfig.VERSION_NAME}")
        }
        return try {
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name", "").trim()
            val version = tag.removePrefix("v").removePrefix("V")
            if (version.isBlank()) return null

            val notes = json.optString("body", "").trim()
            val assets = json.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    val url = asset.optString("browser_download_url", "")
                    val size = asset.optLong("size", 0L)
                    if (url.isNotBlank()) {
                        return ReleaseInfo(version, notes, name, url, size)
                    }
                }
            }
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun showUpdateDialog(release: ReleaseInfo, currentVersion: String) {
        val sizeMb = if (release.sizeBytes > 0) {
            String.format("%.1f MB", release.sizeBytes / (1024.0 * 1024.0))
        } else {
            ""
        }
        val summary = buildString {
            append("New version v${release.version} is available (current: v$currentVersion).")
            if (sizeMb.isNotEmpty()) append("\nSize: $sizeMb")
            if (release.notes.isNotBlank()) {
                append("\n\n")
                append(release.notes.take(600))
            }
        }

        AlertDialog.Builder(activity)
            .setTitle("Update Available")
            .setMessage(summary)
            .setPositiveButton("Update Now") { _, _ ->
                downloadAndInstall(release)
            }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun downloadAndInstall(release: ReleaseInfo) {
        val cancelled = AtomicBoolean(false)

        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val statusText = TextView(activity).apply {
            text = "Downloading ${release.apkName}..."
        }
        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = release.sizeBytes <= 0
            max = 100
        }
        container.addView(statusText)
        container.addView(progressBar)

        val dialog = AlertDialog.Builder(activity)
            .setTitle("Downloading Update v${release.version}")
            .setView(container)
            .setCancelable(false)
            .setNegativeButton("Cancel") { _, _ ->
                cancelled.set(true)
            }
            .show()

        executor.execute {
            val updatesDir = File(activity.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(updatesDir, "update-${release.version}.apk")
            try {
                // Clean older update APKs
                updatesDir.listFiles()?.forEach { if (it != outFile) it.delete() }

                val conn = (URL(release.downloadUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", "APK-solidcraft/${BuildConfig.VERSION_NAME}")
                }
                conn.connect()
                if (conn.responseCode !in 200..299) {
                    throw RuntimeException("HTTP ${conn.responseCode}")
                }

                val total = if (conn.contentLengthLong > 0) conn.contentLengthLong else release.sizeBytes
                var downloaded = 0L
                val buf = ByteArray(64 * 1024)

                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        var lastUpdateMs = 0L
                        while (true) {
                            if (cancelled.get()) {
                                outFile.delete()
                                return@execute
                            }
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastUpdateMs > 120L) {
                                lastUpdateMs = now
                                val dlMb = downloaded / (1024.0 * 1024.0)
                                val totMb = total / (1024.0 * 1024.0)
                                val pct = if (total > 0) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else 0
                                activity.runOnUiThread {
                                    if (total > 0) {
                                        progressBar.isIndeterminate = false
                                        progressBar.progress = pct
                                        statusText.text = String.format("%.1f / %.1f MB (%d%%)", dlMb, totMb, pct)
                                    } else {
                                        statusText.text = String.format("%.1f MB downloaded...", dlMb)
                                    }
                                }
                            }
                        }
                    }
                }
                conn.disconnect()

                activity.runOnUiThread {
                    dialog.dismiss()
                    installApk(outFile)
                }
            } catch (e: Exception) {
                outFile.delete()
                if (!cancelled.get()) {
                    activity.runOnUiThread {
                        dialog.dismiss()
                        Toast.makeText(activity, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun installApk(apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            AlertDialog.Builder(activity)
                .setTitle("Allow App Updates")
                .setMessage("Please allow \"APK solidcraft\" to install updates from this source, then tap Update again.")
                .setPositiveButton("Open Settings") { _, _ ->
                    val intent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}")
                    )
                    activity.startActivity(intent)
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        val uri = FileProvider.getUriForFile(
            activity,
            "${activity.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activity.startActivity(intent)
    }

    companion object {
        internal fun isNewerVersion(remote: String, current: String): Boolean {
            val rParts = remote.split(".", "-").mapNotNull { it.toIntOrNull() }
            val cParts = current.split(".", "-").mapNotNull { it.toIntOrNull() }
            val maxLen = maxOf(rParts.size, cParts.size)
            for (i in 0 until maxLen) {
                val r = rParts.getOrElse(i) { 0 }
                val c = cParts.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }
    }
}
