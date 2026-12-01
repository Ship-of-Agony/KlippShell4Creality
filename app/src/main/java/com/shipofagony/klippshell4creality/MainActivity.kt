package com.shipofagony.klippshell4creality

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager as AndroidNotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import coil.load
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.RelativeCornerSize
import com.google.android.material.shape.ShapeAppearanceModel
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

@Suppress("DEPRECATION", "Lint", "SetTextI18n", "LocalSuppress")
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility", "SetTextI18n", "DefaultLocale", "NewApi")
class MainActivity : AppCompatActivity() {

    private fun toPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    private fun getSafeString(key: String, fallback: String): String {
        return try {
            val id = resources.getIdentifier(key, "string", packageName)
            if (id != 0) getString(id) else fallback
        } catch (_: Exception) {
            fallback
        }
    }

    private fun getSafeFormatString(key: String, fallback: String, vararg args: Any): String {
        return try {
            val id = resources.getIdentifier(key, "string", packageName)
            if (id != 0) getString(id, *args) else String.format(Locale.getDefault(), fallback, *args)
        } catch (_: Exception) {
            String.format(Locale.getDefault(), fallback, *args)
        }
    }

    private fun getLocalizedColorName(colorKey: String): String {
        if (colorKey.isBlank()) return ""
        return getSafeString("color_$colorKey", "")
    }

    private val targetFocusBorderColor: Int
        get() {
            val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return if (isNight) Color.parseColor("#4CAF50") else Color.parseColor("#424242")
        }

    private val targetFocusFillColor: Int
        get() {
            val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return if (isNight) Color.parseColor("#264CAF50") else Color.parseColor("#1A424242")
        }

    private lateinit var prefs: SharedPreferences
    private var autoStartExecuted = false

    private lateinit var containerPrinters: LinearLayout
    private lateinit var tvNoPrinter: TextView
    private lateinit var etMainPrinterName: EditText
    private lateinit var etMainPrinterIP: EditText
    private lateinit var etMainPrinterPort: EditText
    private lateinit var actvMainPrinterModel: AutoCompleteTextView
    private lateinit var headerAddPrinter: LinearLayout
    private lateinit var containerAddPrinterForm: LinearLayout
    private lateinit var tvAddPrinterTitle: TextView
    private lateinit var btnSystemSelect: MaterialButton
    private lateinit var containerCustomPrinterImage: LinearLayout
    private lateinit var ivCustomPrinterPreview: ImageView
    private lateinit var btnChoosePrinterImage: MaterialButton
    private lateinit var btnResetPrinterImage: MaterialButton

    private var selectedSystemIndex = 0
    private var editingPrinterIndex: Int? = null
    private var originalEditingImagePath: String = ""
    private var pendingCustomImagePath: String = ""
    private var tempPickedImagePath: String = ""
    private val mainHandler = Handler(Looper.getMainLooper())
    private var shouldRecreateOnReturn = false

    private lateinit var otaUpdateManager: OtaUpdateManager
    private lateinit var networkScanHelper: NetworkScanHelper
    private lateinit var printerStorageHelper: PrinterStorageHelper
    private lateinit var printerInfoHelper: PrinterInfoHelper

    private val printerMap = mapOf(
        "CR-10" to "cr_10", "CR-10 SE" to "cr_10se", "CR-10 Smart" to "cr_10smart",
        "CR-10 Smart Pro" to "cr_10smartpro", "CR-10S Pro V2" to "cr_10sprov2",
        "CR-20 Pro" to "cr_20pro", "CR-30" to "cr_30", "CR-6 SE" to "cr_6se",
        "CR-M4" to "cr_m4", "CR-M4 SE" to "cr_m4se", "Custom Printer" to "custem",
        "Ender 2 Pro" to "ender_2pro", "Ender 3" to "ender_3", "Ender 3 Max" to "ender_3max",
        "Ender 3 Max Neo" to "ender_3maxneo", "Ender 3 Neo" to "ender_3neo", "Ender 3 S1" to "ender_3s1",
        "Ender 3 S1 Plus" to "ender_3s1plus", "Ender 3 S1 Pro" to "ender_3s1pro", "Ender 3 V2" to "ender_3v2",
        "Ender 3 V3" to "ender_3v3", "Ender 3 V3 KE" to "ender_3v3ke", "Ender 3 V3 Plus" to "ender_3v3plus",
        "Ender 3 V3 SE" to "ender_3v3se", "Ender 4" to "ender_3v4", "Ender 5 Max" to "ender_5max",
        "Ender 5 Plus" to "ender_5plus", "Ender 5 S1" to "ender_5s1", "GS-01" to "gs_01",
        "GS-02" to "gs_02", "GS-03" to "gs_03", "GS-04" to "gs_04", "HI" to "hi",
        "K1" to "k1", "K1C" to "k1c", "K1 Max" to "k1max", "K1 SE" to "k1se",
        "K2" to "k2", "K2 Plus" to "k2plus", "K2 Pro" to "k2pro", "K2 SE" to "k2se",
        "K3" to "k3",
        "Sermoon D3" to "sermoond3", "Sermoon D3 Pro" to "sermoond3pro", "Sermoon M300" to "sermoonm300",
        "Sermoon V1 Pro" to "sermoonv1pro", "Sonic Pad (Ender 3 S1)" to "sonic_ender_3s1",
        "Sonic Pad (Ender 5 S1)" to "sonic_ender_5s1", "Spark Xi7" to "sparkxi7"
    )

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (!isGranted) showCenteredPillToast(getString(R.string.autostart_disabled))
        checkAndRequestOverlayPermission()
    }

    private val requestOverlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        proceedWithAppInitialization()
    }

    private val pickPrinterImageLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val savedPath = saveScaledPrinterImage(uri)
        if (savedPath != null) {
            if (tempPickedImagePath.isNotBlank() && tempPickedImagePath != originalEditingImagePath) {
                deleteFileQuietly(tempPickedImagePath)
            }
            tempPickedImagePath = savedPath
            pendingCustomImagePath = savedPath
            updateCustomImagePreview()
        } else {
            showCenteredPillToast(getSafeString("toast_image_load_error", "Bild konnte nicht geladen werden"))
        }
    }

    private fun deleteFileQuietly(path: String) {
        if (path.isBlank()) return
        try {
            val f = File(path)
            if (f.exists()) f.delete()
        } catch (_: Exception) {}
    }

    private fun saveScaledPrinterImage(uri: Uri): String? {
        return try {
            val targetSize = 256
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

            var sampleSize = 1
            while ((boundsOpts.outWidth / sampleSize) >= targetSize * 2 && (boundsOpts.outHeight / sampleSize) >= targetSize * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            var decoded = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                ?: return null

            val rotationDegrees = try {
                contentResolver.openInputStream(uri)?.use { input ->
                    when (ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                } ?: 0f
            } catch (_: Exception) {
                0f
            }

            if (rotationDegrees != 0f) {
                val matrix = Matrix().apply { postRotate(rotationDegrees) }
                val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                if (rotated !== decoded) decoded.recycle()
                decoded = rotated
            }

            val minDim = minOf(decoded.width, decoded.height)
            val cropX = (decoded.width - minDim) / 2
            val cropY = (decoded.height - minDim) / 2
            val square = Bitmap.createBitmap(decoded, cropX, cropY, minDim, minDim)
            if (square !== decoded) decoded.recycle()

            val scaled = if (square.width != targetSize || square.height != targetSize) {
                val s = Bitmap.createScaledBitmap(square, targetSize, targetSize, true)
                if (s !== square) square.recycle()
                s
            } else {
                square
            }

            val dir = File(filesDir, "printer_images")
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, "printer_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            scaled.recycle()
            outFile.absolutePath
        } catch (e: Exception) {
            Log.e("KlippShell", "Fehler beim Skalieren des Druckerbilds", e)
            null
        }
    }

    private fun loadPrinterImageInto(imageView: ImageView, modelName: String, customImagePath: String) {
        val customFile = if (customImagePath.isNotBlank()) File(customImagePath) else null
        if (customFile != null && customFile.exists()) {
            val bmp = try { BitmapFactory.decodeFile(customFile.absolutePath) } catch (_: Exception) { null }
            if (bmp != null) {
                imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                imageView.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = toPx(12).toFloat()
                    setColor(Color.TRANSPARENT)
                }
                imageView.clipToOutline = true
                imageView.setImageBitmap(bmp)
                return
            }
        }
        imageView.clipToOutline = false
        imageView.background = null
        imageView.scaleType = ImageView.ScaleType.CENTER_INSIDE
        imageView.setImageResource(getPrinterImageResource(modelName))
    }

    private fun updateCustomImagePreview() {
        val model = actvMainPrinterModel.text.toString().trim()
        loadPrinterImageInto(ivCustomPrinterPreview, model, pendingCustomImagePath)
        btnResetPrinterImage.visibility = if (pendingCustomImagePath.isNotBlank()) View.VISIBLE else View.GONE
    }

    private fun checkAndRequestOverlayPermission() {
        if (!Settings.canDrawOverlays(this)) {
            showOverlayPermissionRationaleDialog()
        } else {
            proceedWithAppInitialization()
        }
    }

    private fun isAndroidTV(): Boolean {
        val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as android.app.UiModeManager
        return uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    private fun exitAppCompletely() {
        mainHandler.removeCallbacksAndMessages(null)
        currentFocus?.clearFocus()

        prefs.edit()
            .putBoolean("app_manually_exited", true)
            .putBoolean("last_known_online_state", false)
            .commit()

        try {
            KlippShellApp.instance?.companionServerManager?.stopServers()
        } catch (_: Exception) {}

        try {
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as AndroidNotificationManager
            notificationManager.cancelAll()
        } catch (_: Exception) {}

        Thread {
            try {
                val workManager = WorkManager.getInstance(applicationContext)
                workManager.cancelUniqueWork("KlipperTvKachelWorker").result.get(1500, TimeUnit.MILLISECONDS)
            } catch (_: Exception) {}

            runOnUiThread {
                finishAffinity()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    finishAndRemoveTask()
                }
                Handler(Looper.getMainLooper()).postDelayed({
                    try {
                        Process.killProcess(Process.myPid())
                    } catch (_: Exception) {}
                    exitProcess(0)
                }, 100)
            }
        }.start()
    }

    private fun getPrinterImageResource(modelName: String): Int {
        val mappedName = printerMap[modelName] ?: modelName.lowercase(Locale.getDefault()).replace(" ", "").replace("-", "_")
        val resourceName = "printer_$mappedName"
        val resId = resources.getIdentifier(resourceName, "drawable", packageName)
        return if (resId != 0) resId else R.mipmap.ic_launcher
    }

    private fun registerNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as AndroidNotificationManager
            val errorChannelName = getString(R.string.channel_error_name)
            val infoChannelName = getString(R.string.channel_info_name)

            val errorChannel = NotificationChannel("klippshell_errors_channel", errorChannelName, AndroidNotificationManager.IMPORTANCE_HIGH).apply {
                description = "Critical printer errors and connection loss alerts"
                enableLights(true); lightColor = Color.RED; enableVibration(true)
            }
            val infoChannel = NotificationChannel("klippshell_info_channel", infoChannelName, AndroidNotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Printer progress updates and milestone completion alerts"
                enableLights(true); lightColor = Color.GREEN; enableVibration(true)
            }
            notificationManager.createNotificationChannel(errorChannel)
            notificationManager.createNotificationChannel(infoChannel)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        val prefs = newBase.getSharedPreferences("KlippShellPrefs", Context.MODE_PRIVATE)
        val savedLang = prefs.getString("app_lang", "system") ?: "system"
        val config = Configuration(newBase.resources.configuration)

        if (savedLang != "system") {
            val locale = Locale(savedLang)
            Locale.setDefault(locale)
            config.setLocale(locale)
        }

        val savedTheme = prefs.getInt("app_theme", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        when (savedTheme) {
            AppCompatDelegate.MODE_NIGHT_YES -> config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
            AppCompatDelegate.MODE_NIGHT_NO -> config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
        }

        val localizedContext = newBase.createConfigurationContext(config)
        super.attachBaseContext(localizedContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("KlippShellPrefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("app_manually_exited", false).apply()

        val savedTheme = prefs.getInt("app_theme", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        AppCompatDelegate.setDefaultNightMode(savedTheme)

        registerNotificationChannels()

        if (savedInstanceState != null) {
            shouldRecreateOnReturn = savedInstanceState.getBoolean("recreate_flag", false)
            autoStartExecuted = savedInstanceState.getBoolean("auto_start_executed", false)
        }

        super.onCreate(savedInstanceState)

        printerStorageHelper = PrinterStorageHelper(prefs)
        networkScanHelper = NetworkScanHelper(lifecycleScope)
        printerInfoHelper = PrinterInfoHelper(lifecycleScope, applicationContext)
        otaUpdateManager = OtaUpdateManager(this, lifecycleScope, packageName, cacheDir, { title, items, hexColors, onSelected -> showPillDialog(title, items, hexColors, onSelected) }, { msg -> showCenteredPillToast(msg) })

        val printerArray = printerStorageHelper.getPrintersList()

        intent?.data?.let { uri ->
            if (uri.scheme == "klippshell" && uri.host == "open.printer") {
                if (printerArray.length() > 0) {
                    val primaryPrinter = printerArray.getJSONObject(0)
                    val activeRole = prefs.getString("app_device_role", "auto") ?: "auto"
                    val targetActivityClass = if (activeRole == "slave") CompanionRemoteActivity::class.java else WebViewActivity::class.java

                    startActivity(Intent(this, targetActivityClass).apply {
                        putExtra("PRINTER_IP", primaryPrinter.optString("ip", ""))
                        putExtra("PRINTER_PORT", primaryPrinter.optString("port", "7125"))
                        if (primaryPrinter.optString("defaultView", "") == "camera") putExtra("IS_CAMERA_VIEW", true)
                    })
                    finish(); return
                }
            }
        }

        setContentView(R.layout.activity_main)

        containerPrinters = findViewById(R.id.containerPrinters)
        tvNoPrinter = findViewById(R.id.tvNoPrinter)
        etMainPrinterName = findViewById(R.id.etMainPrinterName)
        etMainPrinterIP = findViewById(R.id.etMainPrinterIP)
        etMainPrinterPort = findViewById(R.id.etMainPrinterPort)
        actvMainPrinterModel = findViewById(R.id.actvMainPrinterModel)
        headerAddPrinter = findViewById(R.id.headerAddPrinter)
        containerAddPrinterForm = findViewById(R.id.containerAddPrinterForm)
        tvAddPrinterTitle = findViewById(R.id.tvAddPrinterTitle)
        btnSystemSelect = findViewById(R.id.btnSystemSelect)
        containerCustomPrinterImage = findViewById(R.id.containerCustomPrinterImage)
        ivCustomPrinterPreview = findViewById(R.id.ivCustomPrinterPreview)
        btnChoosePrinterImage = findViewById(R.id.btnChoosePrinterImage)
        btnResetPrinterImage = findViewById(R.id.btnResetPrinterImage)

        if (isAndroidTV()) {
            containerCustomPrinterImage.visibility = View.GONE
        } else {
            containerCustomPrinterImage.visibility = View.VISIBLE
            btnChoosePrinterImage.setOnClickListener {
                try {
                    pickPrinterImageLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                } catch (_: Exception) {
                    showCenteredPillToast(getSafeString("toast_image_load_error", "Bild konnte nicht geladen werden"))
                }
            }
            btnResetPrinterImage.setOnClickListener {
                if (tempPickedImagePath.isNotBlank() && tempPickedImagePath != originalEditingImagePath) {
                    deleteFileQuietly(tempPickedImagePath)
                }
                tempPickedImagePath = ""
                pendingCustomImagePath = ""
                updateCustomImagePreview()
            }
            updateCustomImagePreview()
        }

        btnSystemSelect.text = "Port: 4408"
        etMainPrinterIP.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        etMainPrinterIP.keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.")

        val startupVeil = findViewById<LinearLayout?>(R.id.viewStartupVeil)
        startupVeil?.post {
            if (!prefs.getBoolean("has_shown_permissions", false)) {
                startupVeil.visibility = View.GONE; showPermissionRationaleDialog()
            } else {
                startupVeil.animate().translationY(-(startupVeil.height.toFloat())).alpha(0f).setStartDelay(500).setDuration(800).withEndAction {
                    startupVeil.visibility = View.GONE
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        requestNotificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        checkAndRequestOverlayPermission()
                    }
                }.start()
            }
        }

        findViewById<ImageView>(R.id.ivBackgroundWatermark)?.alpha = if ((resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) 0.15f else 0.08f

        btnSystemSelect.setOnClickListener {
            showPillDialog(getString(R.string.choose_port), arrayOf(getString(R.string.system_creality), getString(R.string.system_standard), getString(R.string.system_manual))) { which ->
                selectedSystemIndex = which
                when (which) {
                    0 -> { btnSystemSelect.text = "Port: 4408"; etMainPrinterPort.visibility = View.GONE }
                    1 -> { btnSystemSelect.text = "Port: 7125"; etMainPrinterPort.visibility = View.GONE }
                    2 -> { btnSystemSelect.text = getString(R.string.system_manual); etMainPrinterPort.visibility = View.VISIBLE; etMainPrinterPort.requestFocus() }
                }
            }
        }

        val models = printerMap.keys.toTypedArray()
        actvMainPrinterModel.isFocusable = true; actvMainPrinterModel.isFocusableInTouchMode = false; actvMainPrinterModel.inputType = InputType.TYPE_NULL
        val openModelGridMenu = {
            showModelSelectionSearchDialog(getString(R.string.printer_model_hint), models) {
                actvMainPrinterModel.setText(it, false)
                if (editingPrinterIndex == null || etMainPrinterName.text.isNullOrBlank()) {
                    etMainPrinterName.setText(it)
                }
                if (!isAndroidTV()) updateCustomImagePreview()
            }
        }
        actvMainPrinterModel.setOnClickListener { openModelGridMenu() }
        actvMainPrinterModel.setOnKeyListener { _, keyCode, event -> if (event.action == KeyEvent.ACTION_DOWN && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)) { openModelGridMenu(); true } else false }

        val btnSettings = findViewById<MaterialButton>(R.id.btnSettings)
        btnSettings?.setOnClickListener { shouldRecreateOnReturn = true; startActivity(Intent(this, SettingsActivity::class.java)) }
        headerAddPrinter.setOnClickListener {
            val isVisible = containerAddPrinterForm.visibility == View.VISIBLE
            if (isVisible) {
                resetPrinterForm()
            } else {
                containerAddPrinterForm.visibility = View.VISIBLE
                tvAddPrinterTitle.text = getString(if (editingPrinterIndex != null) R.string.edit_printer_title else R.string.add_printer_up)
                actvMainPrinterModel.requestFocus()
            }
        }

        findViewById<View>(R.id.btnSearchNetwork)?.setOnClickListener {
            val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_view, null)
            dialogView.findViewById<TextView>(R.id.tvDialogTitle)?.text = getString(R.string.search_network)
            val progressBar = ProgressBar(this).apply {
                setPadding(0, toPx(24), 0, toPx(24))
                indeterminateTintList = ColorStateList.valueOf(Color.parseColor("#2196F3"))
            }
            dialogView.findViewById<LinearLayout>(R.id.buttonContainer)?.addView(progressBar)
            val progressDialog = AlertDialog.Builder(this).setView(dialogView).setCancelable(false).create()
            progressDialog.window?.setBackgroundDrawableResource(android.R.color.transparent); progressDialog.show()

            networkScanHelper.scanNetworkForPrinters { cleanList ->
                if (!isFinishing && !isDestroyed) {
                    try { progressDialog.dismiss() } catch (_: Exception) {}
                    if (cleanList.isNotEmpty()) {
                        val displayArray = cleanList.map { item -> val parts = item.split(":"); val port = parts.getOrNull(1) ?: "7125"; "${parts[0]} (${if (port == "4408") "Creality OS" else "Standard Klipper"})" }.toTypedArray()
                        showPillDialog(getString(R.string.found_printers), displayArray, null) { which -> val parts = cleanList[which].split(":"); etMainPrinterIP.setText(parts[0]); selectedSystemIndex = if (parts.getOrNull(1) == "4408") 0 else 1; btnSystemSelect.text = if (selectedSystemIndex == 0) "Port: 4408" else "Port: 7125"; etMainPrinterPort.visibility = View.GONE }
                    } else showCenteredPillToast(getString(R.string.toast_no_connection))
                }
            }
        }

        val btnExit = findViewById<Button>(R.id.btnExitApp)
        btnExit?.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E53935")); btnExit?.setTextColor(Color.WHITE)
        btnExit?.setOnClickListener { exitAppCompletely() }
        btnExit?.layoutParams?.let { params ->
            val isTvOrTablet = isAndroidTV() || (resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE
            params.width = if (!isTvOrTablet && resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) toPx(260) else toPx(560)

            when (params) {
                is LinearLayout.LayoutParams -> params.gravity = Gravity.CENTER_HORIZONTAL
                is FrameLayout.LayoutParams -> params.gravity = Gravity.CENTER_HORIZONTAL
                is RelativeLayout.LayoutParams -> params.addRule(RelativeLayout.CENTER_HORIZONTAL, RelativeLayout.TRUE)
                is androidx.constraintlayout.widget.ConstraintLayout.LayoutParams -> {
                    params.startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                    params.endToEnd = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                }
            }
            btnExit.layoutParams = params
        }

        findViewById<Button>(R.id.btnAddMainPrinter)?.setOnClickListener {
            val name = etMainPrinterName.text.toString().trim()
            val ip = etMainPrinterIP.text.toString().trim()
            val port = if (selectedSystemIndex == 0) "4408" else if (selectedSystemIndex == 1) "7125" else etMainPrinterPort.text.toString().trim().ifEmpty { "7125" }
            val model = actvMainPrinterModel.text.toString().trim().ifEmpty { getString(R.string.printer_model_default) }

            if (name.isNotEmpty() && ip.isNotEmpty()) {
                val editIdx = editingPrinterIndex
                if (editIdx != null) {
                    val finalImagePath = pendingCustomImagePath
                    if (originalEditingImagePath.isNotBlank() && originalEditingImagePath != finalImagePath) {
                        deleteFileQuietly(originalEditingImagePath)
                    }
                    printerStorageHelper.updatePrinter(editIdx, name, ip, port, model, finalImagePath)
                    tempPickedImagePath = ""
                    originalEditingImagePath = ""
                    pendingCustomImagePath = ""
                    resetPrinterForm(discardTempImage = false)
                    showCenteredPillToast(getString(R.string.toast_printer_updated, name))
                    applyLanguageAndRefreshUI()
                } else {
                    val chosenImagePath = pendingCustomImagePath
                    showPillDialog(getString(R.string.settings_role_title), arrayOf(getString(R.string.settings_role_auto), getString(R.string.settings_role_master), getString(R.string.settings_role_slave))) { selectedRoleIndex ->
                        prefs.edit().putString("app_device_role", when (selectedRoleIndex) { 1 -> "master"; 2 -> "slave"; else -> "auto" }).apply()
                        KlippShellApp.instance?.restartCompanionServer()
                        showPillDialog(getString(R.string.choose_default_view_title), arrayOf(getString(R.string.view_option_camera), getString(R.string.view_option_interface))) { whichView ->
                            printerStorageHelper.savePrinter(name, ip, port, model, if (whichView == 0) "camera" else "interface", chosenImagePath)
                            tempPickedImagePath = ""
                            pendingCustomImagePath = ""
                            resetPrinterForm(discardTempImage = false)
                            showCenteredPillToast(getString(R.string.printer_setup_success_format, name)); applyLanguageAndRefreshUI()
                        }
                    }
                }
            } else showPillDialog(getString(R.string.notify_title_error), arrayOf(getString(R.string.notify_btn_offline)), null) {}
        }

        val defaultHeaderTextColor = tvAddPrinterTitle.currentTextColor
        val defaultSettingsTextColor = btnSettings?.currentTextColor ?: defaultHeaderTextColor

        btnSettings?.isFocusable = true
        btnSettings?.onFocusChangeListener = View.OnFocusChangeListener { v, hasFocus ->
            val borderCol = targetFocusBorderColor
            val fillCol = targetFocusFillColor
            v.animate().scaleX(if (hasFocus) 1.04f else 1.0f).scaleY(if (hasFocus) 1.04f else 1.0f).setDuration(150).start()
            if (v is MaterialButton) {
                v.backgroundTintList = ColorStateList.valueOf(if (hasFocus) fillCol else Color.TRANSPARENT)
                v.strokeWidth = if (hasFocus) toPx(3) else 0
                v.strokeColor = if (hasFocus) ColorStateList.valueOf(borderCol) else null
                v.setTextColor(defaultSettingsTextColor)
            }
        }

        headerAddPrinter.isFocusable = true
        headerAddPrinter.onFocusChangeListener = View.OnFocusChangeListener { v, hasFocus ->
            val borderCol = targetFocusBorderColor
            val fillCol = targetFocusFillColor
            v.animate().scaleX(if (hasFocus) 1.02f else 1.0f).scaleY(if (hasFocus) 1.02f else 1.0f).setDuration(150).start()
            if (hasFocus) {
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = toPx(24).toFloat()
                    setColor(fillCol)
                    setStroke(toPx(3), borderCol)
                }
                tvAddPrinterTitle.setTextColor(defaultHeaderTextColor)
            } else {
                v.background = null
                tvAddPrinterTitle.setTextColor(defaultHeaderTextColor)
            }
        }

        arrayOf(
            findViewById(R.id.btnSearchNetwork),
            findViewById<Button>(R.id.btnAddMainPrinter),
            findViewById(R.id.btnExitApp),
            btnSystemSelect,
            btnChoosePrinterImage,
            btnResetPrinterImage,
            etMainPrinterName,
            etMainPrinterIP,
            etMainPrinterPort,
            actvMainPrinterModel
        ).forEach { btn ->
            btn?.isFocusable = true
            btn?.onFocusChangeListener = View.OnFocusChangeListener { v, hasFocus ->
                v.animate().scaleX(if (hasFocus) 1.03f else 1.0f).scaleY(if (hasFocus) 1.03f else 1.0f).setDuration(150).start()
                if (v is MaterialButton) {
                    v.strokeWidth = if (hasFocus) 8 else 0
                    v.strokeColor = if (hasFocus) ColorStateList.valueOf(targetFocusBorderColor) else null
                }
            }
        }

        applyLanguageAndRefreshUI()
        if (prefs.getBoolean("update_auto_check", true)) otaUpdateManager.checkUpdatesSilentlyInBackground()
        if (printerArray.length() > 0) startTvBackgroundWorker()

        if (!autoStartExecuted && prefs.getBoolean("auto_start_printer", false) && printerArray.length() == 1) {
            autoStartExecuted = true; shouldRecreateOnReturn = true
            val primaryPrinter = printerArray.getJSONObject(0)
            val targetActivityClass = if ((prefs.getString("app_device_role", "auto") ?: "auto") == "slave") CompanionRemoteActivity::class.java else WebViewActivity::class.java
            startActivity(Intent(this, targetActivityClass).apply { putExtra("PRINTER_IP", primaryPrinter.optString("ip", "")); putExtra("PRINTER_PORT", primaryPrinter.optString("port", "7125")); if (primaryPrinter.optString("defaultView", "") == "camera") putExtra("IS_CAMERA_VIEW", true) })
        }
    }

    private fun resetPrinterForm(discardTempImage: Boolean = true) {
        if (discardTempImage && tempPickedImagePath.isNotBlank() && tempPickedImagePath != originalEditingImagePath) {
            deleteFileQuietly(tempPickedImagePath)
        }
        editingPrinterIndex = null
        originalEditingImagePath = ""
        pendingCustomImagePath = ""
        tempPickedImagePath = ""
        etMainPrinterName.text.clear()
        etMainPrinterIP.text.clear()
        etMainPrinterPort.text.clear()
        actvMainPrinterModel.setText("", false)
        selectedSystemIndex = 0
        btnSystemSelect.text = "Port: 4408"
        etMainPrinterPort.visibility = View.GONE
        containerAddPrinterForm.visibility = View.GONE
        tvAddPrinterTitle.text = getString(R.string.add_printer_down)
        findViewById<Button>(R.id.btnAddMainPrinter)?.text = getString(R.string.btn_add)
        if (!isAndroidTV()) updateCustomImagePreview()
    }

    private fun startEditingPrinter(index: Int, printer: org.json.JSONObject) {
        if (tempPickedImagePath.isNotBlank() && tempPickedImagePath != originalEditingImagePath) {
            deleteFileQuietly(tempPickedImagePath)
        }
        editingPrinterIndex = index
        val name = printer.optString("name", "")
        val ip = printer.optString("ip", "")
        val port = printer.optString("port", "7125")
        val model = printer.optString("model", "")
        val customPath = printer.optString("customImagePath", "")

        originalEditingImagePath = customPath
        pendingCustomImagePath = customPath
        tempPickedImagePath = ""

        etMainPrinterName.setText(name)
        etMainPrinterIP.setText(ip)
        actvMainPrinterModel.setText(model, false)

        when (port) {
            "4408" -> {
                selectedSystemIndex = 0
                btnSystemSelect.text = "Port: 4408"
                etMainPrinterPort.text.clear()
                etMainPrinterPort.visibility = View.GONE
            }
            "7125" -> {
                selectedSystemIndex = 1
                btnSystemSelect.text = "Port: 7125"
                etMainPrinterPort.text.clear()
                etMainPrinterPort.visibility = View.GONE
            }
            else -> {
                selectedSystemIndex = 2
                btnSystemSelect.text = getString(R.string.system_manual)
                etMainPrinterPort.setText(port)
                etMainPrinterPort.visibility = View.VISIBLE
            }
        }

        containerAddPrinterForm.visibility = View.VISIBLE
        tvAddPrinterTitle.text = getString(R.string.edit_printer_title)
        findViewById<Button>(R.id.btnAddMainPrinter)?.text = getString(R.string.btn_save_changes)
        if (!isAndroidTV()) updateCustomImagePreview()
        etMainPrinterName.requestFocus()
    }

    private fun focusInitialElement() {
        if (printerStorageHelper.getPrintersList().length() == 0) {
            actvMainPrinterModel.requestFocus()
        } else {
            findViewById<View>(R.id.btnSettings)?.requestFocus()
        }
    }

    private fun checkAndShowChangelogDialog(): Boolean {
        try {
            val pInfo = packageManager.getPackageInfo(packageName, 0)
            val currentVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pInfo.longVersionCode
            } else {
                pInfo.versionCode.toLong()
            }

            val lastSeenVersionCode = prefs.getLong("last_seen_version_code", -1L)
            val isExistingInstallation = prefs.getBoolean("has_shown_permissions", false) ||
                    prefs.getBoolean("has_seen_welcome_tile", false) ||
                    printerStorageHelper.getPrintersList().length() > 0

            if (lastSeenVersionCode == -1L && !isExistingInstallation) {
                prefs.edit().putLong("last_seen_version_code", currentVersionCode).apply()
                return false
            }

            if (currentVersionCode > lastSeenVersionCode) {
                prefs.edit().putLong("last_seen_version_code", currentVersionCode).apply()
                val changelogText = assets.open("changelog.txt").bufferedReader().use { it.readText().trim() }
                if (changelogText.isNotEmpty()) {
                    showChangelogDialog(changelogText)
                    return true
                }
            }
        } catch (e: Exception) {
            Log.e("KlippShell", "Fehler beim Laden von changelog.txt", e)
        }
        return false
    }

    private fun showChangelogDialog(changelogText: String) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_view, null)
        val dialog = AlertDialog.Builder(this).setView(dialogView).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle)?.text = getSafeString("whats_new_title", "Update-Informationen")
        val mainContainer = dialogView.findViewById<LinearLayout>(R.id.buttonContainer)

        val isNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val pVert = if (isAndroidTV() || (resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE) toPx(24) else toPx(14)

        val scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, toPx(280)).apply {
                setMargins(0, toPx(8), 0, toPx(20))
            }
            isVerticalScrollBarEnabled = true
        }
        val tvChangelog = TextView(this).apply {
            text = changelogText
            textSize = 14f
            setTextColor(if (isNightMode) Color.WHITE else Color.BLACK)
            setPadding(toPx(12), toPx(8), toPx(12), toPx(8))
            setLineSpacing(toPx(4).toFloat(), 1.0f)
        }
        scrollView.addView(tvChangelog)
        mainContainer?.addView(scrollView)

        val btnOk = MaterialButton(this).apply {
            text = getSafeString("whats_new_btn", "OK")
            isAllCaps = false
            textSize = 16f
            cornerRadius = 100
            setPadding(0, pVert, 0, pVert)
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#4CAF50"))
            setTextColor(Color.WHITE)
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            onFocusChangeListener = View.OnFocusChangeListener { v, hF ->
                v.animate().scaleX(if (hF) 1.04f else 1.0f).scaleY(if (hF) 1.04f else 1.0f).translationZ(if (hF) 6f else 0f).setDuration(100).start()
                if (v is MaterialButton) {
                    v.strokeWidth = if (hF) 8 else 0
                    v.strokeColor = if (hF) ColorStateList.valueOf(targetFocusBorderColor) else null
                }
            }
            setOnClickListener { dialog.dismiss() }
        }
        mainContainer?.addView(btnOk)

        dialog.setOnDismissListener {
            KlippShellApp.instance?.registerActiveDialog(null)
            focusInitialElement()
        }
        dialog.show()
        KlippShellApp.instance?.registerActiveDialog(dialog)
        btnOk.requestFocus()
    }

    private fun showPrinterInfoDialog(printer: org.json.JSONObject) {
        val printerName = printer.optString("name", getString(R.string.widget_printer_unknown))
        val ip = printer.optString("ip", "").trim()
        val port = printer.optString("port", "4408").trim()

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_view, null)
        val dialog = AlertDialog.Builder(this).setView(dialogView).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle)?.text = printerName
        val dialogScrollView = dialogView.findViewById<ScrollView?>(R.id.dialogScrollView)
        val contentHolder = dialogView.findViewById<LinearLayout>(R.id.buttonContainer) ?: return
        val footerContainer = dialogView.findViewById<LinearLayout?>(R.id.dialogFooterContainer)

        dialogScrollView?.let { sv ->
            val maxScrollHeight = (resources.displayMetrics.heightPixels * if (isAndroidTV()) 0.50f else 0.56f).toInt()
            sv.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxScrollHeight)
        }

        val isNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val textColor = if (isNightMode) Color.WHITE else Color.BLACK
        val subTextColor = if (isNightMode) Color.parseColor("#B3FFFFFF") else Color.parseColor("#99000000")
        val cardFillColor = if (isNightMode) Color.parseColor("#1AFFFFFF") else Color.parseColor("#0D000000")
        val cardBorderColor = if (isNightMode) Color.parseColor("#33FFFFFF") else Color.parseColor("#26000000")

        fun createActionPill(label: String, bgHex: String? = null, onClick: () -> Unit): MaterialButton {
            return MaterialButton(this).apply {
                text = label
                isAllCaps = false
                textSize = 14f
                cornerRadius = 100
                insetTop = 0
                insetBottom = 0
                setPadding(toPx(16), toPx(10), toPx(16), toPx(10))
                if (bgHex != null) {
                    backgroundTintList = ColorStateList.valueOf(Color.parseColor(bgHex))
                    setTextColor(Color.WHITE)
                } else {
                    backgroundTintList = ColorStateList.valueOf(if (isNightMode) Color.parseColor("#33FFFFFF") else Color.parseColor("#1A888888"))
                    setTextColor(textColor)
                }
                isFocusable = true
                onFocusChangeListener = View.OnFocusChangeListener { v, hF ->
                    v.animate().scaleX(if (hF) 1.03f else 1.0f).scaleY(if (hF) 1.03f else 1.0f).setDuration(100).start()
                    if (v is MaterialButton) {
                        v.strokeWidth = if (hF) 8 else 0
                        v.strokeColor = if (hF) ColorStateList.valueOf(targetFocusBorderColor) else null
                    }
                }
                setOnClickListener { onClick() }
            }
        }

        fun renderLoading() {
            contentHolder.removeAllViews()
            contentHolder.gravity = Gravity.CENTER
            contentHolder.addView(ProgressBar(this).apply {
                setPadding(0, toPx(36), 0, toPx(12))
                indeterminateTintList = ColorStateList.valueOf(Color.parseColor("#4CAF50"))
            })
            contentHolder.addView(TextView(this).apply {
                text = getSafeString("printer_info_loading", "Lade Druckerdaten…")
                textSize = 14f
                setTextColor(subTextColor)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, toPx(24))
            })
        }

        fun loadData(forceDbCheck: Boolean = false) {
            renderLoading()
            printerInfoHelper.fetchPrinterInfo(ip, port, forceDbCheck) { info ->
                if (isFinishing || isDestroyed || !dialog.isShowing) return@fetchPrinterInfo
                contentHolder.removeAllViews()
                contentHolder.gravity = Gravity.TOP

                if (!info.isOnline) {
                    contentHolder.addView(TextView(this).apply {
                        text = getSafeString("osd_printer_offline", "Drucker nicht erreichbar") + "\n($ip)"
                        textSize = 15f
                        setTextColor(Color.parseColor("#E53935"))
                        gravity = Gravity.CENTER
                        setPadding(toPx(12), toPx(32), toPx(12), toPx(24))
                    })
                    return@fetchPrinterInfo
                }

                // 1. Status, Temperaturen & Klipper-Build
                val stateLabel = when (info.printState.lowercase(Locale.getDefault())) {
                    "printing" -> getSafeString("printer_state_printing", "Druckt")
                    "paused" -> getSafeString("printer_state_paused", "Pausiert")
                    "complete" -> getSafeString("printer_state_complete", "Fertig")
                    "error" -> getSafeString("printer_state_error", "Fehler")
                    "cancelled" -> getSafeString("printer_state_cancelled", "Abgebrochen")
                    else -> getSafeString("printer_state_ready", "Bereit")
                }
                val statusLabelPrefix = getSafeString("printer_info_status_label", "Status")
                val nozzleLabel = getSafeString("printer_info_nozzle", "Düse")
                val bedLabel = getSafeString("printer_info_bed", "Bett")
                val activeLabel = getSafeString("printer_info_active", "Aktiv")
                val emptyLabel = getSafeString("printer_info_spool_empty", "Leer")

                val statusBox = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(toPx(14), toPx(10), toPx(14), toPx(10))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = toPx(16).toFloat()
                        setColor(cardFillColor)
                        setStroke(toPx(1), cardBorderColor)
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = toPx(12)
                    }
                }
                statusBox.addView(TextView(this).apply {
                    text = "$statusLabelPrefix: $stateLabel  •  $ip:${info.activePort}"
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textColor)
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                statusBox.addView(TextView(this).apply {
                    text = String.format(
                        Locale.getDefault(),
                        "%s: %.1f° / %.0f°C   •   %s: %.1f° / %.0f°C",
                        nozzleLabel, info.extruderTemp, info.extruderTarget,
                        bedLabel, info.bedTemp, info.bedTarget
                    )
                    textSize = 12f
                    setTextColor(subTextColor)
                    gravity = Gravity.CENTER
                    setPadding(0, toPx(4), 0, 0)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                if (info.firmwareVersion.isNotEmpty()) {
                    statusBox.addView(TextView(this).apply {
                        text = "Klipper: ${info.firmwareVersion}"
                        textSize = 11f
                        setTextColor(subTextColor)
                        gravity = Gravity.CENTER
                        setPadding(0, toPx(4), 0, 0)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    })
                }
                contentHolder.addView(statusBox)

                // 2. CFS / Filament-Slots (nur tatsächlich vorhandene Boxen)
                if (info.cfsBoxes.isNotEmpty()) {
                    info.cfsBoxes.forEach { box ->
                        val cfsCard = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER_HORIZONTAL
                            setPadding(toPx(12), toPx(10), toPx(12), toPx(10))
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.RECTANGLE
                                cornerRadius = toPx(16).toFloat()
                                setColor(cardFillColor)
                                setStroke(toPx(1), cardBorderColor)
                            }
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                bottomMargin = toPx(12)
                            }
                        }

                        val headerText = buildString {
                            append(if (box.boxId == "MMU") "MMU" else "CFS ${box.boxNumber}")
                            if (box.temperature.isNotEmpty() && !box.temperature.equals("None", ignoreCase = true) && box.temperature != "--") {
                                append("  •  ${box.temperature}°C")
                            }
                            if (box.humidity.isNotEmpty() && !box.humidity.equals("None", ignoreCase = true) && box.humidity != "--") {
                                append("  •  ${box.humidity}%")
                            }
                            if (box.activeSlotLabel.isNotEmpty() && !box.activeSlotLabel.startsWith("{")) {
                                append("  •  $activeLabel: ${box.activeSlotLabel}")
                            }
                        }
                        cfsCard.addView(TextView(this).apply {
                            text = headerText
                            textSize = 13f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(textColor)
                            gravity = Gravity.CENTER
                            setPadding(0, 0, 0, toPx(8))
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        })

                        val slotsRow = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        }

                        box.slots.forEach { slot ->
                            val slotTile = LinearLayout(this).apply {
                                orientation = LinearLayout.VERTICAL
                                gravity = Gravity.CENTER
                                setPadding(toPx(4), toPx(8), toPx(4), toPx(8))
                                background = GradientDrawable().apply {
                                    shape = GradientDrawable.RECTANGLE
                                    cornerRadius = toPx(12).toFloat()
                                    setColor(if (slot.isLoaded) Color.parseColor("#264CAF50") else Color.TRANSPARENT)
                                    setStroke(
                                        toPx(if (slot.isLoaded) 2 else 1),
                                        if (slot.isLoaded) Color.parseColor("#4CAF50") else cardBorderColor
                                    )
                                }
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                    setMargins(toPx(3), 0, toPx(3), 0)
                                }
                            }

                            val parsedColor = try { Color.parseColor(slot.colorHex) } catch (_: Exception) { Color.GRAY }
                            val colorDot = View(this).apply {
                                layoutParams = LinearLayout.LayoutParams(toPx(22), toPx(22)).apply {
                                    bottomMargin = toPx(4)
                                }
                                background = GradientDrawable().apply {
                                    shape = GradientDrawable.OVAL
                                    setColor(parsedColor)
                                    setStroke(toPx(1), if (isNightMode) Color.parseColor("#80FFFFFF") else Color.parseColor("#66000000"))
                                }
                            }
                            slotTile.addView(colorDot)

                            slotTile.addView(TextView(this).apply {
                                text = slot.displayLabel
                                textSize = 11f
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(textColor)
                                gravity = Gravity.CENTER
                            })

                            val slotColorLabel = if (slot.isLoaded) getLocalizedColorName(slot.colorKey) else ""
                            if (slotColorLabel.isNotEmpty()) {
                                slotTile.addView(TextView(this).apply {
                                    text = slotColorLabel
                                    textSize = 10f
                                    setTextColor(subTextColor)
                                    gravity = Gravity.CENTER
                                    maxLines = 1
                                    ellipsize = TextUtils.TruncateAt.END
                                })
                            }

                            val slotMaterialText = when {
                                !slot.isLoaded -> emptyLabel
                                slot.material.isNotBlank() -> slot.material
                                else -> "—"
                            }
                            slotTile.addView(TextView(this).apply {
                                text = slotMaterialText
                                textSize = 11f
                                setTextColor(if (slot.isLoaded) textColor else subTextColor)
                                gravity = Gravity.CENTER
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                            })

                            slotTile.addView(TextView(this).apply {
                                text = if (slot.remainPercent >= 0) "${slot.remainPercent}%" else "—"
                                textSize = 10f
                                setTextColor(if (slot.isLoaded) Color.parseColor("#4CAF50") else subTextColor)
                                gravity = Gravity.CENTER
                            })

                            slotsRow.addView(slotTile)
                        }

                        cfsCard.addView(slotsRow)
                        contentHolder.addView(cfsCard)
                    }
                }

                // 2b. Externer Spulenhalter (wird IMMER angezeigt, auch bei Druckern ohne CFS)
                val spool = info.spoolHolder ?: PrinterInfoHelper.SpoolHolderInfo(
                    colorHex = "#666666",
                    colorKey = "",
                    material = "",
                    isEmpty = true
                )
                val spoolCard = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    setPadding(toPx(14), toPx(10), toPx(14), toPx(10))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = toPx(16).toFloat()
                        setColor(cardFillColor)
                        setStroke(toPx(1), cardBorderColor)
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = toPx(12)
                    }
                }

                val parsedSpoolColor = try { Color.parseColor(spool.colorHex) } catch (_: Exception) { Color.GRAY }
                val spoolDot = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(toPx(20), toPx(20)).apply {
                        marginEnd = toPx(10)
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(parsedSpoolColor)
                        setStroke(toPx(1), if (isNightMode) Color.parseColor("#80FFFFFF") else Color.parseColor("#66000000"))
                    }
                }

                val spoolTitle = getSafeString("printer_info_spool_holder", "Spulenhalter")
                val spoolColorLabel = if (spool.isEmpty) "" else getLocalizedColorName(spool.colorKey)
                val spoolValue = when {
                    spool.isEmpty -> emptyLabel
                    spoolColorLabel.isNotEmpty() && spool.material.isNotBlank() -> "$spoolColorLabel · ${spool.material}"
                    spool.material.isNotBlank() -> spool.material
                    spoolColorLabel.isNotEmpty() -> spoolColorLabel
                    else -> "—"
                }

                val tvSpoolInfo = TextView(this).apply {
                    text = "$spoolTitle  •  $spoolValue"
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(if (spool.isEmpty) subTextColor else textColor)
                    gravity = Gravity.CENTER_VERTICAL
                }

                spoolCard.addView(spoolDot)
                spoolCard.addView(tvSpoolInfo)
                contentHolder.addView(spoolCard)

                // 3. Letzte 5 lokale Drucke
                val recentPrintsCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    clipChildren = false
                    clipToPadding = false
                    setPadding(toPx(12), toPx(10), toPx(12), toPx(10))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = toPx(16).toFloat()
                        setColor(cardFillColor)
                        setStroke(toPx(1), cardBorderColor)
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = toPx(4)
                    }
                }

                recentPrintsCard.addView(TextView(this).apply {
                    text = getSafeString("printer_info_recent_prints", "Letzte lokale Drucke")
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textColor)
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, toPx(8))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                })

                if (info.recentFiles.isEmpty()) {
                    recentPrintsCard.addView(TextView(this).apply {
                        text = getSafeString("printer_info_no_files", "Keine lokalen G-Code-Dateien gefunden.")
                        textSize = 12f
                        setTextColor(subTextColor)
                        gravity = Gravity.CENTER
                        setPadding(toPx(4), toPx(4), toPx(4), toPx(6))
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    })
                } else {
                    info.recentFiles.forEachIndexed { index, file ->
                        val rowBg = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = toPx(14).toFloat()
                            setColor(if (isNightMode) Color.parseColor("#14FFFFFF") else Color.parseColor("#0A000000"))
                            setStroke(toPx(1), cardBorderColor)
                        }
                        val fileRow = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            isFocusable = true
                            isClickable = true
                            background = rowBg
                            setPadding(toPx(8), toPx(6), toPx(12), toPx(6))
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                marginStart = toPx(4)
                                marginEnd = toPx(4)
                                bottomMargin = if (index == info.recentFiles.lastIndex) toPx(2) else toPx(6)
                            }
                            onFocusChangeListener = View.OnFocusChangeListener { v, hF ->
                                v.animate().scaleX(if (hF) 1.02f else 1.0f).scaleY(if (hF) 1.02f else 1.0f).setDuration(100).start()
                                rowBg.setStroke(
                                    if (hF) toPx(2) else toPx(1),
                                    if (hF) targetFocusBorderColor else cardBorderColor
                                )
                            }
                            setOnClickListener {
                                val startTitle = getSafeString("printer_info_start_title", "Druck starten?")
                                val startConfirm = getSafeString("printer_info_start_confirm", "Ja, Druckbett ist frei – Starten")
                                showPillDialog(
                                    "$startTitle\n${file.displayName}",
                                    arrayOf(startConfirm, getString(R.string.cancel)),
                                    arrayOf("#4CAF50", null)
                                ) { confirm ->
                                    if (confirm == 0) {
                                        printerInfoHelper.startPrint(ip, info.activePort, file.path) { started ->
                                            if (!isFinishing && !isDestroyed) {
                                                if (started) {
                                                    showCenteredPillToast(
                                                        getSafeFormatString(
                                                            "printer_info_start_success",
                                                            "Druck gestartet: %1\$s ✓",
                                                            file.displayName
                                                        )
                                                    )
                                                    dialog.dismiss()
                                                } else {
                                                    showCenteredPillToast(
                                                        getSafeString(
                                                            "printer_info_start_failed",
                                                            "Druck konnte nicht gestartet werden"
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val ivThumb = ImageView(this).apply {
                            layoutParams = LinearLayout.LayoutParams(toPx(40), toPx(40)).apply {
                                marginEnd = toPx(10)
                            }
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.RECTANGLE
                                cornerRadius = toPx(10).toFloat()
                                setColor(if (isNightMode) Color.parseColor("#26FFFFFF") else Color.parseColor("#1A000000"))
                            }
                            clipToOutline = true
                        }
                        when {
                            file.thumbnailBitmap != null -> {
                                ivThumb.setImageBitmap(file.thumbnailBitmap)
                            }
                            file.thumbnailUrl.isNotEmpty() -> {
                                ivThumb.load(file.thumbnailUrl) {
                                    crossfade(true)
                                    placeholder(R.mipmap.ic_launcher)
                                    error(R.mipmap.ic_launcher)
                                }
                            }
                            else -> {
                                ivThumb.setImageResource(R.mipmap.ic_launcher)
                                ivThumb.alpha = 0.55f
                            }
                        }

                        val tvFileName = TextView(this).apply {
                            text = file.displayName
                            textSize = 13f
                            setTextColor(textColor)
                            maxLines = 2
                            ellipsize = TextUtils.TruncateAt.END
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        }

                        fileRow.addView(ivThumb)
                        fileRow.addView(tvFileName)
                        recentPrintsCard.addView(fileRow)
                    }
                }
                contentHolder.addView(recentPrintsCard)
            }
        }

        val footerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val btnRefresh = createActionPill(getSafeString("printer_info_refresh", "↻ Aktualisieren"), null) { loadData(forceDbCheck = true) }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = toPx(6)
            }
        }
        val btnClose = createActionPill(getSafeString("printer_info_btn_back", "Zurück"), "#4CAF50") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = toPx(6)
            }
        }
        footerRow.addView(btnRefresh)
        footerRow.addView(btnClose)

        if (footerContainer != null) {
            footerContainer.removeAllViews()
            footerContainer.visibility = View.VISIBLE
            footerContainer.addView(footerRow)
        } else {
            contentHolder.addView(footerRow)
        }

        dialog.setOnDismissListener { KlippShellApp.instance?.registerActiveDialog(null) }
        dialog.show()
        KlippShellApp.instance?.registerActiveDialog(dialog)
        btnClose.requestFocus()
        loadData(forceDbCheck = false)
    }

    private fun proceedWithAppInitialization() {
        if (!checkAndShowChangelogDialog()) {
            focusInitialElement()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("recreate_flag", shouldRecreateOnReturn); outState.putBoolean("auto_start_executed", autoStartExecuted)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (shouldRecreateOnReturn) { shouldRecreateOnReturn = false; recreate(); return }
        applyLanguageAndRefreshUI()
    }

    private fun startTvBackgroundWorker() {
        try {
            WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork("KlipperTvKachelWorker", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequest.Builder(KlipperTvWorker::class.java, 15, TimeUnit.MINUTES).build())
        } catch (e: Exception) { Log.e("KlippShell", "Error starting TV background worker", e) }
    }

    private fun createWelcomeTile(isNightMode: Boolean): View {
        val textColor = if (isNightMode) Color.WHITE else Color.BLACK
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_card); elevation = 8f; setPadding(toPx(24), toPx(24), toPx(24), toPx(24)); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(toPx(16), toPx(12), toPx(16), toPx(12)) } }
        layout.addView(TextView(this).apply { text = try { getString(resources.getIdentifier("welcome_tile_title", "string", packageName)) } catch(_: Exception) { getString(R.string.widget_printer_title) }; textSize = 20f; setTypeface(null, android.graphics.Typeface.BOLD); setTextColor(textColor); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = toPx(8) } })
        layout.addView(TextView(this).apply { text = try { getString(resources.getIdentifier("welcome_tile_msg", "string", packageName)) } catch(_: Exception) { "..." }; textSize = 15f; setTextColor(textColor); alpha = 0.85f; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = toPx(20) } })
        layout.addView(MaterialButton(this).apply {
            text = try { getString(resources.getIdentifier("welcome_tile_btn", "string", packageName)) } catch(_: Exception) { getString(R.string.btn_later) }; isAllCaps = false; textSize = 16f; setPadding(0, toPx(14), 0, toPx(14)); backgroundTintList = ColorStateList.valueOf(Color.parseColor("#4CAF50")); setTextColor(Color.WHITE); shapeAppearanceModel = ShapeAppearanceModel.builder().setAllCorners(com.google.android.material.shape.CornerFamily.ROUNDED, 100f).build(); isFocusable = true
            onFocusChangeListener = View.OnFocusChangeListener { v, hF -> v.animate().scaleX(if (hF) 1.03f else 1.0f).scaleY(if (hF) 1.03f else 1.0f).setDuration(150).start(); if (v is MaterialButton) { v.strokeWidth = if (hF) 8 else 0; v.strokeColor = if (hF) ColorStateList.valueOf(targetFocusBorderColor) else null } }
            setOnClickListener { prefs.edit().putBoolean("has_seen_welcome_tile", true).apply(); loadPrinters() }
        })
        return layout
    }

    private fun loadPrinters() {
        containerPrinters.removeAllViews()
        containerPrinters.clipChildren = false
        containerPrinters.clipToPadding = false

        val list = printerStorageHelper.getPrintersList()
        val hasSeenWelcome = prefs.getBoolean("has_seen_welcome_tile", false)
        tvNoPrinter.visibility = if (list.length() == 0 && hasSeenWelcome) View.VISIBLE else View.GONE

        if (list.length() == 0 && hasSeenWelcome) {
            containerAddPrinterForm.isVisible = true
            tvAddPrinterTitle.text = getString(R.string.add_printer_up)
            WorkManager.getInstance(applicationContext).cancelUniqueWork("KlipperTvKachelWorker")
        } else if (list.length() == 0 && !hasSeenWelcome) {
            containerAddPrinterForm.isVisible = false
            tvAddPrinterTitle.text = getString(R.string.add_printer_down)
        }

        val isNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val isTvOrTablet = isAndroidTV() || (resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE
        val isCompactPortraitPhone = !isTvOrTablet && resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val useHorizontalLayout = list.length() <= 2 && hasSeenWelcome

        containerPrinters.orientation = if (useHorizontalLayout) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        containerPrinters.gravity = if (useHorizontalLayout) Gravity.CENTER else Gravity.NO_GRAVITY

        if (!hasSeenWelcome) containerPrinters.addView(createWelcomeTile(isNightMode))

        val cardRestingStrokeColor = if (isNightMode) Color.parseColor("#4DFFFFFF") else Color.parseColor("#33000000")
        val infoPillBgColor = if (isNightMode) Color.parseColor("#3A3A3E") else Color.parseColor("#E2E2E6")
        val infoPillFocusedBgColor = if (isNightMode) Color.parseColor("#46464C") else Color.parseColor("#FFFFFF")
        val infoPillRestingStrokeColor = if (isNightMode) Color.parseColor("#525258") else Color.parseColor("#C8C8CE")
        val infoPillTextColor = if (isNightMode) Color.WHITE else Color.parseColor("#1C1C1E")
        val focusStrokePx = toPx(3)
        val pillShapeModel = ShapeAppearanceModel.builder()
            .setAllCornerSizes(RelativeCornerSize(0.5f))
            .build()

        val mainActionViews = mutableListOf<View>()
        val infoPillViews = mutableListOf<MaterialButton>()

        for (i in 0 until list.length()) {
            val printer = list.optJSONObject(i) ?: continue

            val cardView = LayoutInflater.from(this).inflate(R.layout.printer_item, containerPrinters, false) as LinearLayout
            cardView.isFocusable = false
            cardView.isClickable = false
            cardView.clipChildren = false
            cardView.clipToPadding = false
            cardView.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            cardView.background = cardView.background?.mutate()
            (cardView.background as? GradientDrawable)?.setStroke(2, cardRestingStrokeColor)

            val mainAction = cardView.findViewById<LinearLayout>(R.id.printerMainAction)
            val ivIcon = cardView.findViewById<ImageView>(R.id.ivPrinterIcon)
            val tvName = cardView.findViewById<TextView>(R.id.tvPrinterNameAndAddress)
            val btnInfoPill = cardView.findViewById<MaterialButton>(R.id.btnPrinterInfo)

            mainAction.id = View.generateViewId()
            btnInfoPill.id = View.generateViewId()

            if (useHorizontalLayout) {
                cardView.orientation = LinearLayout.VERTICAL
                cardView.gravity = Gravity.CENTER_HORIZONTAL
                if (isCompactPortraitPhone && list.length() == 2) {
                    cardView.setPadding(toPx(12), toPx(18), toPx(12), toPx(12))
                    cardView.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        setMargins(toPx(6), toPx(10), toPx(6), toPx(10))
                        gravity = Gravity.CENTER_VERTICAL
                    }
                } else if (isCompactPortraitPhone) {
                    cardView.setPadding(toPx(20), toPx(24), toPx(20), toPx(16))
                    cardView.layoutParams = LinearLayout.LayoutParams(toPx(220), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(toPx(8), toPx(10), toPx(8), toPx(10))
                        gravity = Gravity.CENTER_VERTICAL
                    }
                } else {
                    cardView.setPadding(toPx(20), toPx(26), toPx(20), toPx(16))
                    cardView.layoutParams = LinearLayout.LayoutParams(toPx(280), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(toPx(16), toPx(10), toPx(16), toPx(10))
                        gravity = Gravity.CENTER_VERTICAL
                    }
                }

                mainAction.orientation = LinearLayout.VERTICAL
                mainAction.gravity = Gravity.CENTER
                mainAction.setPadding(0, 0, 0, toPx(12))
                mainAction.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )

                val iconSize = if (isCompactPortraitPhone && list.length() == 2) toPx(72) else toPx(90)
                ivIcon.layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setMargins(0, 0, 0, toPx(12))
                }

                tvName.textSize = if (isCompactPortraitPhone && list.length() == 2) 16f else 20f
                tvName.gravity = Gravity.CENTER
                tvName.maxLines = 2
                tvName.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }

                btnInfoPill.text = "ℹ  ${getSafeString("btn_printer_info", "Info")}"
                btnInfoPill.textSize = if (isCompactPortraitPhone && list.length() == 2) 12.5f else 13.5f
                btnInfoPill.setPadding(toPx(12), toPx(7), toPx(12), toPx(7))
                btnInfoPill.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = toPx(4)
                }
            } else {
                cardView.orientation = LinearLayout.HORIZONTAL
                cardView.gravity = Gravity.CENTER_VERTICAL
                cardView.setPadding(toPx(12), toPx(10), toPx(12), toPx(10))
                cardView.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(toPx(16), toPx(8), toPx(16), toPx(8))
                }

                mainAction.orientation = LinearLayout.HORIZONTAL
                mainAction.gravity = Gravity.CENTER_VERTICAL
                mainAction.setPadding(0, 0, toPx(6), 0)
                mainAction.layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )

                ivIcon.layoutParams = LinearLayout.LayoutParams(toPx(50), toPx(50)).apply {
                    marginEnd = toPx(12)
                }

                tvName.textSize = 18f
                tvName.gravity = Gravity.CENTER
                tvName.maxLines = 2
                tvName.layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )

                btnInfoPill.text = "ℹ"
                btnInfoPill.textSize = 16f
                btnInfoPill.setPadding(0, 0, 0, 0)
                btnInfoPill.gravity = Gravity.CENTER
                btnInfoPill.layoutParams = LinearLayout.LayoutParams(toPx(44), toPx(44)).apply {
                    marginStart = toPx(12)
                }
            }

            loadPrinterImageInto(ivIcon, printer.optString("model", ""), printer.optString("customImagePath", ""))

            tvName.text = printer.optString("name", getString(R.string.widget_printer_unknown))
            tvName.setTypeface(null, Typeface.BOLD)
            tvName.setTextColor(if (isNightMode) Color.WHITE else Color.BLACK)

            mainAction.isFocusable = true
            mainAction.isClickable = true
            mainAction.isLongClickable = true
            mainAction.onFocusChangeListener = View.OnFocusChangeListener { _, hF ->
                val drawable = cardView.background as? GradientDrawable
                if (hF) {
                    cardView.animate().scaleX(1.02f).scaleY(1.02f).translationZ(8f).setDuration(150).start()
                    cardView.backgroundTintList = null
                    drawable?.setStroke(8, targetFocusBorderColor)
                    tvName.setTextColor(if (isNightMode) Color.WHITE else Color.BLACK)
                } else {
                    cardView.animate().scaleX(1.0f).scaleY(1.0f).translationZ(0f).setDuration(150).start()
                    cardView.backgroundTintList = null
                    drawable?.setStroke(2, cardRestingStrokeColor)
                    tvName.setTextColor(if (isNightMode) Color.WHITE else Color.BLACK)
                }
            }

            mainAction.setOnClickListener {
                shouldRecreateOnReturn = true
                val targetActivityClass = if ((prefs.getString("app_device_role", "auto") ?: "auto") == "slave") CompanionRemoteActivity::class.java else WebViewActivity::class.java
                startActivity(Intent(this, targetActivityClass).apply {
                    putExtra("PRINTER_IP", printer.optString("ip", ""))
                    putExtra("PRINTER_PORT", printer.optString("port", "7125"))
                    if (printer.optString("defaultView", "") == "camera") putExtra("IS_CAMERA_VIEW", true)
                })
            }

            mainAction.setOnLongClickListener {
                showPillDialog(
                    printer.optString("name", getString(R.string.printer_default_label)),
                    arrayOf(getString(R.string.btn_edit_printer), getString(R.string.choose_default_view_title), getString(R.string.yes_delete)),
                    arrayOf(null, null, "#E53935")
                ) { action ->
                    when (action) {
                        0 -> startEditingPrinter(i, printer)
                        1 -> {
                            showPillDialog(getString(R.string.choose_default_view_title), arrayOf(getString(R.string.view_option_camera), getString(R.string.view_option_interface))) { whichView ->
                                printerStorageHelper.updatePrinterView(i, if (whichView == 0) "camera" else "interface")
                                applyLanguageAndRefreshUI(); showCenteredPillToast(getString(R.string.toast_view_changed_success))
                            }
                        }
                        else -> {
                            showPillDialog(getString(R.string.reset_confirm_msg), arrayOf(getString(R.string.yes_delete), getString(R.string.cancel)), arrayOf("#E53935", null)) { confirm ->
                                if (confirm == 0) {
                                    if (editingPrinterIndex == i) resetPrinterForm()
                                    printerStorageHelper.deletePrinter(i)
                                    applyLanguageAndRefreshUI()
                                }
                            }
                        }
                    }
                }
                true
            }

            btnInfoPill.apply {
                isAllCaps = false
                minWidth = 0
                minimumWidth = 0
                minHeight = 0
                minimumHeight = 0
                insetTop = 0
                insetBottom = 0
                insetLeft = 0
                insetRight = 0
                stateListAnimator = null
                elevation = 0f
                translationZ = 0f
                shapeAppearanceModel = pillShapeModel
                rippleColor = ColorStateList.valueOf(Color.TRANSPARENT)
                backgroundTintList = ColorStateList.valueOf(infoPillBgColor)
                setTextColor(infoPillTextColor)
                strokeWidth = toPx(1)
                strokeColor = ColorStateList.valueOf(infoPillRestingStrokeColor)
                isFocusable = true
                isClickable = true
                onFocusChangeListener = View.OnFocusChangeListener { v, hF ->
                    v.animate().scaleX(if (hF) 1.06f else 1.0f).scaleY(if (hF) 1.06f else 1.0f).setDuration(120).start()
                    if (v is MaterialButton) {
                        v.backgroundTintList = ColorStateList.valueOf(if (hF) infoPillFocusedBgColor else infoPillBgColor)
                        v.strokeWidth = if (hF) focusStrokePx else toPx(1)
                        v.strokeColor = ColorStateList.valueOf(if (hF) targetFocusBorderColor else infoPillRestingStrokeColor)
                    }
                }
                setOnClickListener { showPrinterInfoDialog(printer) }
            }

            mainActionViews.add(mainAction)
            infoPillViews.add(btnInfoPill)
            containerPrinters.addView(cardView)
        }

        // Explizite D-Pad-Fokusketten für Hardware-Fernbedienungen (Android TV)
        if (useHorizontalLayout) {
            for (idx in mainActionViews.indices) {
                mainActionViews[idx].nextFocusDownId = infoPillViews[idx].id
                infoPillViews[idx].nextFocusUpId = mainActionViews[idx].id
            }
            if (mainActionViews.size == 2) {
                mainActionViews[0].nextFocusRightId = mainActionViews[1].id
                mainActionViews[1].nextFocusLeftId = mainActionViews[0].id
                infoPillViews[0].nextFocusRightId = infoPillViews[1].id
                infoPillViews[1].nextFocusLeftId = infoPillViews[0].id
            }
        } else {
            for (idx in mainActionViews.indices) {
                mainActionViews[idx].nextFocusRightId = infoPillViews[idx].id
                mainActionViews[idx].nextFocusLeftId = mainActionViews[idx].id
                infoPillViews[idx].nextFocusLeftId = mainActionViews[idx].id
                infoPillViews[idx].nextFocusRightId = infoPillViews[idx].id

                if (idx + 1 < mainActionViews.size) {
                    mainActionViews[idx].nextFocusDownId = mainActionViews[idx + 1].id
                    mainActionViews[idx + 1].nextFocusUpId = mainActionViews[idx].id
                    infoPillViews[idx].nextFocusDownId = infoPillViews[idx + 1].id
                    infoPillViews[idx + 1].nextFocusUpId = infoPillViews[idx].id
                }
            }
        }

        val btnExit = findViewById<Button>(R.id.btnExitApp)
        btnExit?.layoutParams?.let { currentParams ->
            if (currentParams is LinearLayout.LayoutParams) {
                if (list.length() == 0 && !hasSeenWelcome) {
                    currentParams.topMargin = toPx(280)
                } else {
                    currentParams.topMargin = toPx(24)
                }
                btnExit.layoutParams = currentParams
            }
        }
    }

    private fun applyLanguageAndRefreshUI() {
        tvAddPrinterTitle.text = getString(
            if (containerAddPrinterForm.visibility == View.VISIBLE) {
                if (editingPrinterIndex != null) R.string.edit_printer_title else R.string.add_printer_up
            } else {
                R.string.add_printer_down
            }
        )
        tvNoPrinter.text = getString(R.string.no_printers)
        findViewById<Button>(R.id.btnSearchNetwork)?.text = getString(R.string.btn_search_network)
        findViewById<Button>(R.id.btnAddMainPrinter)?.text = getString(if (editingPrinterIndex != null) R.string.btn_save_changes else R.string.btn_add)
        findViewById<Button>(R.id.btnExitApp)?.text = getString(R.string.btn_exit)
        btnChoosePrinterImage.text = getSafeString("btn_choose_printer_image", "Eigenes Bild")

        etMainPrinterName.hint = getString(R.string.printer_name_hint); etMainPrinterIP.hint = getString(R.string.printer_ip_hint)
        etMainPrinterPort.hint = getString(R.string.printer_port_hint); actvMainPrinterModel.hint = getString(R.string.printer_model_hint)

        when (selectedSystemIndex) {
            0 -> btnSystemSelect.text = "Port: 4408"
            1 -> btnSystemSelect.text = "Port: 7125"
            2 -> btnSystemSelect.text = getString(R.string.system_manual)
        }
        loadPrinters()
    }

    private fun showCenteredPillToast(message: String) {
        val rootLayout = window.decorView.findViewById<ViewGroup>(android.R.id.content) ?: return
        val backgroundColor = ContextCompat.getColor(this, R.color.pill_normal_inactive)
        val textColorResource = ContextCompat.getColor(this, R.color.pill_normal_inactive_text)

        val pillView = TextView(this).apply {
            text = message; textSize = 16f; gravity = Gravity.CENTER; setTextColor(textColorResource)
            background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = 100f; setColor(backgroundColor); setStroke(4, textColorResource) }
            setPadding(toPx(50), toPx(35), toPx(50), toPx(35))
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; setMargins(toPx(50), 0, toPx(50), toPx(120)) }
        }
        val container = FrameLayout(this).apply { addView(pillView) }
        rootLayout.addView(container)
        mainHandler.postDelayed({ if (!isFinishing && !isDestroyed) rootLayout.removeView(container) }, 2200)
    }

    private fun showModelSelectionSearchDialog(title: String, allModels: Array<String>, onSelected: (String) -> Unit) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_view, null)
        val dialog = AlertDialog.Builder(this).setView(dialogView).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle).text = title
        val mainContainer = dialogView.findViewById<LinearLayout>(R.id.buttonContainer)

        val isNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val cardBgColor = ContextCompat.getColor(this, R.color.pill_normal_inactive)
        val textColor = ContextCompat.getColor(this, R.color.pill_normal_inactive_text)

        val etSearch = EditText(this).apply {
            hint = getString(R.string.search_model_hint); background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill_input)
            setPadding(toPx(24), toPx(16), toPx(24), toPx(16)); textSize = 15f; setTextColor(textColor); setHintTextColor(if (isNightMode) Color.GRAY else Color.parseColor("#757575"))
            isFocusable = true; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, toPx(16)) }
        }
        mainContainer.addView(etSearch)

        val scrollLayout = ScrollView(this).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, toPx(320)).apply { clipToPadding = false; clipChildren = false }; isVerticalScrollBarEnabled = true }
        val gridLayout = GridLayout(this).apply { columnCount = 2; alignmentMode = GridLayout.ALIGN_BOUNDS; isRowOrderPreserved = false; layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { clipToPadding = false; clipChildren = false } }
        scrollLayout.addView(gridLayout); mainContainer.addView(scrollLayout)

        fun populateList(filterText: String) {
            gridLayout.removeAllViews()
            allModels.filter { it.lowercase(Locale.getDefault()).contains(filterText.lowercase(Locale.getDefault())) }.forEach { modelName ->
                val kachel = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isFocusable = true; isClickable = true
                    background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_rounded)?.mutate(); backgroundTintList = ColorStateList.valueOf(cardBgColor); setPadding(toPx(16), toPx(20), toPx(16), toPx(20))
                    layoutParams = GridLayout.LayoutParams().apply { width = 0; height = ViewGroup.LayoutParams.WRAP_CONTENT; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(toPx(8), toPx(8), toPx(8), toPx(8)) }
                    onFocusChangeListener = View.OnFocusChangeListener { v, hasFocus ->
                        v.animate().scaleX(if (hasFocus) 1.05f else 1.0f).scaleY(if (hasFocus) 1.05f else 1.0f).setDuration(120).start()
                        (v.background as? GradientDrawable)?.setStroke(6, if (hasFocus) targetFocusBorderColor else (if (isNightMode) Color.parseColor("#4DFFFFFF") else Color.parseColor("#33000000")))
                    }
                    setOnClickListener { onSelected(modelName); dialog.dismiss() }
                }
                kachel.addView(ImageView(this).apply { layoutParams = LinearLayout.LayoutParams(toPx(64), toPx(64)).apply { setMargins(0, 0, 0, toPx(8)) }; scaleType = ImageView.ScaleType.CENTER_INSIDE; setImageResource(getPrinterImageResource(modelName)) })
                kachel.addView(TextView(this).apply { text = modelName; textSize = 14f; gravity = Gravity.CENTER; setTextColor(textColor); setTypeface(null, android.graphics.Typeface.BOLD); maxLines = 2 })
                gridLayout.addView(kachel)
            }
        }

        populateList("")
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { populateList(s?.toString() ?: "") }
            override fun afterTextChanged(s: Editable?) {}
        })

        dialog.setOnDismissListener { KlippShellApp.instance?.registerActiveDialog(null) }
        dialog.show()
        KlippShellApp.instance?.registerActiveDialog(dialog)
        etSearch.requestFocus()
        dialog.window?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    }

    private fun showPillDialog(title: String, items: Array<String>, hexColors: Array<String?>? = null, onSelected: (Int) -> Unit) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_view, null)
        val dialog = AlertDialog.Builder(this).setView(dialogView).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle)?.text = title
        val container = dialogView.findViewById<LinearLayout>(R.id.buttonContainer)

        val isNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val pVert = if (isAndroidTV() || (resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE) toPx(30) else toPx(14)

        items.forEachIndexed { index, itemText ->
            val btn = MaterialButton(this).apply {
                text = itemText; isAllCaps = false; textSize = 16f; cornerRadius = 100; setPadding(0, pVert, 0, pVert)
                val customHex = hexColors?.getOrNull(index)
                if (customHex != null) { backgroundTintList = ColorStateList.valueOf(Color.parseColor(customHex)); setTextColor(Color.WHITE) }
                else { backgroundTintList = ColorStateList.valueOf(if (isNightMode) Color.parseColor("#33FFFFFF") else Color.parseColor("#1A888888")); setTextColor(if (isNightMode) Color.WHITE else Color.BLACK) }
                isFocusable = true; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, toPx(10), 0, toPx(10)) }
                onFocusChangeListener = View.OnFocusChangeListener { v, hF ->
                    if (hF) { v.animate().scaleX(1.04f).scaleY(1.04f).translationZ(6f).setDuration(100).start(); (v as MaterialButton).strokeWidth = 8; v.strokeColor = ColorStateList.valueOf(targetFocusBorderColor) }
                    else { v.animate().scaleX(1.0f).scaleY(1.0f).translationZ(0f).setDuration(100).start(); (v as MaterialButton).strokeWidth = 0 }
                }
                setOnClickListener { onSelected(index); dialog.dismiss() }
            }
            container?.addView(btn)
        }
        dialog.setOnDismissListener { KlippShellApp.instance?.registerActiveDialog(null) }
        dialog.show()
        KlippShellApp.instance?.registerActiveDialog(dialog)
    }

    private fun showPermissionRationaleDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_view, null)
        val dialog = AlertDialog.Builder(this).setCancelable(false).setView(dialogView).create().apply { setCanceledOnTouchOutside(false); setOnKeyListener { _, keyCode, _ -> keyCode == KeyEvent.KEYCODE_BACK } }
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle)?.text = getString(R.string.perm_dialog_title)
        val mainContainer = dialogView.findViewById<LinearLayout>(R.id.buttonContainer)

        val isNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        mainContainer?.addView(TextView(this).apply { text = getString(R.string.perm_dialog_msg); textSize = 15f; setTextColor(if (isNightMode) Color.WHITE else Color.BLACK); setPadding(toPx(24), toPx(16), toPx(24), toPx(32)); gravity = Gravity.START }, 0)

        val pVert = if (isAndroidTV() || (resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE) toPx(30) else toPx(14)

        val btnAccept = MaterialButton(this).apply {
            text = getString(R.string.perm_dialog_btn); isAllCaps = false; textSize = 16f; cornerRadius = 100; setPadding(0, pVert, 0, pVert); backgroundTintList = ColorStateList.valueOf(Color.parseColor("#4CAF50")); setTextColor(Color.WHITE); isFocusable = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, toPx(16)) }
            onFocusChangeListener = View.OnFocusChangeListener { v, hF -> v.animate().scaleX(if (hF) 1.04f else 1.0f).scaleY(if (hF) 1.04f else 1.0f).translationZ(if (hF) 6f else 0f).setDuration(100).start(); if (v is MaterialButton) { v.strokeWidth = if (hF) 8 else 0; v.strokeColor = if (hF) ColorStateList.valueOf(targetFocusBorderColor) else null } }
            setOnClickListener { prefs.edit().putBoolean("has_shown_permissions", true).apply(); dialog.dismiss(); if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) requestNotificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) else checkAndRequestOverlayPermission() }
        }

        val btnDecline = MaterialButton(this).apply {
            text = getString(R.string.perm_dialog_btn_decline); isAllCaps = false; textSize = 16f; cornerRadius = 100; setPadding(0, pVert, 0, pVert); backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E53935")); setTextColor(Color.WHITE); isFocusable = true
            onFocusChangeListener = View.OnFocusChangeListener { v, hF -> v.animate().scaleX(if (hF) 1.04f else 1.0f).scaleY(if (hF) 1.04f else 1.0f).translationZ(if (hF) 6f else 0f).setDuration(100).start(); if (v is MaterialButton) { v.strokeWidth = if (hF) 8 else 0; v.strokeColor = if (hF) ColorStateList.valueOf(targetFocusBorderColor) else null } }
            setOnClickListener { dialog.dismiss(); exitAppCompletely() }
        }

        mainContainer?.addView(btnAccept); mainContainer?.addView(btnDecline)
        dialog.setOnDismissListener { KlippShellApp.instance?.registerActiveDialog(null) }
        dialog.show()
        KlippShellApp.instance?.registerActiveDialog(dialog)
        btnAccept.requestFocus()
    }

    private fun showOverlayPermissionRationaleDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_view, null)
        val dialog = AlertDialog.Builder(this).setCancelable(false).setView(dialogView).create().apply { setCanceledOnTouchOutside(false); setOnKeyListener { _, keyCode, _ -> keyCode == KeyEvent.KEYCODE_BACK } }
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle)?.text = getString(R.string.overlay_permission_title)
        val mainContainer = dialogView.findViewById<LinearLayout>(R.id.buttonContainer)

        val isNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        mainContainer?.addView(TextView(this).apply { text = getString(R.string.overlay_permission_desc); textSize = 15f; setTextColor(if (isNightMode) Color.WHITE else Color.BLACK); setPadding(toPx(24), toPx(16), toPx(24), toPx(32)); gravity = Gravity.START }, 0)

        val pVert = if (isAndroidTV() || (resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE) toPx(30) else toPx(14)

        val btnAccept = MaterialButton(this).apply {
            text = getString(R.string.overlay_permission_btn); isAllCaps = false; textSize = 16f; cornerRadius = 100; setPadding(0, pVert, 0, pVert); backgroundTintList = ColorStateList.valueOf(Color.parseColor("#4CAF50")); setTextColor(Color.WHITE); isFocusable = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, toPx(16)) }
            onFocusChangeListener = View.OnFocusChangeListener { v, hF -> v.animate().scaleX(if (hF) 1.04f else 1.0f).scaleY(if (hF) 1.04f else 1.0f).translationZ(if (hF) 6f else 0f).setDuration(100).start(); if (v is MaterialButton) { v.strokeWidth = if (hF) 8 else 0; v.strokeColor = if (hF) ColorStateList.valueOf(targetFocusBorderColor) else null } }
            setOnClickListener {
                dialog.dismiss()
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    requestOverlayPermissionLauncher.launch(intent)
                } catch (e: Exception) {
                    try {
                        val fallbackIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                        requestOverlayPermissionLauncher.launch(fallbackIntent)
                    } catch (ex: Exception) {
                        showCenteredPillToast(getString(R.string.toast_system_menu_error))
                        proceedWithAppInitialization()
                    }
                }
            }
        }

        val btnDecline = MaterialButton(this).apply {
            text = getString(R.string.perm_dialog_btn_decline); isAllCaps = false; textSize = 16f; cornerRadius = 100; setPadding(0, pVert, 0, pVert); backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E53935")); setTextColor(Color.WHITE); isFocusable = true
            onFocusChangeListener = View.OnFocusChangeListener { v, hF -> v.animate().scaleX(if (hF) 1.04f else 1.0f).scaleY(if (hF) 1.04f else 1.0f).translationZ(if (hF) 6f else 0f).setDuration(100).start(); if (v is MaterialButton) { v.strokeWidth = if (hF) 8 else 0; v.strokeColor = if (hF) ColorStateList.valueOf(targetFocusBorderColor) else null } }
            setOnClickListener { dialog.dismiss(); proceedWithAppInitialization() }
        }

        mainContainer?.addView(btnAccept); mainContainer?.addView(btnDecline)
        dialog.setOnDismissListener { KlippShellApp.instance?.registerActiveDialog(null) }
        dialog.show()
        KlippShellApp.instance?.registerActiveDialog(dialog)
        btnAccept.requestFocus()
    }

    override fun onDestroy() {
        if (tempPickedImagePath.isNotBlank() && tempPickedImagePath != originalEditingImagePath) {
            deleteFileQuietly(tempPickedImagePath)
        }
        mainHandler.removeCallbacksAndMessages(null)
        currentFocus?.clearFocus()
        super.onDestroy()
    }
}