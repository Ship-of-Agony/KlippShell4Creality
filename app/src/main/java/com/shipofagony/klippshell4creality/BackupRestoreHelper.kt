package com.shipofagony.klippshell4creality

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BackupRestoreHelper(private val context: Context) {

    data class ExportResult(
        val success: Boolean,
        val displayPath: String = "",
        val errorMessage: String? = null
    )

    data class ImportResult(
        val success: Boolean,
        val printerCount: Int = 0,
        val errorMessage: String? = null
    )

    companion object {
        private const val TAG = "KlippShellBackup"
        const val BACKUP_SUBFOLDER = "KlippShell"
        const val BACKUP_FILENAME = "klippshell_backup.json"
        private const val BACKUP_VERSION = 1
        private const val PREFS_NAME = "KlippShellPrefs"
        private const val MAX_IMAGE_BYTES = 512 * 1024 // 512 KB Sicherheitsgrenze pro Bild

        private val EXCLUDED_EXACT_KEYS = setOf(
            "printers_list",
            "tv_launcher_channel_id",
            "tv_launcher_program_id",
            "app_manually_exited",
            "last_known_online_state",
            "last_seen_version_code",
            "has_shown_permissions",
            "has_seen_welcome_tile"
        )

        private val EXCLUDED_PREFIXES = listOf(
            "notified_",
            "widget_printer_filter_"
        )
    }

    private fun shouldExportPrefKey(key: String): Boolean {
        if (key in EXCLUDED_EXACT_KEYS) return false
        return EXCLUDED_PREFIXES.none { key.startsWith(it) }
    }

    /**
     * Prüft, ob die App vollen Dateizugriff auf Download/KlippShell hat.
     */
    fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val readOk = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            val writeOk = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            readOk && writeOk
        }
    }

    /**
     * Einheitlicher Backup-Ordner auf allen Geräten: /sdcard/Download/KlippShell
     */
    @Suppress("DEPRECATION")
    fun getBackupDir(): File {
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = File(downloadsDir, BACKUP_SUBFOLDER)
        if (!dir.exists()) {
            try {
                dir.mkdirs()
            } catch (e: Exception) {
                Log.w(TAG, "Backup-Ordner konnte nicht erstellt werden: ${e.message}")
            }
        }
        return dir
    }

    fun listBackupFiles(): List<File> {
        val dir = getBackupDir()
        val files = dir.listFiles { file ->
            file.isFile && file.name.endsWith(".json", ignoreCase = true)
        } ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }
    }

    fun clearCustomPrinterImages() {
        try {
            val dir = File(context.filesDir, "printer_images")
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles()?.forEach { file ->
                    try {
                        file.delete()
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Fehler beim Löschen eigener Druckerbilder: ${e.message}")
        }
    }

    fun exportBackupJson(): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storageHelper = PrinterStorageHelper(prefs)
        val sourcePrinters = storageHelper.getPrintersList()
        val exportedPrinters = JSONArray()

        for (i in 0 until sourcePrinters.length()) {
            val src = sourcePrinters.optJSONObject(i) ?: continue
            val copy = JSONObject(src.toString())
            val customPath = copy.optString("customImagePath", "").trim()
            if (customPath.isNotEmpty()) {
                try {
                    val imgFile = File(customPath)
                    if (imgFile.exists() && imgFile.isFile && imgFile.length() in 1..MAX_IMAGE_BYTES) {
                        val bytes = imgFile.readBytes()
                        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        copy.put("customImageBase64", encoded)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Eigenes Druckerbild konnte nicht eingebettet werden: ${e.message}")
                }
            }
            exportedPrinters.put(copy)
        }

        val settingsObj = JSONObject()
        prefs.all.forEach { (key, value) ->
            if (!shouldExportPrefKey(key) || value == null) return@forEach
            val entry = JSONObject()
            when (value) {
                is Boolean -> {
                    entry.put("type", "boolean")
                    entry.put("value", value)
                    settingsObj.put(key, entry)
                }
                is Int -> {
                    entry.put("type", "int")
                    entry.put("value", value)
                    settingsObj.put(key, entry)
                }
                is Long -> {
                    entry.put("type", "long")
                    entry.put("value", value)
                    settingsObj.put(key, entry)
                }
                is Float -> {
                    entry.put("type", "float")
                    entry.put("value", value.toDouble())
                    settingsObj.put(key, entry)
                }
                is String -> {
                    entry.put("type", "string")
                    entry.put("value", value)
                    settingsObj.put(key, entry)
                }
            }
        }

        val root = JSONObject().apply {
            put("app", "KlippShell4Creality")
            put("version", BACKUP_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("printers", exportedPrinters)
            put("settings", settingsObj)
        }

        return root.toString(2)
    }

    /**
     * Speichert das Backup mit Zeitstempel direkt in Download/KlippShell/.
     * Nutzt direkten Dateizugriff (wenn Berechtigung erteilt) oder MediaStore.Downloads (Android 10+).
     */
    fun exportToTimestampedBackup(): ExportResult {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val fileName = "klippshell_backup_$stamp.json"
        val json = exportBackupJson()

        // 1. Direkter Dateizugriff (Android 7-9 oder Android 11+ mit MANAGE_EXTERNAL_STORAGE)
        if (hasStoragePermission()) {
            try {
                val dir = getBackupDir()
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                file.writeText(json, Charsets.UTF_8)
                return ExportResult(success = true, displayPath = file.absolutePath)
            } catch (e: Exception) {
                Log.w(TAG, "Direkter Backup-Export fehlgeschlagen, versuche MediaStore: ${e.message}")
            }
        }

        // 2. MediaStore.Downloads (Android 10+ ohne spezielle Berechtigung)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$BACKUP_SUBFOLDER"
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }

                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return ExportResult(false, errorMessage = "MediaStore insert failed")

                resolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: return ExportResult(false, errorMessage = "OutputStream null")

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)

                ExportResult(
                    success = true,
                    displayPath = "${getBackupDir().absolutePath}/$fileName"
                )
            } catch (e: Exception) {
                Log.e(TAG, "MediaStore Backup-Export fehlgeschlagen", e)
                ExportResult(false, errorMessage = e.message)
            }
        }

        return ExportResult(false, errorMessage = "Storage permission required")
    }

    fun exportToUri(uri: Uri): Boolean {
        return try {
            val json = exportBackupJson()
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return false
            true
        } catch (e: Exception) {
            Log.e(TAG, "Backup-Export über URI fehlgeschlagen", e)
            false
        }
    }

    fun importFromUri(uri: Uri): ImportResult {
        return try {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            } ?: return ImportResult(false, errorMessage = "Empty stream")
            importBackupJson(raw)
        } catch (e: Exception) {
            Log.e(TAG, "Backup-Import über URI fehlgeschlagen", e)
            ImportResult(false, errorMessage = e.message)
        }
    }

    fun importFromFile(file: File): ImportResult {
        return try {
            if (!file.exists() || !file.isFile) {
                return ImportResult(false, errorMessage = "File not found: ${file.absolutePath}")
            }
            val raw = file.readText(Charsets.UTF_8)
            importBackupJson(raw)
        } catch (e: Exception) {
            Log.e(TAG, "Backup-Import aus Datei fehlgeschlagen", e)
            ImportResult(false, errorMessage = e.message)
        }
    }

    fun importBackupJson(rawJson: String): ImportResult {
        return try {
            val root = JSONObject(rawJson.trim())
            val hasPrinters = root.has("printers")
            val hasSettings = root.has("settings")
            if (!hasPrinters && !hasSettings) {
                return ImportResult(false, errorMessage = "Invalid backup format")
            }

            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val editor = prefs.edit()
            var importedPrintersCount = 0

            if (hasPrinters) {
                val printersArr = root.optJSONArray("printers") ?: JSONArray()
                val restoredPrinters = JSONArray()
                val imagesDir = File(context.filesDir, "printer_images")

                for (i in 0 until printersArr.length()) {
                    val src = printersArr.optJSONObject(i) ?: continue
                    val cleanObj = JSONObject(src.toString())
                    val base64Image = cleanObj.optString("customImageBase64", "").trim()
                    cleanObj.remove("customImageBase64")

                    var finalImagePath = ""
                    if (base64Image.isNotEmpty()) {
                        try {
                            val bytes = Base64.decode(base64Image, Base64.DEFAULT)
                            if (bytes.isNotEmpty() && bytes.size <= MAX_IMAGE_BYTES) {
                                if (!imagesDir.exists()) imagesDir.mkdirs()
                                val outFile = File(imagesDir, "printer_import_${System.currentTimeMillis()}_$i.jpg")
                                FileOutputStream(outFile).use { it.write(bytes) }
                                finalImagePath = outFile.absolutePath
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Eingebettetes Bild konnte nicht wiederhergestellt werden: ${e.message}")
                        }
                    } else {
                        val existingPath = cleanObj.optString("customImagePath", "").trim()
                        if (existingPath.isNotEmpty() && File(existingPath).exists()) {
                            finalImagePath = existingPath
                        }
                    }

                    if (finalImagePath.isNotEmpty()) {
                        cleanObj.put("customImagePath", finalImagePath)
                    } else {
                        cleanObj.remove("customImagePath")
                    }

                    restoredPrinters.put(cleanObj)
                    importedPrintersCount++
                }

                editor.putString("printers_list", restoredPrinters.toString())
                if (importedPrintersCount > 0) {
                    editor.putBoolean("has_seen_welcome_tile", true)
                }
            }

            if (hasSettings) {
                val settingsObj = root.optJSONObject("settings")
                if (settingsObj != null) {
                    val keys = settingsObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        if (!shouldExportPrefKey(key)) continue
                        val entry = settingsObj.optJSONObject(key) ?: continue
                        when (entry.optString("type", "")) {
                            "boolean" -> editor.putBoolean(key, entry.optBoolean("value", false))
                            "int" -> editor.putInt(key, entry.optInt("value", 0))
                            "long" -> editor.putLong(key, entry.optLong("value", 0L))
                            "float" -> editor.putFloat(key, entry.optDouble("value", 0.0).toFloat())
                            "string" -> editor.putString(key, entry.optString("value", ""))
                        }
                    }
                }
            }

            editor.commit()
            ImportResult(success = true, printerCount = importedPrintersCount)
        } catch (e: Exception) {
            Log.e(TAG, "Fehler beim Parsen der Backup-Datei", e)
            ImportResult(false, errorMessage = e.message)
        }
    }
}