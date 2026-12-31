package com.indianrailway.simulator2d

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Authentic backlit Indian Railways circular cab dial gauge:
 * - SPEEDOMETER mode: 0..160 km/h with speed-limit arc, counterweighted needle & digital readout
 * - PRESSURE mode: Brake Pipe / Air Pressure dial with recessed bezel & glass highlight
 */
class AnalogGaugeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var gaugeType = TYPE_SPEEDOMETER
    private var currentValue = 0f
    private var maxValue = 160f
    private var limitValue = 90f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private var bezelShader: LinearGradient? = null

    init {
        if (attrs != null) {
            val a = context.obtainStyledAttributes(attrs, R.styleable.AnalogGaugeView)
            gaugeType = a.getInt(R.styleable.AnalogGaugeView_gaugeType, TYPE_SPEEDOMETER)
            a.recycle()
        }
        maxValue = if (gaugeType == TYPE_PRESSURE) 120f else 160f
        arcPaint.style = Paint.Style.STROKE
    }

    fun setValue(value: Float) {
        this.currentValue = max(0f, min(maxValue, value))
        invalidate()
    }

    fun setLimitValue(limit: Float) {
        this.limitValue = limit
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val cx = w * 0.5f
        val cy = h * 0.5f
        val r = min(w, h) * 0.47f
        bezelShader = LinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(Color.parseColor("#7CA6C8"), Color.parseColor("#344E66"), Color.parseColor("#121E2B")),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val cx = w * 0.5f
        val cy = h * 0.5f
        val r = min(w, h) * 0.47f

        // Outer Metallic Bezel
        paint.style = Paint.Style.FILL
        paint.shader = bezelShader
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null

        // Inner Dial Face (Deep Locomotive Instrument Black)
        paint.color = Color.parseColor("#EE08111A")
        canvas.drawCircle(cx, cy, r * 0.90f, paint)

        // Inner Scale Ring Accent
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f
        paint.color = Color.parseColor("#407DA3C4")
        canvas.drawCircle(cx, cy, r * 0.81f, paint)
        paint.style = Paint.Style.FILL

        val arcR = r * 0.73f
        oval.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR)
        arcPaint.strokeWidth = r * 0.10f

        if (gaugeType == TYPE_PRESSURE) {
            arcPaint.color = Color.parseColor("#D32F2F")
            canvas.drawArc(oval, 135f, 65f, false, arcPaint)
            arcPaint.color = Color.parseColor("#FFA726")
            canvas.drawArc(oval, 200f, 70f, false, arcPaint)
            arcPaint.color = Color.parseColor("#26A69A")
            canvas.drawArc(oval, 270f, 135f, false, arcPaint)

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = max(7.5f, r * 0.11f)
            textPaint.color = Color.parseColor("#FFCDD2")
            canvas.drawText("BP", cx - r * 0.44f, cy + r * 0.22f, textPaint)
            textPaint.color = Color.parseColor("#FFE082")
            canvas.drawText("BRAKE", cx, cy - r * 0.46f, textPaint)
            textPaint.color = Color.parseColor("#80CBC4")
            canvas.drawText("OK", cx + r * 0.44f, cy + r * 0.22f, textPaint)
        } else {
            val limitSweep = min(270f, (limitValue / maxValue) * 270f)
            val amberStart = max(0f, limitSweep - 24f)
            arcPaint.color = Color.parseColor("#1B8A5A")
            canvas.drawArc(oval, 135f, amberStart, false, arcPaint)
            arcPaint.color = Color.parseColor("#FFB300")
            canvas.drawArc(oval, 135f + amberStart, min(24f, limitSweep), false, arcPaint)
            arcPaint.color = Color.parseColor("#D32F2F")
            canvas.drawArc(oval, 135f + limitSweep, 270f - limitSweep, false, arcPaint)
        }

        textPaint.color = Color.parseColor("#F0F4F8")
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = max(9.5f, r * 0.16f)
        textPaint.isFakeBoldText = true

        val steps = if (gaugeType == TYPE_PRESSURE) 6 else 8
        for (i in 0..(steps * 2)) {
            val frac = i / (steps * 2).toFloat()
            val deg = 135f + frac * 270f
            val rad = Math.toRadians(deg.toDouble())
            val major = (i % 2 == 0)
            val inner = if (major) r * 0.63f else r * 0.71f
            val x1 = cx + cos(rad).toFloat() * (r * 0.79f)
            val y1 = cy + sin(rad).toFloat() * (r * 0.79f)
            val x2 = cx + cos(rad).toFloat() * inner
            val y2 = cy + sin(rad).toFloat() * inner
            paint.color = if (major) Color.WHITE else Color.parseColor("#90A4AE")
            paint.strokeWidth = if (major) 2.2f else 1.2f
            canvas.drawLine(x1, y1, x2, y2, paint)

            if (major && ((i / 2) % 2 == 0 || gaugeType == TYPE_SPEEDOMETER)) {
                val labelVal = (frac * maxValue).roundToInt()
                val lx = cx + cos(rad).toFloat() * (r * 0.48f)
                val ly = cy + sin(rad).toFloat() * (r * 0.48f) + (r * 0.055f)
                canvas.drawText(labelVal.toString(), lx, ly, textPaint)
            }
        }

        if (gaugeType == TYPE_SPEEDOMETER) {
            textPaint.textSize = max(15f, r * 0.35f)
            textPaint.color = Color.parseColor("#FFFFFF")
            canvas.drawText(currentValue.roundToInt().toString(), cx, cy + r * 0.51f, textPaint)
            textPaint.textSize = max(8.5f, r * 0.14f)
            textPaint.color = Color.parseColor("#64B5F6")
            canvas.drawText("KM/H", cx, cy + r * 0.70f, textPaint)
        } else {
            textPaint.textSize = max(10f, r * 0.18f)
            textPaint.color = Color.parseColor("#FFD54F")
            canvas.drawText(
                String.format(Locale.US, "%.1f BAR", (currentValue / 120f) * 6.0f),
                cx, cy + r * 0.57f, textPaint
            )
        }

        // Needle Shadow & Pointer
        val valFrac = currentValue / maxValue
        val needleDeg = 135f + valFrac * 270f
        val nRad = Math.toRadians(needleDeg.toDouble())
        val nx = cx + cos(nRad).toFloat() * (r * 0.70f)
        val ny = cy + sin(nRad).toFloat() * (r * 0.70f)
        val tailX = cx - cos(nRad).toFloat() * (r * 0.17f)
        val tailY = cy - sin(nRad).toFloat() * (r * 0.17f)

        paint.color = Color.argb(130, 0, 0, 0)
        paint.strokeWidth = max(3.2f, r * 0.07f)
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(tailX + 2.5f, tailY + 2.5f, nx + 2.5f, ny + 2.5f, paint)

        paint.color = Color.parseColor("#FF3B30")
        paint.strokeWidth = max(2.8f, r * 0.055f)
        canvas.drawLine(tailX, tailY, nx, ny, paint)

        // Center Pin Cap (Sapphire Rim Shadow + Polished Brass / Chrome Hub)
        paint.color = Color.argb(125, 0, 0, 0)
        canvas.drawCircle(cx, cy + 1.5f, r * 0.148f, paint)
        paint.color = Color.parseColor("#B0C4D4")
        canvas.drawCircle(cx, cy, r * 0.13f, paint)
        paint.color = Color.parseColor("#FFB300")
        canvas.drawCircle(cx, cy, r * 0.08f, paint)
        paint.color = Color.parseColor("#0E1722")
        canvas.drawCircle(cx, cy, r * 0.036f, paint)

        // Glass Highlight Reflection Curve + Subtle Cyan Bezel Edge
        oval.set(cx - r * 0.78f, cy - r * 0.78f, cx + r * 0.78f, cy + r * 0.78f)
        arcPaint.color = Color.argb(38, 129, 212, 250)
        arcPaint.strokeWidth = r * 0.14f
        canvas.drawArc(oval, 200f, 110f, false, arcPaint)
    }

    companion object {
        const val TYPE_PRESSURE = 0
        const val TYPE_SPEEDOMETER = 1
    }
}

// Speedometer dial arc angle and needle damping calibration notes
