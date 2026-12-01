package com.shipofagony.klippshell4creality

import android.content.SharedPreferences
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File

class PrinterStorageHelper(private val prefs: SharedPreferences) {

    fun getPrintersList(): JSONArray {
        return try {
            JSONArray(prefs.getString("printers_list", "[]"))
        } catch (e: Exception) {
            prefs.edit().putString("printers_list", "[]").apply()
            JSONArray()
        }
    }

    fun savePrinter(
        name: String,
        ip: String,
        port: String,
        model: String,
        defaultView: String,
        customImagePath: String = ""
    ): Boolean {
        val list = getPrintersList()
        return try {
            val obj = JSONObject()
                .put("name", name)
                .put("ip", ip)
                .put("port", port)
                .put("model", model)
                .put("defaultView", defaultView)
            if (customImagePath.isNotBlank()) {
                obj.put("customImagePath", customImagePath)
            }
            list.put(obj)
            prefs.edit().putString("printers_list", list.toString()).apply()
            true
        } catch (e: JSONException) {
            Log.e("KlippShell", "Error saving printer to storage", e)
            false
        }
    }

    fun updatePrinter(
        index: Int,
        name: String,
        ip: String,
        port: String,
        model: String,
        customImagePath: String? = null
    ): Boolean {
        return try {
            val arr = getPrintersList()
            if (index in 0 until arr.length()) {
                val obj = arr.getJSONObject(index)
                obj.put("name", name)
                obj.put("ip", ip)
                obj.put("port", port)
                obj.put("model", model)
                if (customImagePath != null) {
                    if (customImagePath.isNotBlank()) {
                        obj.put("customImagePath", customImagePath)
                    } else {
                        obj.remove("customImagePath")
                    }
                }
                prefs.edit().putString("printers_list", arr.toString()).apply()
                true
            } else false
        } catch (e: Exception) {
            Log.e("KlippShell", "Error updating printer", e)
            false
        }
    }

    fun updatePrinterView(index: Int, defaultView: String): Boolean {
        return try {
            val arr = getPrintersList()
            if (index in 0 until arr.length()) {
                arr.getJSONObject(index).put("defaultView", defaultView)
                prefs.edit().putString("printers_list", arr.toString()).apply()
                true
            } else false
        } catch (e: Exception) {
            Log.e("KlippShell", "Error updating printer view", e)
            false
        }
    }

    fun deletePrinter(index: Int): Boolean {
        return try {
            val currentArray = getPrintersList()
            val newList = JSONArray()
            for (j in 0 until currentArray.length()) {
                if (j != index) {
                    newList.put(currentArray.get(j))
                } else {
                    val removedPath = currentArray.optJSONObject(j)?.optString("customImagePath", "") ?: ""
                    if (removedPath.isNotBlank()) {
                        try {
                            val file = File(removedPath)
                            if (file.exists()) file.delete()
                        } catch (_: Exception) {}
                    }
                }
            }
            prefs.edit().putString("printers_list", newList.toString()).apply()
            true
        } catch (e: Exception) {
            Log.e("KlippShell", "Error deleting printer", e)
            false
        }
    }
}