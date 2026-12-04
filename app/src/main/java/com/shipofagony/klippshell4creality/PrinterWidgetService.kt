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
import android.util.LruCache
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

    companion object {
        private const val CUSTOM_IMG_CACHE_MAX_KB = 2048
        private const val DOT_CACHE_MAX_KB = 256

        private val customImageCache = object : LruCache<String, Bitmap>(CUSTOM_IMG_CACHE_MAX_KB) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.byteCount / 1024).coerceAtLeast(1)
            }
        }

        private val dotBitmapCache = object : LruCache<String, Bitmap>(DOT_CACHE_MAX_KB) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.byteCount / 1024).coerceAtLeast(1)
            }
        }
    }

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

    /**
     * Lädt ein eigenes Druckerbild kompakt (max. 128×128 px) mit abgerundeten Ecken für RemoteViews (mit LruCache).
     */
    private fun loadRoundedWidgetPrinterBitmap(customImagePath: String): Bitmap? {
        if (customImagePath.isBlank()) return null
        return try {
            val file = File(customImagePath)
            if (!file.exists()) return null

            val targetPx = (48 * context.resources.displayMetrics.density).toInt().coerceIn(72, 128)
            val cacheKey = "${file.absolutePath}|${file.lastModified()}|$targetPx"
            customImageCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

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

            customImageCache.put(cacheKey, output)
            output
        } catch (_: Exception) {
            null
        }
    }

    private fun createColorDotBitmap(colorHex: String): Bitmap {
        val sizePx = (16 * context.resources.displayMetrics.density).toInt().coerceAtLeast(20)
        val cacheKey = "dot|$colorHex|$sizePx"
        dotBitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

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

        dotBitmapCache.put(cacheKey, bmp)
        return bmp
    }

    /**
     * Zeichnet das Leere-Spule-Symbol (Außenring, Mittelloch und kleine Aussparungen rundherum, mit LruCache).
     */
    private fun createEmptySpoolBitmap(): Bitmap {
        val sizePx = (18 * context.resources.displayMetrics.density).toInt().coerceAtLeast(24)
        val cacheKey = "empty_spool|$sizePx"
        dotBitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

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

        dotBitmapCache.put(cacheKey, bmp)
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
                val imageResId = PrinterAssetHelper.resolvePrinterImageRes(
                    context = context,
                    modelName = model,
                    fallbackRes = R.drawable.printer_k2plus
                )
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

                val cleanedName = PrinterAssetHelper.cleanPrintObjectName(liveStatus.filename)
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