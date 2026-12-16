package com.fayrooz.translator

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.roundToInt

class OverlaySubtitleController(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootContainer: FrameLayout? = null
    private var subtitleTextView: TextView? = null
    private var lockBadgeView: ImageView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var isLocked = false
    private var currentFontSize = 20f
    private var currentMaxLines = 3
    private var currentTextColor = Color.WHITE
    private var currentBgColor = Color.parseColor("#0F172A")
    private var currentBgOpacity = 0.82f

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (rootContainer != null) return

        val density = context.resources.displayMetrics.density
        val padH = (16 * density).roundToInt()
        val padV = (12 * density).roundToInt()

        val container = FrameLayout(context).apply {
            setPadding(padH, padV, padH, padV)
        }

        val tv = TextView(context).apply {
            text = ""
            textSize = currentFontSize
            maxLines = currentMaxLines
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(currentTextColor)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            setShadowLayer(4f, 1f, 1f, Color.argb(180, 0, 0, 0))
        }

        val lockIcon = ImageView(context).apply {
            setImageResource(android.R.drawable.ic_lock_idle_lock)
            setColorFilter(Color.argb(190, 255, 255, 255))
            visibility = if (isLocked) View.VISIBLE else View.GONE
            alpha = 0.75f
        }

        val textLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        val lockSize = (16 * density).roundToInt()
        val lockLp = FrameLayout.LayoutParams(lockSize, lockSize, Gravity.TOP or Gravity.END)

        container.addView(tv, textLp)
        container.addView(lockIcon, lockLp)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val screenWidth = context.resources.displayMetrics.widthPixels
        val params = WindowManager.LayoutParams(
            (screenWidth * 0.90f).roundToInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = (context.resources.displayMetrics.heightPixels * 0.70f).roundToInt()
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        container.setOnTouchListener { _, event ->
            if (isLocked) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).roundToInt()
                    params.y = initialY + (event.rawY - initialTouchY).roundToInt()
                    try {
                        windowManager.updateViewLayout(container, params)
                    } catch (_: Exception) {
                    }
                    true
                }
                else -> false
            }
        }

        rootContainer = container
        subtitleTextView = tv
        lockBadgeView = lockIcon
        layoutParams = params

        applyVisualStyle()
        windowManager.addView(container, params)
    }

    fun updateText(text: String) {
        subtitleTextView?.post {
            subtitleTextView?.text = text
            rootContainer?.visibility = if (text.isBlank()) View.INVISIBLE else View.VISIBLE
        }
    }

    fun updateStyle(
        fontSize: Float,
        maxLines: Int,
        textColor: Int,
        bgColor: Int,
        bgOpacity: Float,
        locked: Boolean
    ) {
        currentFontSize = fontSize.coerceIn(12f, 44f)
        currentMaxLines = maxLines.coerceIn(1, 8)
        currentTextColor = textColor
        currentBgColor = bgColor
        currentBgOpacity = bgOpacity.coerceIn(0f, 1f)
        isLocked = locked

        rootContainer?.post {
            applyVisualStyle()
        }
    }

    private fun applyVisualStyle() {
        val density = context.resources.displayMetrics.density
        val alphaInt = (currentBgOpacity * 255).roundToInt().coerceIn(0, 255)
        val argbBg = Color.argb(
            alphaInt,
            Color.red(currentBgColor),
            Color.green(currentBgColor),
            Color.blue(currentBgColor)
        )

        val bgDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 16 * density
            setColor(argbBg)
            if (alphaInt > 20) {
                setStroke((1 * density).roundToInt(), Color.argb((alphaInt * 0.35f).roundToInt(), 255, 255, 255))
            }
        }

        rootContainer?.background = bgDrawable
        subtitleTextView?.apply {
            textSize = currentFontSize
            maxLines = currentMaxLines
            setTextColor(currentTextColor)
        }
        lockBadgeView?.visibility = if (isLocked) View.VISIBLE else View.GONE
    }

    fun hide() {
        rootContainer?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        rootContainer = null
        subtitleTextView = null
        lockBadgeView = null
        layoutParams = null
    }
}
