package com.shipofagony.klippshell4creality

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.cardview.widget.CardView
import com.google.android.material.button.MaterialButton
import java.lang.ref.WeakReference

object NotificationManager {

    private var activePopupViewRef: WeakReference<View>? = null
    private var activeContainerRef: WeakReference<ViewGroup>? = null
    private var currentDismissCallback: (() -> Unit)? = null

    fun hasActivePopup(): Boolean {
        val view = activePopupViewRef?.get() ?: return false
        val container = activeContainerRef?.get()
        return if (container != null) {
            container.visibility == View.VISIBLE && view.parent === container
        } else {
            view.isShown
        }
    }

    fun focusActivePopup(): Boolean {
        val view = activePopupViewRef?.get() ?: return false
        val container = activeContainerRef?.get()
        if (container != null) {
            if (container.visibility != View.VISIBLE) return false
            container.elevation = 60.toPx(container.context).toFloat()
            container.translationZ = 60.toPx(container.context).toFloat()
            container.bringToFront()
        } else if (!view.isShown) {
            return false
        }
        view.elevation = 60.toPx(view.context).toFloat()
        view.translationZ = 60.toPx(view.context).toFloat()
        view.bringToFront()

        val btnDismiss = view.findViewById<MaterialButton>(R.id.btnNotifyDismiss) ?: return false
        applyTvFocusLock(btnDismiss)
        return true
    }

    /**
     * Schiebt eine moderne, semi-transparente Kachel in den Bildschirm.
     * Gilt einheitlich für Einstellungen (Vorschau), Live-Druck (WebViewActivity) und Hintergrund-Worker.
     */
    fun showLivePopup(
        context: Context,
        prefKey: String,
        titleResId: Int,
        messageResId: Int,
        thumbnail: Bitmap? = null,
        customMessage: String? = null,
        onDismiss: (() -> Unit)? = null
    ) {
        if (context is Activity && (context.isFinishing || context.isDestroyed)) {
            return
        }

        val prefs = context.getSharedPreferences("KlippShellPrefs", Context.MODE_PRIVATE)
        val isDefaultEnabled = true

        val isSettingsContext = context is SettingsActivity
        val isPopupAllowed = if (isSettingsContext) true else prefs.getBoolean(prefKey, isDefaultEnabled)

        if (!isPopupAllowed) return

        dismissActivePopup()
        this.currentDismissCallback = onDismiss

        try {
            val inflater = LayoutInflater.from(context)

            if (context is WebViewActivity) {
                val webContainer = context.findViewById<ViewGroup>(R.id.containerWebNotification)

                if (webContainer != null) {
                    val notifyView = inflater.inflate(R.layout.dialog_notification, webContainer, false)
                    activePopupViewRef = WeakReference(notifyView)
                    activeContainerRef = WeakReference(webContainer)

                    setupPopupContent(context, notifyView, prefKey, titleResId, messageResId, thumbnail, customMessage)

                    webContainer.removeAllViews()
                    webContainer.addView(notifyView)

                    webContainer.visibility = View.VISIBLE
                    webContainer.elevation = 60.toPx(context).toFloat()
                    webContainer.translationZ = 60.toPx(context).toFloat()
                    webContainer.bringToFront()

                    notifyView.elevation = 60.toPx(context).toFloat()
                    notifyView.translationZ = 60.toPx(context).toFloat()
                    notifyView.bringToFront()

                    val slideIn = AnimationUtils.loadAnimation(context, android.R.anim.slide_in_left)
                    notifyView.startAnimation(slideIn)

                    val btnDismiss = notifyView.findViewById<MaterialButton>(R.id.btnNotifyDismiss)
                    applyTvFocusLock(btnDismiss)
                    return
                }
            }

            val activity = context as? Activity
            val rootLayout = activity?.window?.decorView?.findViewById<ViewGroup>(android.R.id.content)

            if (rootLayout != null) {
                val notifyView = inflater.inflate(R.layout.dialog_notification, rootLayout, false)
                activePopupViewRef = WeakReference(notifyView)
                activeContainerRef = null

                setupPopupContent(context, notifyView, prefKey, titleResId, messageResId, thumbnail, customMessage)

                val lp = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.BOTTOM
                    setMargins(20.toPx(context), 0, 20.toPx(context), 40.toPx(context))
                }
                notifyView.layoutParams = lp
                rootLayout.addView(notifyView)

                notifyView.elevation = 60.toPx(context).toFloat()
                notifyView.translationZ = 60.toPx(context).toFloat()
                notifyView.bringToFront()

                val slideIn = AnimationUtils.loadAnimation(context, android.R.anim.slide_in_left)
                notifyView.startAnimation(slideIn)

                val btnDismiss = notifyView.findViewById<MaterialButton>(R.id.btnNotifyDismiss)
                applyTvFocusLock(btnDismiss)
            }

        } catch (e: Exception) {
            Log.e("KlippShell", "Fehler beim Anzeigen des Live-Popups", e)
        }
    }

    private fun applyTvFocusLock(btnDismiss: MaterialButton) {
        btnDismiss.isFocusable = true
        btnDismiss.isFocusableInTouchMode = true
        btnDismiss.nextFocusUpId = btnDismiss.id
        btnDismiss.nextFocusDownId = btnDismiss.id
        btnDismiss.nextFocusLeftId = btnDismiss.id
        btnDismiss.nextFocusRightId = btnDismiss.id

        btnDismiss.onFocusChangeListener = View.OnFocusChangeListener { v, hasFocus ->
            v.animate()
                .scaleX(if (hasFocus) 1.05f else 1.0f)
                .scaleY(if (hasFocus) 1.05f else 1.0f)
                .setDuration(120)
                .start()
            if (v is MaterialButton) {
                v.strokeWidth = if (hasFocus) 6 else 0
                v.strokeColor = if (hasFocus) ColorStateList.valueOf(Color.WHITE) else null
            }
        }

        btnDismiss.post {
            btnDismiss.requestFocus()
        }
    }

    private fun applyGlassBackground(context: Context, rootView: View, container: LinearLayout, colorHexWithAlpha: String) {
        (rootView as? CardView)?.apply {
            setCardBackgroundColor(Color.TRANSPARENT)
            cardElevation = 0f
        }
        (container.parent as? CardView)?.apply {
            setCardBackgroundColor(Color.TRANSPARENT)
            cardElevation = 0f
        }

        container.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 18.toPx(context).toFloat()
            setColor(Color.parseColor(colorHexWithAlpha))
            setStroke(2.toPx(context), Color.parseColor("#4DFFFFFF"))
        }
    }

    private fun setupPopupContent(
        context: Context,
        view: View,
        prefKey: String,
        titleResId: Int,
        messageResId: Int,
        thumbnail: Bitmap?,
        customMessage: String?
    ) {
        val container = view.findViewById<LinearLayout>(R.id.containerNotification)
        val ivIcon = view.findViewById<ImageView>(R.id.ivNotifyIcon)
        val tvTitle = view.findViewById<TextView>(R.id.tvNotifyTitle)
        val tvMessage = view.findViewById<TextView>(R.id.tvNotifyMessage)
        val btnDismiss = view.findViewById<MaterialButton>(R.id.btnNotifyDismiss)

        tvTitle.text = context.getString(titleResId)
        tvMessage.text = if (!customMessage.isNullOrBlank()) customMessage else context.getString(messageResId)

        val bgColorHex = when {
            prefKey.contains("error") -> "#C7B71C1C"
            prefKey.contains("paused") -> "#C7E65100"
            prefKey.contains("offline") -> "#C7F57C00"
            prefKey.contains("100") -> "#C71B5E20"
            else -> "#C70D47A1"
        }
        applyGlassBackground(context, view, container, bgColorHex)

        if (thumbnail != null && (prefKey.contains("50") || prefKey.contains("75") || prefKey.contains("90") || prefKey.contains("100") || prefKey.contains("first_layer"))) {
            ivIcon.setImageBitmap(thumbnail)
            ivIcon.scaleType = ImageView.ScaleType.CENTER_CROP
            btnDismiss.text = if (prefKey.contains("100")) {
                context.getString(R.string.notify_btn_success)
            } else {
                context.getString(R.string.notify_btn_default)
            }
        } else {
            when {
                prefKey.contains("error") -> {
                    ivIcon.setImageResource(android.R.drawable.ic_delete)
                    btnDismiss.text = context.getString(R.string.notify_btn_error)
                }
                prefKey.contains("paused") -> {
                    ivIcon.setImageResource(android.R.drawable.ic_dialog_alert)
                    btnDismiss.text = context.getString(R.string.notify_btn_offline)
                }
                prefKey.contains("offline") -> {
                    ivIcon.setImageResource(android.R.drawable.ic_dialog_alert)
                    btnDismiss.text = context.getString(R.string.notify_btn_offline)
                }
                prefKey.contains("100") -> {
                    ivIcon.setImageResource(android.R.drawable.ic_dialog_info)
                    btnDismiss.text = context.getString(R.string.notify_btn_success)
                }
                else -> {
                    ivIcon.setImageResource(android.R.drawable.ic_dialog_info)
                    btnDismiss.text = context.getString(R.string.notify_btn_default)
                }
            }
        }

        btnDismiss.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#4CAF50"))
        btnDismiss.setTextColor(Color.WHITE)
        btnDismiss.cornerRadius = 100

        btnDismiss.setOnClickListener {
            dismissActivePopupWithCallback()
        }
    }

    fun dismissActivePopupWithCallback() {
        val callback = currentDismissCallback
        dismissActivePopup()
        callback?.invoke()
    }

    fun dismissActivePopup() {
        try {
            val view = activePopupViewRef?.get()
            view?.clearAnimation()
            val webContainer = activeContainerRef?.get()
            if (webContainer != null) {
                webContainer.visibility = View.GONE
                webContainer.removeAllViews()
            } else if (view != null) {
                val parent = view.parent as? ViewGroup
                parent?.removeView(view)
            }
        } catch (e: Exception) {
            Log.e("KlippShell", "Fehler beim Entfernen der Popup-View", e)
        } finally {
            activePopupViewRef = null
            activeContainerRef = null
            currentDismissCallback = null
        }
    }

    private fun Int.toPx(context: Context): Int {
        return (this * context.resources.displayMetrics.density).toInt()
    }
}