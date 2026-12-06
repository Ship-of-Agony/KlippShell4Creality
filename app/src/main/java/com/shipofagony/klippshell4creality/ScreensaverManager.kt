package com.shipofagony.klippshell4creality

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.drawable.DrawableCompat
import kotlinx.coroutines.*
import java.util.Locale

class ScreensaverManager(
    private val layoutScreensaver: FrameLayout,
    private val ivScreensaverLogo: ImageView,
    private val defaultDrawable: Drawable?,
    private val getThumbnailBitmap: () -> Bitmap?,
    private val getLastPrintState: () -> String,
    private val getLastProgressPercent: () -> Double,
    private val getCurrentGCodeFilename: () -> String,
    private val onDeactivateRequest: () -> Unit
) {

    private var screensaverJob: Job? = null
    private var screensaverTimeoutMs: Long = 0L
    var isInstantScreensaverActive: Boolean = false
        private set

    private var ivScreensaverProgressFill: ImageView? = null
    private var screensaverClipDrawable: ClipDrawable? = null
    private var cachedThumbnailBitmap: Bitmap? = null
    private var cachedProgressStep: Int = -1
    private var cachedFormattedTitle: String = ""
    private var cachedRawFilename: String = ""

    private var tvScreensaverProgress: TextView? = null
    private val screensaverHandler = Handler(Looper.getMainLooper())

    private val startScreensaverRunnable = Runnable { activateScreensaver() }

    init {
        layoutScreensaver.setOnClickListener {
            if (layoutScreensaver.visibility == View.VISIBLE) {
                onDeactivateRequest()
            }
        }
    }

    fun setTimeout(timeoutMs: Long) {
        this.screensaverTimeoutMs = timeoutMs
    }

    fun getTimeout(): Long = screensaverTimeoutMs

    fun setInstantActive(active: Boolean) {
        this.isInstantScreensaverActive = active
    }

    fun resetInactivityTimer(isCameraMode: Boolean, isInPiP: Boolean) {
        screensaverHandler.removeCallbacks(startScreensaverRunnable)
        if (isCameraMode && screensaverTimeoutMs > 0L && layoutScreensaver.visibility != View.VISIBLE && !isInPiP) {
            screensaverHandler.postDelayed(startScreensaverRunnable, screensaverTimeoutMs)
        }
    }

    fun stopTimer() {
        screensaverHandler.removeCallbacks(startScreensaverRunnable)
    }

    fun isVisible(): Boolean = layoutScreensaver.visibility == View.VISIBLE

    private fun applyBackgroundDimming() {
        val prefs = layoutScreensaver.context.getSharedPreferences("KlippShellPrefs", Context.MODE_PRIVATE)
        val dimPercent = prefs.getInt("screensaver_dim_percent", 85).coerceIn(20, 100)
        val alphaInt = ((dimPercent / 100f) * 255f).toInt().coerceIn(0, 255)
        layoutScreensaver.alpha = 1f
        layoutScreensaver.setBackgroundColor(Color.argb(alphaInt, 0, 0, 0))
    }

    private fun ensureOverlayViews() {
        val ctx = layoutScreensaver.context

        if (ivScreensaverProgressFill == null) {
            val logoLp = ivScreensaverLogo.layoutParams
            ivScreensaverProgressFill = ImageView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(logoLp.width, logoLp.height)
                scaleType = ivScreensaverLogo.scaleType
                visibility = View.GONE
            }
            layoutScreensaver.addView(ivScreensaverProgressFill)
        }

        if (tvScreensaverProgress == null) {
            tvScreensaverProgress = TextView(ctx).apply {
                textSize = 18f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            }
            layoutScreensaver.addView(tvScreensaverProgress)
        }
    }

    private fun bindProgressClipDrawable(bitmap: Bitmap) {
        if (cachedThumbnailBitmap === bitmap && screensaverClipDrawable != null) return
        cachedThumbnailBitmap = bitmap
        val res = layoutScreensaver.resources
        val tintedDrawable = DrawableCompat.wrap(BitmapDrawable(res, bitmap)).mutate().apply {
            DrawableCompat.setTint(this, Color.argb(145, 33, 150, 243))
            DrawableCompat.setTintMode(this, PorterDuff.Mode.SRC_ATOP)
        }
        val clip = ClipDrawable(tintedDrawable, Gravity.BOTTOM, ClipDrawable.VERTICAL)
        screensaverClipDrawable = clip
        ivScreensaverProgressFill?.setImageDrawable(clip)
    }

    private fun clearProgressOverlayCache() {
        cachedThumbnailBitmap = null
        screensaverClipDrawable = null
        cachedProgressStep = -1
        cachedRawFilename = ""
        cachedFormattedTitle = ""
        ivScreensaverProgressFill?.setImageDrawable(null)
        ivScreensaverProgressFill?.visibility = View.GONE
    }

    fun activateScreensaver() {
        screensaverHandler.removeCallbacks(startScreensaverRunnable)

        applyBackgroundDimming()
        ensureOverlayViews()
        clearProgressOverlayCache()

        layoutScreensaver.visibility = View.VISIBLE
        layoutScreensaver.bringToFront()
        layoutScreensaver.requestFocus()

        screensaverJob?.cancel()
        screensaverJob = CoroutineScope(Dispatchers.Main + Job()).launch {
            var posX = 150f
            var posY = 150f
            var speedX = 0.4f
            var speedY = 0.3f

            while (isActive) {
                val sw = layoutScreensaver.width
                val sh = layoutScreensaver.height
                val lw = ivScreensaverLogo.width
                val lh = ivScreensaverLogo.height

                val thumbnailBitmap = getThumbnailBitmap()
                val lastPrintState = getLastPrintState()
                val lastProgressPercent = getLastProgressPercent()
                val currentGCodeFilename = getCurrentGCodeFilename()

                val isActivePrint = thumbnailBitmap != null &&
                        (lastPrintState == "printing" || lastPrintState == "paused" || lastPrintState == "complete")

                if (isActivePrint) {
                    if (cachedThumbnailBitmap !== thumbnailBitmap) {
                        ivScreensaverLogo.setImageBitmap(thumbnailBitmap)
                        ivScreensaverLogo.alpha = 0.35f
                        bindProgressClipDrawable(thumbnailBitmap)
                    }
                    ivScreensaverProgressFill?.visibility = View.VISIBLE

                    val effectiveProgress = if (lastPrintState == "complete") 1.0 else lastProgressPercent.coerceIn(0.0, 1.0)
                    val progressPermille = (effectiveProgress * 1000).toInt()
                    if (progressPermille != cachedProgressStep) {
                        cachedProgressStep = progressPermille
                        screensaverClipDrawable?.level = progressPermille * 10

                        if (currentGCodeFilename != cachedRawFilename) {
                            cachedRawFilename = currentGCodeFilename
                            cachedFormattedTitle = PrinterAssetHelper.cleanPrintObjectName(currentGCodeFilename)
                        }
                        val progPercent = String.format(Locale.getDefault(), "%.1f%%", effectiveProgress * 100)
                        tvScreensaverProgress?.text = if (cachedFormattedTitle.isNotEmpty()) {
                            "$cachedFormattedTitle ($progPercent)"
                        } else {
                            progPercent
                        }
                    }
                    tvScreensaverProgress?.visibility = View.VISIBLE
                } else {
                    if (cachedThumbnailBitmap != null || ivScreensaverProgressFill?.visibility == View.VISIBLE) {
                        clearProgressOverlayCache()
                        defaultDrawable?.let { ivScreensaverLogo.setImageDrawable(it) }
                        ivScreensaverLogo.alpha = 0.45f
                    }
                    tvScreensaverProgress?.visibility = View.GONE
                }

                if (sw > 0 && sh > 0 && lw > 0 && lh > 0) {
                    val textHeight = tvScreensaverProgress?.takeIf { it.visibility == View.VISIBLE }?.height ?: 0
                    val bottomMargin = if (textHeight > 0) textHeight + 24 else 0
                    val maxLogoX = (sw - lw).toFloat().coerceAtLeast(0f)
                    val maxLogoY = (sh - lh - bottomMargin).toFloat().coerceAtLeast(0f)

                    posX += speedX
                    posY += speedY
                    if (posX <= 0f || posX >= maxLogoX) {
                        speedX *= -1f
                        posX = posX.coerceIn(0f, maxLogoX)
                    }
                    if (posY <= 0f || posY >= maxLogoY) {
                        speedY *= -1f
                        posY = posY.coerceIn(0f, maxLogoY)
                    }
                    ivScreensaverLogo.x = posX
                    ivScreensaverLogo.y = posY

                    ivScreensaverProgressFill?.let { fillView ->
                        if (fillView.visibility == View.VISIBLE) {
                            fillView.x = posX
                            fillView.y = posY
                        }
                    }

                    tvScreensaverProgress?.let { tv ->
                        if (tv.visibility == View.VISIBLE) {
                            val centeredX = posX + (lw - tv.width) / 2f
                            val maxTextX = (sw - tv.width).toFloat().coerceAtLeast(0f)
                            tv.x = centeredX.coerceIn(0f, maxTextX)
                            tv.y = posY + lh + 12f
                        }
                    }
                }
                delay(32)
            }
        }
    }

    fun deactivateScreensaver(globalFallback: Long) {
        screensaverJob?.cancel()
        screensaverJob = null
        clearProgressOverlayCache()
        defaultDrawable?.let { ivScreensaverLogo.setImageDrawable(it) }
        ivScreensaverLogo.alpha = 0.45f
        layoutScreensaver.visibility = View.GONE
        if (isInstantScreensaverActive) {
            isInstantScreensaverActive = false
            screensaverTimeoutMs = globalFallback
        }
    }

    fun destroy() {
        screensaverHandler.removeCallbacks(startScreensaverRunnable)
        screensaverJob?.cancel()
        screensaverJob = null
        clearProgressOverlayCache()
    }
}