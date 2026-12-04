package com.shipofagony.klippshell4creality

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Environment
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object GitHubProjectsHelper {

    private const val GITHUB_USER = "Ship-of-Agony"
    private const val GITHUB_PROFILE_URL = "https://github.com/$GITHUB_USER"
    private const val API_REPOS_URL = "https://api.github.com/users/$GITHUB_USER/repos?sort=updated&per_page=30"
    private const val CONNECT_TIMEOUT_MS = 8000
    private const val READ_TIMEOUT_MS = 10000

    data class GitHubRepo(
        val name: String,
        val description: String,
        val htmlUrl: String
    )

    data class GitHubAsset(
        val name: String,
        val downloadUrl: String,
        val sizeBytes: Long
    )

    data class GitHubRelease(
        val tagName: String,
        val title: String,
        val body: String,
        val assets: List<GitHubAsset>
    )

    /**
     * Prüft zuverlässig, ob die App auf einem Android TV läuft.
     */
    fun isAndroidTv(context: Context): Boolean {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return isTvMode || hasLeanback
    }

    /**
     * Prüft, ob aktuell das dunkle Thema aktiv ist.
     */
    private fun isDarkTheme(context: Context): Boolean {
        return (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    /**
     * Zentrale Einstiegsfunktion:
     * - Auf Android TV: Öffnet die schlanke, native GitHub-Projektliste (100 % D-Pad-tauglich).
     * - Auf Smartphone/Tablet: Öffnet direkt den externen Browser (Chrome etc.).
     */
    fun openProjectsOrBrowser(
        activity: AppCompatActivity,
        fallbackUrl: String = GITHUB_PROFILE_URL
    ) {
        if (isAndroidTv(activity)) {
            showTvProjectsDialog(activity)
        } else {
            openExternalBrowser(activity, fallbackUrl)
        }
    }

    private fun openExternalBrowser(context: Context, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            val msg = getSafeFormatString(
                context,
                "github_browser_not_found",
                "Kein Browser gefunden: %1\$s",
                url
            )
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Schritt 1: Native Projektliste für Android TV anzeigen.
     */
    private fun showTvProjectsDialog(activity: AppCompatActivity) {
        val container = createRootContainer(activity)
        val statusText = createBodyText(
            activity,
            getSafeFormatString(
                activity,
                "github_loading_projects",
                "Lade Projekte von GitHub (%1\$s)…",
                GITHUB_USER
            )
        )
        val progressBar = ProgressBar(activity).apply {
            isIndeterminate = true
            setPadding(0, dp(activity, 12), 0, dp(activity, 12))
        }
        container.addView(statusText)
        container.addView(progressBar)

        val scrollView = ScrollView(activity).apply {
            isScrollbarFadingEnabled = false
            addView(container)
        }

        val dialog = AlertDialog.Builder(activity)
            .setTitle(
                getSafeFormatString(
                    activity,
                    "github_projects_title",
                    "GitHub-Projekte (%1\$s)",
                    GITHUB_USER
                )
            )
            .setView(scrollView)
            .setNegativeButton(getSafeString(activity, "github_btn_close", "Schließen"), null)
            .create()

        dialog.show()

        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { fetchRepositories() }

            if (activity.isFinishing || activity.isDestroyed) return@launch
            container.removeAllViews()

            result.onSuccess { repos ->
                if (repos.isEmpty()) {
                    container.addView(
                        createBodyText(
                            activity,
                            getSafeString(activity, "github_no_projects", "Keine öffentlichen Projekte gefunden.")
                        )
                    )
                    return@onSuccess
                }

                val noDesc = getSafeString(activity, "github_no_description", "Keine Beschreibung hinterlegt.")
                var firstItem: View? = null
                repos.forEach { repo ->
                    val item = createFocusableCard(
                        context = activity,
                        title = repo.name,
                        subtitle = repo.description.ifBlank { noDesc }
                    ) {
                        showTvReleaseDialog(activity, repo)
                    }
                    if (firstItem == null) firstItem = item
                    container.addView(item)
                }
                firstItem?.requestFocus()
            }.onFailure { err ->
                val reason = err.localizedMessage
                    ?: getSafeString(activity, "github_error_no_connection", "Keine Verbindung")
                container.addView(
                    createBodyText(
                        activity,
                        getSafeFormatString(
                            activity,
                            "github_error_load_projects",
                            "Fehler beim Laden der Projekte:\n%1\$s",
                            reason
                        )
                    )
                )
            }
        }
    }

    /**
     * Schritt 2: Aktuelles Release & Download-Dateien eines Projekts anzeigen.
     */
    private fun showTvReleaseDialog(activity: AppCompatActivity, repo: GitHubRepo) {
        val container = createRootContainer(activity)
        val statusText = createBodyText(
            activity,
            getSafeFormatString(
                activity,
                "github_loading_release",
                "Lade aktuelles Release für %1\$s…",
                repo.name
            )
        )
        val progressBar = ProgressBar(activity).apply {
            isIndeterminate = true
            setPadding(0, dp(activity, 12), 0, dp(activity, 12))
        }
        container.addView(statusText)
        container.addView(progressBar)

        val scrollView = ScrollView(activity).apply {
            isScrollbarFadingEnabled = false
            addView(container)
        }

        val dialog = AlertDialog.Builder(activity)
            .setTitle(repo.name)
            .setView(scrollView)
            .setNegativeButton(getSafeString(activity, "github_btn_back", "Zurück"), null)
            .create()

        dialog.show()

        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { fetchLatestRelease(repo.name) }

            if (activity.isFinishing || activity.isDestroyed) return@launch
            container.removeAllViews()

            result.onSuccess { release ->
                if (release == null) {
                    container.addView(
                        createBodyText(
                            activity,
                            getSafeFormatString(
                                activity,
                                "github_no_release",
                                "Für %1\$s gibt es aktuell noch kein veröffentlichtes Release.",
                                repo.name
                            )
                        )
                    )
                    return@onSuccess
                }

                val versionColor = if (isDarkTheme(activity)) {
                    Color.parseColor("#4FC3F7")
                } else {
                    Color.parseColor("#0277BD")
                }

                val versionHeader = TextView(activity).apply {
                    text = getSafeFormatString(
                        activity,
                        "github_current_version",
                        "Aktuelle Version: %1\$s",
                        release.tagName
                    )
                    setTextColor(versionColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, 0, 0, dp(activity, 8))
                }
                container.addView(versionHeader)

                if (release.body.isNotBlank()) {
                    val notes = createBodyText(activity, release.body.take(800))
                    notes.setPadding(0, 0, 0, dp(activity, 12))
                    container.addView(notes)
                }

                if (release.assets.isEmpty()) {
                    container.addView(
                        createBodyText(
                            activity,
                            getSafeString(activity, "github_no_assets", "Keine Download-Dateien im Release enthalten.")
                        )
                    )
                    return@onSuccess
                }

                var firstButton: View? = null
                release.assets.forEach { asset ->
                    val sizeLabel = formatFileSize(activity, asset.sizeBytes)
                    val actionHint = if (asset.name.endsWith(".apk", ignoreCase = true)) {
                        getSafeFormatString(
                            activity,
                            "github_download_and_install",
                            "Herunterladen & installieren (%1\$s)",
                            sizeLabel
                        )
                    } else {
                        getSafeFormatString(
                            activity,
                            "github_download_file",
                            "Herunterladen (%1\$s)",
                            sizeLabel
                        )
                    }

                    val card = createFocusableCard(
                        context = activity,
                        title = "⬇ ${asset.name}",
                        subtitle = actionHint
                    ) {
                        startAssetDownload(activity, asset)
                    }
                    if (firstButton == null) firstButton = card
                    container.addView(card)
                }
                firstButton?.requestFocus()
            }.onFailure { err ->
                val reason = err.localizedMessage
                    ?: getSafeString(activity, "github_error_unknown", "Unbekannter Fehler")
                container.addView(
                    createBodyText(
                        activity,
                        getSafeFormatString(
                            activity,
                            "github_error_load_release",
                            "Release konnte nicht geladen werden:\n%1\$s",
                            reason
                        )
                    )
                )
            }
        }
    }

    /**
     * Schritt 3: Datei im Hintergrund herunterladen (ohne Speicher-Berechtigung).
     */
    private fun startAssetDownload(activity: AppCompatActivity, asset: GitHubAsset) {
        val container = createRootContainer(activity)
        val progressText = createBodyText(
            activity,
            getSafeFormatString(
                activity,
                "github_downloading_progress",
                "Lade %1\$s herunter… (%2\$d %%)",
                asset.name,
                0
            )
        )
        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(activity, 12)
            }
        }
        container.addView(progressText)
        container.addView(progressBar)

        val progressDialog = AlertDialog.Builder(activity)
            .setTitle(getSafeString(activity, "github_download_title", "Download"))
            .setView(container)
            .setCancelable(false)
            .create()

        progressDialog.show()

        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                downloadAsset(activity, asset) { percent ->
                    activity.runOnUiThread {
                        if (percent >= 0) {
                            progressBar.isIndeterminate = false
                            progressBar.progress = percent
                            progressText.text = getSafeFormatString(
                                activity,
                                "github_downloading_progress",
                                "Lade %1\$s herunter… (%2\$d %%)",
                                asset.name,
                                percent
                            )
                        } else {
                            progressBar.isIndeterminate = true
                            progressText.text = getSafeFormatString(
                                activity,
                                "github_downloading_indeterminate",
                                "Lade %1\$s herunter…",
                                asset.name
                            )
                        }
                    }
                }
            }

            if (activity.isFinishing || activity.isDestroyed) return@launch
            progressDialog.dismiss()

            val okLabel = getSafeString(activity, "github_btn_ok", "OK")

            result.onSuccess { file ->
                if (file.name.endsWith(".apk", ignoreCase = true)) {
                    launchApkInstaller(activity, file)
                } else {
                    AlertDialog.Builder(activity)
                        .setTitle(getSafeString(activity, "github_download_complete_title", "Download abgeschlossen"))
                        .setMessage(
                            getSafeFormatString(
                                activity,
                                "github_download_saved_at",
                                "Gespeichert unter:\n%1\$s",
                                file.absolutePath
                            )
                        )
                        .setPositiveButton(okLabel, null)
                        .show()
                }
            }.onFailure { err ->
                val reason = err.localizedMessage
                    ?: getSafeString(
                        activity,
                        "github_error_download_unknown",
                        "Unbekannter Fehler beim Herunterladen."
                    )
                AlertDialog.Builder(activity)
                    .setTitle(getSafeString(activity, "github_download_failed_title", "Download fehlgeschlagen"))
                    .setMessage(reason)
                    .setPositiveButton(okLabel, null)
                    .show()
            }
        }
    }

    private fun launchApkInstaller(context: Context, apkFile: File) {
        try {
            val authority = "${context.packageName}.provider"
            val apkUri = FileProvider.getUriForFile(context, authority, apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            AlertDialog.Builder(context)
                .setTitle(getSafeString(context, "github_apk_downloaded_title", "APK heruntergeladen"))
                .setMessage(
                    getSafeFormatString(
                        context,
                        "github_apk_launch_fallback",
                        "Die Datei wurde gespeichert, konnte aber nicht direkt gestartet werden.\n\nPfad:\n%1\$s",
                        apkFile.absolutePath
                    )
                )
                .setPositiveButton(getSafeString(context, "github_btn_ok", "OK"), null)
                .show()
        }
    }

    // --- Schlanke Netzwerk-Helfer (reine Android-Bordmittel) ---

    private fun fetchRepositories(): Result<List<GitHubRepo>> {
        return runCatching {
            val jsonStr = httpGet(API_REPOS_URL)
            val array = JSONArray(jsonStr)
            val repos = mutableListOf<GitHubRepo>()

            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                if (obj.optBoolean("fork", false)) continue
                repos.add(
                    GitHubRepo(
                        name = obj.optString("name", "Unnamed"),
                        description = obj.optString("description", "").takeIf { it != "null" } ?: "",
                        htmlUrl = obj.optString("html_url", GITHUB_PROFILE_URL)
                    )
                )
            }
            repos
        }
    }

    private fun fetchLatestRelease(repoName: String): Result<GitHubRelease?> {
        return runCatching {
            val url = "https://api.github.com/repos/$GITHUB_USER/$repoName/releases/latest"
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "KlippShell4Creality")
            }

            try {
                if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) {
                    return@runCatching null
                }
                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException("HTTP ${connection.responseCode}")
                }
                val jsonStr = connection.inputStream.bufferedReader().use { it.readText() }
                val obj = JSONObject(jsonStr)
                val assetsArray = obj.optJSONArray("assets") ?: JSONArray()
                val assets = mutableListOf<GitHubAsset>()

                for (i in 0 until assetsArray.length()) {
                    val assetObj = assetsArray.getJSONObject(i)
                    val downloadUrl = assetObj.optString("browser_download_url", "")
                    if (downloadUrl.isNotBlank()) {
                        assets.add(
                            GitHubAsset(
                                name = assetObj.optString("name", "download"),
                                downloadUrl = downloadUrl,
                                sizeBytes = assetObj.optLong("size", 0L)
                            )
                        )
                    }
                }

                GitHubRelease(
                    tagName = obj.optString("tag_name", "Release"),
                    title = obj.optString("name", ""),
                    body = obj.optString("body", "").takeIf { it != "null" } ?: "",
                    assets = assets
                )
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun downloadAsset(
        context: Context,
        asset: GitHubAsset,
        onProgress: (Int) -> Unit
    ): Result<File> {
        return runCatching {
            val targetDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            if (!targetDir.exists()) targetDir.mkdirs()

            val safeName = asset.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val targetFile = File(targetDir, safeName)

            val connection = (URL(asset.downloadUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = 30000
                setRequestProperty("User-Agent", "KlippShell4Creality")
            }

            try {
                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException("HTTP ${connection.responseCode}")
                }

                val totalBytes = if (asset.sizeBytes > 0) asset.sizeBytes else connection.contentLengthLong
                var downloaded = 0L
                val buffer = ByteArray(8192)

                connection.inputStream.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        var bytesRead: Int
                        var lastReported = -1
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            downloaded += bytesRead
                            if (totalBytes > 0) {
                                val percent = ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100)
                                if (percent != lastReported) {
                                    lastReported = percent
                                    onProgress(percent)
                                }
                            } else if (lastReported != -2) {
                                lastReported = -2
                                onProgress(-1)
                            }
                        }
                    }
                }
                targetFile
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun httpGet(urlString: String): String {
        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "KlippShell4Creality")
        }
        return try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    // --- D-Pad-optimierte TV-UI-Helfer & String-Ressourcen ---

    private fun createRootContainer(context: Context): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(context, 16)
            setPadding(pad, dp(context, 8), pad, dp(context, 8))
        }
    }

    private fun createBodyText(context: Context, text: String): TextView {
        val textColor = if (isDarkTheme(context)) {
            Color.parseColor("#E0E0E0")
        } else {
            Color.parseColor("#212121")
        }
        return TextView(context).apply {
            this.text = text
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
    }

    private fun createFocusableCard(
        context: Context,
        title: String,
        subtitle: String,
        onClick: () -> Unit
    ): LinearLayout {
        val normalBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, 12).toFloat()
            setColor(Color.parseColor("#242933"))
            setStroke(dp(context, 1), Color.parseColor("#3A4252"))
        }

        val focusedBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, 12).toFloat()
            setColor(Color.parseColor("#2E3748"))
            setStroke(dp(context, 2), Color.parseColor("#4FC3F7"))
        }

        val selector = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focusedBg)
            addState(intArrayOf(android.R.attr.state_pressed), focusedBg)
            addState(intArrayOf(), normalBg)
        }

        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            background = selector
            gravity = Gravity.CENTER_VERTICAL

            val padH = dp(context, 14)
            val padV = dp(context, 10)
            setPadding(padH, padV, padH, padV)

            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(context, 10)
            }

            addView(
                TextView(context).apply {
                    text = title
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setTypeface(null, Typeface.BOLD)
                }
            )

            addView(
                TextView(context).apply {
                    text = subtitle
                    setTextColor(Color.parseColor("#B0BEC5"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(0, dp(context, 3), 0, 0)
                }
            )

            setOnClickListener { onClick() }
        }
    }

    private fun formatFileSize(context: Context, bytes: Long): String {
        if (bytes <= 0L) {
            return getSafeString(context, "github_size_unknown", "Größe unbekannt")
        }
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(Locale.getDefault(), "%.1f MB", mb)
        } else {
            val kb = bytes / 1024.0
            String.format(Locale.getDefault(), "%.0f KB", kb)
        }
    }

    private fun getSafeString(context: Context, key: String, fallback: String): String {
        return try {
            val id = context.resources.getIdentifier(key, "string", context.packageName)
            if (id != 0) context.getString(id) else fallback
        } catch (_: Exception) {
            fallback
        }
    }

    private fun getSafeFormatString(
        context: Context,
        key: String,
        fallback: String,
        vararg args: Any
    ): String {
        return try {
            val id = context.resources.getIdentifier(key, "string", context.packageName)
            if (id != 0) context.getString(id, *args) else String.format(Locale.getDefault(), fallback, *args)
        } catch (_: Exception) {
            String.format(Locale.getDefault(), fallback, *args)
        }
    }

    private fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }
}