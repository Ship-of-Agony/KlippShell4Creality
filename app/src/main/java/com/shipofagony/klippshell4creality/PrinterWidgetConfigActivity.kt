@file:Suppress("DEPRECATION")

package com.shipofagony.klippshell4creality

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import org.json.JSONArray

class PrinterWidgetConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    private fun toPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE)
        super.onCreate(savedInstanceState)

        // Falls der Nutzer abbricht, wird kein leeres Widget angelegt
        setResult(Activity.RESULT_CANCELED)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val prefs = getSharedPreferences("KlippShellPrefs", Context.MODE_PRIVATE)
        val printers = try {
            JSONArray(prefs.getString("printers_list", "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }

        if (printers.length() == 0) {
            Toast.makeText(this, getString(R.string.widget_config_no_printers_error), Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_view, null)
        setContentView(dialogView)
        window?.setBackgroundDrawableResource(android.R.color.transparent)

        dialogView.findViewById<TextView>(R.id.tvDialogTitle)?.text =
            getString(R.string.widget_printer_config_title)

        val container = dialogView.findViewById<LinearLayout>(R.id.buttonContainer) ?: run {
            finish()
            return
        }

        fun addOptionButton(label: String, highlightGreen: Boolean, onClick: () -> Unit) {
            val btn = MaterialButton(this).apply {
                text = label
                isAllCaps = false
                textSize = 15f
                cornerRadius = 100
                isFocusable = true
                setPadding(toPx(16), toPx(14), toPx(16), toPx(14))
                if (highlightGreen) {
                    backgroundTintList = ColorStateList.valueOf(Color.parseColor("#4CAF50"))
                    setTextColor(Color.WHITE)
                } else {
                    backgroundTintList = ColorStateList.valueOf(Color.WHITE)
                    setTextColor(Color.parseColor("#1A1D20"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, toPx(6), 0, toPx(6))
                }
                setOnClickListener { onClick() }
            }
            container.addView(btn)
        }

        // Option 1: Alle verfügbaren Drucker
        addOptionButton(getString(R.string.widget_printer_all), true) {
            saveSelectionAndFinish("ALL")
        }

        // Option 2..N: Einzelne gespeicherte Drucker
        for (i in 0 until printers.length()) {
            val printer = printers.optJSONObject(i) ?: continue
            val name = printer.optString("name", getString(R.string.widget_printer_unknown))
            val ip = printer.optString("ip", "").trim()
            if (ip.isEmpty()) continue

            addOptionButton(name, false) {
                saveSelectionAndFinish(ip)
            }
        }
    }

    private fun saveSelectionAndFinish(filterValue: String) {
        val prefs = getSharedPreferences("KlippShellPrefs", Context.MODE_PRIVATE)
        prefs.edit().putString("widget_printer_filter_$appWidgetId", filterValue).apply()

        val appWidgetManager = AppWidgetManager.getInstance(this)
        PrinterWidgetProvider.updateAppWidget(this, appWidgetManager, appWidgetId)
        appWidgetManager.notifyAppWidgetViewDataChanged(intArrayOf(appWidgetId), R.id.widgetListView)

        val resultIntent = Intent().apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        }
        setResult(Activity.RESULT_OK, resultIntent)
        finish()
    }
}