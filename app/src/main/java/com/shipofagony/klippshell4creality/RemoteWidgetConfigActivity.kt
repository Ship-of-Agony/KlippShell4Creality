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

class RemoteWidgetConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    private fun toPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE)
        super.onCreate(savedInstanceState)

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
        val jsonStr = prefs.getString("printers_list", "[]") ?: "[]"
        val printerArray = try { JSONArray(jsonStr) } catch (_: Exception) { JSONArray() }

        if (printerArray.length() == 0) {
            showNoPrintersToast()
            finish()
            return
        }

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_view, null)
        setContentView(dialogView)
        window?.setBackgroundDrawableResource(android.R.color.transparent)

        dialogView.findViewById<TextView>(R.id.tvDialogTitle)?.text =
            getString(R.string.widget_remote_config_title)

        val container = dialogView.findViewById<LinearLayout>(R.id.buttonContainer) ?: run {
            finish()
            return
        }

        val savedTvIp = prefs.getString("last_master_tv_ip", "") ?: ""

        for (i in 0 until printerArray.length()) {
            val obj = printerArray.optJSONObject(i) ?: continue
            val name = obj.optString("name", getString(R.string.widget_printer_unknown))

            val btn = MaterialButton(this).apply {
                text = name
                isAllCaps = false
                textSize = 15f
                cornerRadius = 100
                isFocusable = true
                setPadding(toPx(16), toPx(14), toPx(16), toPx(14))
                backgroundTintList = ColorStateList.valueOf(Color.WHITE)
                setTextColor(Color.parseColor("#1A1D20"))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, toPx(6), 0, toPx(6))
                }

                setOnClickListener {
                    // Speichert die echte TV-Master-IP (falls bekannt) und den reinen Druckernamen
                    prefs.edit()
                        .putString("widget_remote_ip_$appWidgetId", savedTvIp)
                        .putString("widget_remote_name_$appWidgetId", name)
                        .apply()

                    val appWidgetManager = AppWidgetManager.getInstance(this@RemoteWidgetConfigActivity)
                    RemoteWidgetProvider.updateAppWidget(this@RemoteWidgetConfigActivity, appWidgetManager, appWidgetId)

                    val resultValue = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    setResult(Activity.RESULT_OK, resultValue)
                    finish()
                }
            }
            container.addView(btn)
        }
    }

    private fun showNoPrintersToast() {
        Toast.makeText(this, getString(R.string.widget_config_no_printers_error), Toast.LENGTH_LONG).show()
    }
}