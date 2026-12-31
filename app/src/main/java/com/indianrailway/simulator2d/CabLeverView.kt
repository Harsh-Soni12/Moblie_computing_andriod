package com.indianrailway.simulator2d

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Ergonomic vertical glass cab throttle/brake slider (and drive-gear selector)
 * with illuminated active notch glow, hold-or-drag continuous input,
 * quick tap +/-1 notch stepping, configurable spring-back, and haptic detents.
 */
class CabLeverView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    fun interface OnLeverChangeListener {
        fun onLeverChanged(value: Float, fromUser: Boolean)
    }

    private var leverMode = MODE_THROTTLE_BRAKE
    private var leverValue = 0f
    private var lastNotchStep = Int.MIN_VALUE
    private var listener: OnLeverChangeListener? = null
    private val saveManager = GameSaveManager(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val panelRect = RectF()
    private val trackRect = RectF()
    private val fillRect = RectF()
    private val handleRect = RectF()
    private val shaderMatrix = Matrix()

    private var housingShader: LinearGradient? = null
    private var throttleFillShader: LinearGradient? = null
    private var brakeFillShader: LinearGradient? = null
    private var thumbChromeShader: LinearGradient? = null
    private val notchGlowGreen = RadialGradient(
        0f, 0f, 1f,
        Color.argb(145, 46, 230, 138), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )
    private val notchGlowAmber = RadialGradient(
        0f, 0f, 1f,
        Color.argb(165, 255, 159, 28), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )
    private val notchGlowRed = RadialGradient(
        0f, 0f, 1f,
        Color.argb(165, 255, 75, 75), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )

    private var downY = 0f
    private var downTimeMs = 0L
    private var valueBeforeTouch = 0f
    private var draggedDuringGesture = false

    init {
        if (attrs != null) {
            val a = context.obtainStyledAttributes(attrs, R.styleable.CabLeverView)
            leverMode = a.getInt(R.styleable.CabLeverView_leverMode, MODE_THROTTLE_BRAKE)
            a.recycle()
        }
        leverValue = if (leverMode == MODE_DRIVE_GEAR) 1.0f else 0.0f
        lastNotchStep = if (leverMode == MODE_DRIVE_GEAR) leverValue.roundToInt() else 0
        strokePaint.style = Paint.Style.STROKE
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        housingShader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            Color.parseColor("#CC112A3F"), Color.parseColor("#D906131F"), Shader.TileMode.CLAMP
        )

        val padY = max(20f, h * 0.11f)
        val midY = h * 0.5f
        throttleFillShader = LinearGradient(
            0f, padY, 0f, midY,
            Color.parseColor("#FF9F1C"), Color.parseColor("#27966A"), Shader.TileMode.CLAMP
        )
        brakeFillShader = LinearGradient(
            0f, midY, 0f, h - padY,
            Color.parseColor("#D97706"), Color.parseColor("#E34D4D"), Shader.TileMode.CLAMP
        )
        thumbChromeShader = LinearGradient(
            0f, -18f, 0f, 18f,
            Color.parseColor("#E8EFF6"), Color.parseColor("#6E7E8D"), Shader.TileMode.CLAMP
        )
    }

    private fun triggerNotchHaptic(newNotch: Int) {
        if (newNotch == lastNotchStep) return
        lastNotchStep = newNotch
        if (!saveManager.isVibrationEnabled()) return
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator != null && vibrator.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(14L, 95))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(14L)
            }
        }
    }

    fun setLeverMode(mode: Int) {
        this.leverMode = mode
        leverValue = if (mode == MODE_DRIVE_GEAR) 1.0f else 0.0f
        lastNotchStep = if (mode == MODE_DRIVE_GEAR) leverValue.roundToInt() else 0
        invalidate()
    }

    fun setLeverValue(value: Float) {
        this.leverValue = max(-1f, min(1f, value))
        lastNotchStep = if (leverMode == MODE_DRIVE_GEAR) {
            leverValue.roundToInt()
        } else {
            quantizeThrottleNotch(leverValue)
        }
        invalidate()
    }

    fun getLeverValue(): Float = leverValue

    fun setOnLeverChangeListener(listener: OnLeverChangeListener?) {
        this.listener = listener
    }

    fun setOnLeverChangeListener(listener: (Float, Boolean) -> Unit) {
        this.listener = OnLeverChangeListener(listener)
    }

    private fun stepNotchFrom(baseValue: Float, delta: Int) {
        val currentStep = quantizeThrottleNotch(baseValue)
        val nextStep = max(-4, min(8, currentStep + delta))
        val nextVal = when {
            nextStep > 0 -> nextStep / 8f
            nextStep < 0 -> nextStep / 4f
            else -> 0f
        }
        leverValue = nextVal
        triggerNotchHaptic(nextStep)
        invalidate()
        listener?.onLeverChanged(leverValue, true)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val padX = max(4f, w * 0.08f)
        val padY = max(4f, h * 0.03f)
        panelRect.set(padX, padY, w - padX, h - padY)
        val radius = min(w * 0.28f, 22f)

        paint.style = Paint.Style.FILL
        paint.shader = housingShader
        canvas.drawRoundRect(panelRect, radius, radius, paint)
        paint.shader = null

        val activeNotch = if (leverMode == MODE_DRIVE_GEAR) leverValue.roundToInt() else quantizeThrottleNotch(leverValue)

        strokePaint.strokeWidth = 1.8f
        strokePaint.color = when {
            activeNotch > 0 -> Color.parseColor("#8038BDF8")
            activeNotch < 0 -> Color.parseColor("#80FF5252")
            else -> Color.parseColor("#665EC8F2")
        }
        canvas.drawRoundRect(panelRect, radius, radius, strokePaint)
        paint.color = Color.argb(56, 129, 212, 250)
        canvas.drawRoundRect(
            panelRect.left + 8f, panelRect.top + 1.5f,
            panelRect.right - 8f, panelRect.top + 3.2f, 2f, 2f, paint
        )

        val scaleX = if (leverMode == MODE_THROTTLE_BRAKE) w * 0.21f else w * 0.5f
        val cx = if (leverMode == MODE_THROTTLE_BRAKE) w * 0.63f else w * 0.5f
        val topY = panelRect.top + max(24f, h * 0.12f)
        val botY = panelRect.bottom - max(22f, h * 0.11f)
        val midY = (topY + botY) * 0.5f
        val spanHalf = (botY - topY) * 0.5f

        textPaint.textSize = max(10f, w * 0.145f)
        if (leverMode == MODE_DRIVE_GEAR) {
            textPaint.color = if (leverValue > 0.5f) Color.parseColor("#2EE68A") else Color.parseColor("#90A6B8")
            canvas.drawText("FWD", cx, topY - 8f, textPaint)
            textPaint.color = if (leverValue < -0.5f) Color.parseColor("#FF6B6B") else Color.parseColor("#90A6B8")
            canvas.drawText("REV", cx, botY + textPaint.textSize + 2f, textPaint)
        } else {
            val holdLocked = !saveManager.isLeverSpringBackEnabled()
            textPaint.color = if (leverValue > 0.08f) Color.parseColor("#FFD54F") else if (holdLocked) Color.parseColor("#2EE68A") else Color.parseColor("#8FD0E8")
            canvas.drawText(if (holdLocked) "HOLD" else "PWR", w * 0.5f, topY - 8f, textPaint)
            textPaint.color = if (leverValue < -0.08f) Color.parseColor("#FF6B6B") else Color.parseColor("#A9BAC8")
            canvas.drawText("BRK", w * 0.5f, botY + textPaint.textSize + 2f, textPaint)
        }

        val trackHalfW = max(6f, w * 0.115f)
        trackRect.set(cx - trackHalfW, topY, cx + trackHalfW, botY)
        paint.color = Color.parseColor("#050C14")
        canvas.drawRoundRect(trackRect, trackHalfW, trackHalfW, paint)
        strokePaint.strokeWidth = 1.2f
        strokePaint.color = Color.parseColor("#4056BFE8")
        canvas.drawRoundRect(trackRect, trackHalfW, trackHalfW, strokePaint)

        val tickCount = if (leverMode == MODE_DRIVE_GEAR) 2 else 8
        for (i in -tickCount..tickCount) {
            val frac = i / tickCount.toFloat()
            val ty = midY - frac * spanHalf
            val isCenter = (i == 0)
            val isMajor = isCenter || (leverMode == MODE_THROTTLE_BRAKE && i % 2 == 0) || (leverMode == MODE_DRIVE_GEAR)
            val isActiveTick = if (leverMode == MODE_THROTTLE_BRAKE) {
                (activeNotch > 0 && i == activeNotch) ||
                    (activeNotch < 0 && i == activeNotch * 2) ||
                    (activeNotch == 0 && isCenter)
            } else {
                (activeNotch > 0 && i == 2) || (activeNotch < 0 && i == -2) || (activeNotch == 0 && isCenter)
            }
            val tickLen = if (isCenter) trackHalfW + 8f else if (isMajor) trackHalfW + 5f else trackHalfW + 2f
            strokePaint.strokeWidth = if (isActiveTick) 3.0f else if (isCenter) 2.2f else 1.3f
            strokePaint.color = when {
                isActiveTick && i > 0 -> Color.parseColor("#2EE68A")
                isActiveTick && i < 0 -> Color.parseColor("#FF5252")
                isActiveTick -> Color.parseColor("#8FD0E8")
                isCenter -> Color.parseColor("#D8E6F2")
                i > 0 -> Color.parseColor("#4D2EE68A")
                else -> Color.parseColor("#4DFF6B6B")
            }
            canvas.drawLine(cx - tickLen, ty, cx + tickLen, ty, strokePaint)

            // Draw crisp P1..P8 / N / B2 / EM scale labels on the left rail
            if (leverMode == MODE_THROTTLE_BRAKE && (i > 0 && i % 2 == 0 || i == 0 || i == -4 || i == -8)) {
                val label = when {
                    i > 0 -> "P$i"
                    i == 0 -> "N"
                    i == -4 -> "B2"
                    else -> "EM"
                }
                textPaint.textSize = max(8.5f, w * 0.118f)
                textPaint.color = when {
                    isActiveTick && i > 0 -> Color.parseColor("#2EE68A")
                    isActiveTick && i < 0 -> Color.parseColor("#FF5252")
                    isActiveTick -> Color.parseColor("#FFFFFF")
                    i > 0 -> Color.parseColor("#9EC5D8")
                    i == 0 -> Color.parseColor("#D8E6F2")
                    else -> Color.parseColor("#D98686")
                }
                canvas.drawText(label, scaleX, ty + textPaint.textSize * 0.34f, textPaint)
            }
        }

        val thumbY = midY - (leverValue * spanHalf)
        if (leverMode == MODE_THROTTLE_BRAKE) {
            if (leverValue > 0.04f) {
                fillRect.set(cx - trackHalfW + 2f, thumbY, cx + trackHalfW - 2f, midY)
                paint.shader = throttleFillShader
                canvas.drawRoundRect(fillRect, trackHalfW - 2f, trackHalfW - 2f, paint)
                paint.shader = null
            } else if (leverValue < -0.04f) {
                fillRect.set(cx - trackHalfW + 2f, midY, cx + trackHalfW - 2f, thumbY)
                paint.shader = brakeFillShader
                canvas.drawRoundRect(fillRect, trackHalfW - 2f, trackHalfW - 2f, paint)
                paint.shader = null
            }
        }

        // Active notch glow halo behind thumb grip
        val gripHalfW = max(15f, if (leverMode == MODE_THROTTLE_BRAKE) w * 0.26f else w * 0.34f)
        val gripHalfH = max(13f, min(20f, h * 0.095f))
        if (activeNotch != 0) {
            val glowShader = when {
                activeNotch >= 7 -> notchGlowAmber
                activeNotch > 0 -> notchGlowGreen
                else -> notchGlowRed
            }
            val glowR = gripHalfW * 1.45f
            shaderMatrix.reset()
            shaderMatrix.setScale(glowR, glowR)
            shaderMatrix.postTranslate(cx, thumbY)
            glowShader.setLocalMatrix(shaderMatrix)
            paint.shader = glowShader
            canvas.drawCircle(cx, thumbY, glowR, paint)
            paint.shader = null
        }

        handleRect.set(cx - gripHalfW, thumbY - gripHalfH, cx + gripHalfW, thumbY + gripHalfH)
        paint.color = Color.argb(120, 0, 0, 0)
        canvas.drawRoundRect(
            handleRect.left, handleRect.top + 3f,
            handleRect.right, handleRect.bottom + 3f, 10f, 10f, paint
        )

        canvas.save()
        canvas.translate(0f, thumbY)
        paint.shader = thumbChromeShader
        handleRect.set(cx - gripHalfW, -gripHalfH, cx + gripHalfW, gripHalfH)
        canvas.drawRoundRect(handleRect, 10f, 10f, paint)
        paint.shader = null

        val rimColor: Int
        val badgeText: String
        if (leverMode == MODE_DRIVE_GEAR) {
            when {
                leverValue > 0.5f -> {
                    rimColor = Color.parseColor("#2EE68A")
                    badgeText = "FWD"
                }
                leverValue < -0.5f -> {
                    rimColor = Color.parseColor("#FF5252")
                    badgeText = "REV"
                }
                else -> {
                    rimColor = Color.parseColor("#FF9F1C")
                    badgeText = "SLOW"
                }
            }
        } else {
            val notch = quantizeThrottleNotch(leverValue)
            when {
                notch > 0 -> {
                    rimColor = if (notch >= 7) Color.parseColor("#FF9F1C") else Color.parseColor("#2EE68A")
                    badgeText = "P$notch"
                }
                notch < 0 -> {
                    rimColor = Color.parseColor("#FF5252")
                    badgeText = if (leverValue < -0.88f) "E-BRK" else "B${abs(notch)}"
                }
                else -> {
                    rimColor = Color.parseColor("#8FD0E8")
                    badgeText = "N"
                }
            }
        }

        strokePaint.strokeWidth = 2.4f
        strokePaint.color = rimColor
        canvas.drawRoundRect(handleRect, 10f, 10f, strokePaint)

        // Tactile machined grip ridges on outer grip wings
        paint.color = Color.argb(72, 12, 24, 38)
        canvas.drawRoundRect(handleRect.left + 4f, -gripHalfH + 3.5f, handleRect.right - 4f, -gripHalfH + 5.3f, 2f, 2f, paint)
        canvas.drawRoundRect(handleRect.left + 4f, gripHalfH - 5.3f, handleRect.right - 4f, gripHalfH - 3.5f, 2f, 2f, paint)

        textPaint.color = Color.parseColor("#081827")
        textPaint.textSize = max(11f, gripHalfH * 0.92f)
        canvas.drawText(badgeText, cx, textPaint.textSize * 0.35f, textPaint)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        val h = height
        if (h <= 0) return super.onTouchEvent(event)

        val padY = max(4f, h * 0.03f)
        val topY = padY + max(22f, h * 0.11f)
        val botY = (h - padY) - max(22f, h * 0.11f)
        val span = max(1f, botY - topY)
        val midY = (topY + botY) * 0.5f

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downY = event.y
                downTimeMs = SystemClock.uptimeMillis()
                valueBeforeTouch = leverValue
                draggedDuringGesture = false
                applyTouchPosition(event.y, topY, span)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (abs(event.y - downY) >= touchSlop * 0.5f) {
                    draggedDuringGesture = true
                }
                applyTouchPosition(event.y, topY, span)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // Keep exact tapped/dragged P1..P8 notch held when sticky hold is enabled (default).
                // Only spring back to Neutral on release if user explicitly opted into spring-back in Settings.
                if (leverMode == MODE_THROTTLE_BRAKE && saveManager.isLeverSpringBackEnabled() && leverValue != 0f) {
                    leverValue = 0f
                    triggerNotchHaptic(0)
                    invalidate()
                    listener?.onLeverChanged(0f, true)
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    private fun applyTouchPosition(touchY: Float, topY: Float, span: Float) {
        val normY = 1.0f - (2.0f * ((touchY - topY) / span))
        val clamped = max(-1f, min(1f, normY))

        if (leverMode == MODE_DRIVE_GEAR) {
            leverValue = when {
                clamped > 0.33f -> 1.0f
                clamped < -0.33f -> -1.0f
                else -> 0.0f
            }
            triggerNotchHaptic(leverValue.roundToInt())
        } else {
            leverValue = when {
                abs(clamped) < 0.09f -> 0f
                clamped > 0f -> max(1, min(8, (clamped * 8f).roundToInt())) / 8f
                else -> clamped
            }
            triggerNotchHaptic(quantizeThrottleNotch(leverValue))
        }

        invalidate()
        listener?.onLeverChanged(leverValue, true)
    }

    companion object {
        const val MODE_DRIVE_GEAR = 0
        const val MODE_THROTTLE_BRAKE = 1

        private fun quantizeThrottleNotch(value: Float): Int = when {
            value > 0.08f -> max(1, min(8, (value * 8f).roundToInt()))
            value < -0.08f -> -max(1, min(4, (abs(value) * 4f).roundToInt()))
            else -> 0
        }
    }
}

// Throttle notch detent snap and touch drag response notes
