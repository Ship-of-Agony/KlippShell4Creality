package com.shipofagony.klippshell4creality

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

class PrinterWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        return PrinterWidgetFactory(applicationContext, appWidgetId)
    }
}

class PrinterWidgetFactory(
    private val context: Context,
    private val appWidgetId: Int
) : RemoteViewsService.RemoteViewsFactory {

    private var printerList = mutableListOf<JSONObject>()
    private var statusMap = mutableMapOf<String, PrinterInfoHelper.WidgetLiveSummary>()
    private val infoHelper = PrinterInfoHelper(CoroutineScope(Dispatchers.IO), context.applicationContext)

    private val slotContainerIds = intArrayOf(
        R.id.llWidgetSlot0,
        R.id.llWidgetSlot1,
        R.id.llWidgetSlot2,
        R.id.llWidgetSlot3,
        R.id.llWidgetSlot4
    )
    private val slotDotIds = intArrayOf(
        R.id.ivWidgetSlotDot0,
        R.id.ivWidgetSlotDot1,
        R.id.ivWidgetSlotDot2,
        R.id.ivWidgetSlotDot3,
        R.id.ivWidgetSlotDot4
    )
    private val slotMatIds = intArrayOf(
        R.id.tvWidgetSlotMat0,
        R.id.tvWidgetSlotMat1,
        R.id.tvWidgetSlotMat2,
        R.id.tvWidgetSlotMat3,
        R.id.tvWidgetSlotMat4
    )
    private val slotDividerIds = intArrayOf(
        R.id.vWidgetSlotDiv1,
        R.id.vWidgetSlotDiv2,
        R.id.vWidgetSlotDiv3,
        R.id.vWidgetSlotDiv4
    )

    private fun cleanPrintObjectName(rawFilename: String): String {
        if (rawFilename.isBlank()) return ""
        var name = rawFilename.substringAfterLast('/').substringAfterLast('\\').trim()

        // 1. G-Code-Endung entfernen
        name = name.replace(Regex("\\.(gcode|gco|g)$", RegexOption.IGNORE_CASE), "")

        // 2. Falls .stl / .3mf / .obj im Namen vorkommt (auch vor Unterstrichen wie Modell1.stl_pla), ab dort abschneiden
        val meshExtMatch = Regex("\\.(stl|3mf|obj)(?=$|[^a-zA-Z0-9]|_)", RegexOption.IGNORE_CASE).find(name)
        if (meshExtMatch != null && meshExtMatch.range.first > 0) {
            name = name.substring(0, meshExtMatch.range.first)
        }

        // 3. Typische Slicer-Anhänge (Material, Zeit, Schichthöhe, Düse, Drucker) ab dem ersten Tag abschneiden
        val slicerTagRegex = Regex(
            "(?:[\\s_\\-]+)(?:(?:hyper[\\s_\\-]*)?(?:pla|petg|abs|asa|tpu|tpe|pa\\d*|nylon|pc|hips|pva|pet)(?:[\\s_\\-]*(?:cf|gf|silk|matte|plus|pro|hf|glow))?|\\d+h\\d*m?|\\d+m\\d*s?|\\d+(?:\\.\\d+)?mm|k1(?:c|max|se)?|k2(?:plus|pro|se)?|ender\\d*|cr\\d*)(?:$|[^a-zA-Z0-9].*)",
            RegexOption.IGNORE_CASE
        )
        val tagMatch = slicerTagRegex.find(name)
        if (tagMatch != null && tagMatch.range.first > 0) {
            name = name.substring(0, tagMatch.range.first)
        }

        // 4. Übrige Trennzeichen am Rand bereinigen
        name = name.trim(' ', '_', '-', '.')
        return name.ifEmpty {
            rawFilename.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("\\.(gcode|gco|g)$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\.(stl|3mf|obj)$", RegexOption.IGNORE_CASE), "")
                .trim()
        }
    }

    /**
     * Lädt ein eigenes Druckerbild kompakt (max. 128×128 px) mit abgerundeten Ecken für RemoteViews.
     */
    private fun loadRoundedWidgetPrinterBitmap(customImagePath: String): Bitmap? {
        if (customImagePath.isBlank()) return null
        return try {
            val file = File(customImagePath)
            if (!file.exists()) return null

            val targetPx = (48 * context.resources.displayMetrics.density).toInt().coerceIn(72, 128)
            val decoded = BitmapFactory.decodeFile(file.absolutePath) ?: return null
            val scaled = if (decoded.width != targetPx || decoded.height != targetPx) {
                val s = Bitmap.createScaledBitmap(decoded, targetPx, targetPx, true)
                if (s !== decoded) decoded.recycle()
                s
            } else {
                decoded
            }

            val output = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            val radius = targetPx * 0.22f
            canvas.drawRoundRect(RectF(0f, 0f, targetPx.toFloat(), targetPx.toFloat()), radius, radius, paint)
            scaled.recycle()
            output
        } catch (_: Exception) {
            null
        }
    }

    private fun createColorDotBitmap(colorHex: String): Bitmap {
        val sizePx = (16 * context.resources.displayMetrics.density).toInt().coerceAtLeast(20)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val radius = sizePx / 2f
        val fillColor = try {
            Color.parseColor(colorHex)
        } catch (_: Exception) {
            Color.GRAY
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColor
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#99FFFFFF")
            strokeWidth = (1.2f * context.resources.displayMetrics.density).coerceAtLeast(1.5f)
        }

        canvas.drawCircle(radius, radius, radius - strokePaint.strokeWidth, fillPaint)
        canvas.drawCircle(radius, radius, radius - strokePaint.strokeWidth, strokePaint)
        return bmp
    }

    /**
     * Zeichnet das Leere-Spule-Symbol (Außenring, Mittelloch und kleine Aussparungen rundherum).
     */
    private fun createEmptySpoolBitmap(): Bitmap {
        val sizePx = (18 * context.resources.displayMetrics.density).toInt().coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val strokeW = (1.2f * context.resources.displayMetrics.density).coerceAtLeast(1.5f)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#B3FFFFFF")
            strokeWidth = strokeW
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#B3FFFFFF")
        }

        val outerRadius = (sizePx / 2f) - strokeW
        val innerHoleRadius = outerRadius * 0.24f
        val cutoutsOrbitRadius = outerRadius * 0.64f
        val cutoutDotRadius = (strokeW * 0.65f).coerceAtLeast(1.1f)

        // Außenring & Mittelloch
        canvas.drawCircle(cx, cy, outerRadius, ringPaint)
        canvas.drawCircle(cx, cy, innerHoleRadius, ringPaint)

        // 8 kleine Aussparungen rundherum
        for (i in 0 until 8) {
            val angleRad = Math.toRadians(i * 45.0)
            val dx = cx + (cutoutsOrbitRadius * cos(angleRad)).toFloat()
            val dy = cy + (cutoutsOrbitRadius * sin(angleRad)).toFloat()
            canvas.drawCircle(dx, dy, cutoutDotRadius, dotPaint)
        }

        return bmp
    }

    private fun loadPrintersAndStatus() {
        printerList.clear()
        statusMap.clear()

        val prefs = context.applicationContext.getSharedPreferences("KlippShellPrefs", Context.MODE_PRIVATE)
        val filter = if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            prefs.getString("widget_printer_filter_$appWidgetId", "ALL") ?: "ALL"
        } else {
            "ALL"
        }
        val jsonStr = prefs.getString("printers_list", "[]") ?: "[]"
        try {
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val printer = arr.getJSONObject(i)
                val ip = printer.optString("ip", "").trim()
                if (filter != "ALL" && filter.isNotBlank() && ip != filter) {
                    continue
                }
                printerList.add(printer)

                val port = printer.optString("port", "4408").trim()
                if (ip.isNotEmpty()) {
                    statusMap[ip] = infoHelper.fetchWidgetSummaryBlocking(ip, port)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onCreate() { loadPrintersAndStatus() }
    override fun onDataSetChanged() { loadPrintersAndStatus() }
    override fun onDestroy() {
        printerList.clear()
        statusMap.clear()
    }

    override fun getCount(): Int = printerList.size

    override fun getViewAt(position: Int): RemoteViews {
        if (position >= printerList.size) return RemoteViews(context.packageName, R.layout.widget_printer_item)

        val printer = printerList[position]
        val name = printer.optString("name", context.getString(R.string.widget_printer_unknown))
        val ip = printer.optString("ip", "")
        val port = printer.optString("port", "4408")
        val model = printer.optString("model", "").trim()
        val customImagePath = printer.optString("customImagePath", "").trim()
        val defaultView = printer.optString("defaultView", "interface")
        val liveStatus = statusMap[ip] ?: PrinterInfoHelper.WidgetLiveSummary()

        val views = RemoteViews(context.packageName, R.layout.widget_printer_item).apply {
            setTextViewText(R.id.tvWidgetPrinterName, name)

            val customBitmap = loadRoundedWidgetPrinterBitmap(customImagePath)
            if (customBitmap != null) {
                setImageViewBitmap(R.id.ivWidgetPrinterIcon, customBitmap)
            } else {
                val imageResId = when (model.lowercase()) {
                    "cr-10", "cr10" -> R.drawable.printer_cr_10
                    "cr-10 se", "cr10se" -> R.drawable.printer_cr_10se
                    "cr-10 smart", "cr10smart" -> R.drawable.printer_cr_10smart
                    "cr-10 smart pro", "cr10smartpro" -> R.drawable.printer_cr_10smartpro
                    "cr-10s pro v2", "cr10sprov2" -> R.drawable.printer_cr_10sprov2
                    "cr-20 pro", "cr20pro" -> R.drawable.printer_cr_20pro
                    "cr-30", "cr30" -> R.drawable.printer_cr_30
                    "cr-6 se", "cr6se" -> R.drawable.printer_cr_6se
                    "cr-m4", "crm4" -> R.drawable.printer_cr_m4
                    "cr-m4 se", "crm4se" -> R.drawable.printer_cr_m4se
                    "custom printer", "custom", "custem" -> R.drawable.printer_custem
                    "ender-2 pro", "ender2pro" -> R.drawable.printer_ender_2pro
                    "ender-3", "ender3" -> R.drawable.printer_ender_3
                    "ender-3 max", "ender3max" -> R.drawable.printer_ender_3max
                    "ender-3 max neo", "ender3maxneo" -> R.drawable.printer_ender_3maxneo
                    "ender-3 neo", "ender3neo" -> R.drawable.printer_ender_3neo
                    "ender-3 s1", "ender3s1" -> R.drawable.printer_ender_3s1
                    "ender-3 s1 plus", "ender3s1plus" -> R.drawable.printer_ender_3s1plus
                    "ender-3 s1 pro", "ender3s1pro" -> R.drawable.printer_ender_3s1pro
                    "ender-3 v2", "ender3v2" -> R.drawable.printer_ender_3v2
                    "ender-3 v3", "ender3v3" -> R.drawable.printer_ender_3v3
                    "ender-3 v3 ke", "ender3v3ke" -> R.drawable.printer_ender_3v3ke
                    "ender-3 v3 plus", "ender3v3plus" -> R.drawable.printer_ender_3v3plus
                    "ender-3 v3 se", "ender3v3se" -> R.drawable.printer_ender_3v3se
                    "ender-3 v4", "ender3v4" -> R.drawable.printer_ender_3v4
                    "ender-5 max", "ender5max" -> R.drawable.printer_ender_5max
                    "ender-5 plus", "ender5plus" -> R.drawable.printer_ender_5plus
                    "ender-5 s1", "ender5s1" -> R.drawable.printer_ender_5s1
                    "k1" -> R.drawable.printer_k1
                    "k1c", "k1 c" -> R.drawable.printer_k1c
                    "k1 max", "k1max" -> R.drawable.printer_k1max
                    "k1 se", "k1se" -> R.drawable.printer_k1se
                    "k2" -> R.drawable.printer_k2
                    "k2 plus", "k2plus" -> R.drawable.printer_k2plus
                    "k2 pro", "k2pro" -> R.drawable.printer_k2pro
                    "k2 se", "k2se" -> R.drawable.printer_k2se
                    "k3", "creality k3" -> R.drawable.printer_k3
                    "sermoon d3", "sermoond3" -> R.drawable.printer_sermoond3
                    "sermoon d3 pro", "sermoond3pro" -> R.drawable.printer_sermoond3pro
                    "sermoon m300", "sermoonm300" -> R.drawable.printer_sermoonm300
                    "sermoon v1 pro", "sermoonv1pro" -> R.drawable.printer_sermoonv1pro
                    "sonic ender-3 s1", "sonic ender3s1" -> R.drawable.printer_sonic_ender_3s1
                    "sonic ender-5 s1", "sonic ender5s1" -> R.drawable.printer_sonic_ender_5s1
                    "gs-01", "gs01" -> R.drawable.printer_gs_01
                    "gs-02", "gs02" -> R.drawable.printer_gs_02
                    "gs-03", "gs03" -> R.drawable.printer_gs_03
                    "gs-04", "gs04" -> R.drawable.printer_gs_04
                    "hi" -> R.drawable.printer_hi
                    "sparkxi7", "sparkx i7" -> R.drawable.printer_sparkxi7
                    else -> R.drawable.printer_k2plus
                }
                setImageViewResource(R.id.ivWidgetPrinterIcon, imageResId)
            }

            val filaments = if (liveStatus.isOnline) liveStatus.loadedFilaments else emptyList()
            if (filaments.isNotEmpty()) {
                val spoolLabel = context.getString(R.string.printer_info_spool_holder)
                val headerText = if (liveStatus.hasCfs) "$spoolLabel  •  CFS 1" else spoolLabel

                setViewVisibility(R.id.vWidgetHeaderDivider, View.VISIBLE)
                setViewVisibility(R.id.tvWidgetFilamentHeader, View.VISIBLE)
                setTextViewText(R.id.tvWidgetFilamentHeader, headerText)
                setViewVisibility(R.id.llWidgetFilamentsRow, View.VISIBLE)

                val emptySpoolBmp = createEmptySpoolBitmap()

                for (i in 0 until 5) {
                    if (i < filaments.size) {
                        val item = filaments[i]
                        setViewVisibility(slotContainerIds[i], View.VISIBLE)
                        if (item.isLoaded) {
                            setImageViewBitmap(slotDotIds[i], createColorDotBitmap(item.colorHex))
                            setTextViewText(slotMatIds[i], item.material)
                        } else {
                            setImageViewBitmap(slotDotIds[i], emptySpoolBmp)
                            setTextViewText(slotMatIds[i], "/")
                        }
                        if (i > 0) {
                            setViewVisibility(slotDividerIds[i - 1], View.VISIBLE)
                        }
                    } else {
                        setViewVisibility(slotContainerIds[i], View.GONE)
                        if (i > 0) {
                            setViewVisibility(slotDividerIds[i - 1], View.GONE)
                        }
                    }
                }
            } else {
                setViewVisibility(R.id.vWidgetHeaderDivider, View.GONE)
                setViewVisibility(R.id.tvWidgetFilamentHeader, View.GONE)
                setViewVisibility(R.id.llWidgetFilamentsRow, View.GONE)
            }

            setViewVisibility(R.id.pbWidgetPrintProgress, View.VISIBLE)
            if (liveStatus.state == "printing" || liveStatus.state == "paused" || liveStatus.state == "complete") {
                setProgressBar(R.id.pbWidgetPrintProgress, 100, liveStatus.progressPercent, false)
                setViewVisibility(R.id.tvWidgetPrintStatus, View.VISIBLE)
                setTextViewText(R.id.tvWidgetPrintStatus, "${liveStatus.progressPercent}%")

                val cleanedName = cleanPrintObjectName(liveStatus.filename)
                if (cleanedName.isNotEmpty()) {
                    setViewVisibility(R.id.tvWidgetPrintName, View.VISIBLE)
                    setTextViewText(R.id.tvWidgetPrintName, cleanedName)
                } else {
                    setViewVisibility(R.id.tvWidgetPrintName, View.GONE)
                }
            } else {
                setProgressBar(R.id.pbWidgetPrintProgress, 100, 0, false)
                setViewVisibility(R.id.tvWidgetPrintStatus, View.GONE)
                setViewVisibility(R.id.tvWidgetPrintName, View.GONE)
            }
        }

        val fillInIntent = Intent().apply {
            putExtras(Bundle().apply {
                putString("PRINTER_IP", ip)
                putString("PRINTER_PORT", port)
                putBoolean("IS_CAMERA_VIEW", defaultView == "camera")
            })
        }
        views.setOnClickFillInIntent(R.id.widgetItemContainer, fillInIntent)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = true
}