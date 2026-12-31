package com.indianrailway.simulator2d

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin

/**
 * Cinematic animated railway background for Splash & Main Menu:
 * - Atmospheric twilight sky with stars & moonlit halo
 * - Floating golden dust embers & misty hill parallax
 * - Steel bridge truss & animated Classic Steam Express with volumetric headlight beam & smoke
 */
class MenuBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val nosePath = Path()
    private val shaderMatrix = Matrix()

    private val embers = Array(28) { FloatArray(4) }
    private val stars = Array(40) { FloatArray(3) }

    private var skyShader: LinearGradient? = null
    private var horizonGlowShader: RadialGradient? = null
    private var beamShader: LinearGradient = LinearGradient(
        0f, 0f, 260f, 0f,
        Color.argb(115, 255, 240, 160), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )

    private var scrollX = 0f
    private var trainX = -320f
    private var wheelAngle = 0f
    private var animate = true

    init {
        val r = Random(77)
        for (i in embers.indices) {
            embers[i][0] = r.nextFloat()
            embers[i][1] = r.nextFloat()
            embers[i][2] = 1.5f + r.nextFloat() * 3.0f
            embers[i][3] = 0.0008f + r.nextFloat() * 0.0018f
        }
        for (i in stars.indices) {
            stars[i][0] = r.nextFloat()
            stars[i][1] = r.nextFloat() * 0.50f
            stars[i][2] = 1.0f + r.nextFloat() * 1.8f
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        skyShader = LinearGradient(
            0f, 0f, 0f, h * 0.80f,
            Color.parseColor("#040912"), Color.parseColor("#132A45"), Shader.TileMode.CLAMP
        )
        horizonGlowShader = RadialGradient(
            w * 0.78f, h * 0.36f, w * 0.35f,
            Color.argb(55, 255, 167, 38), Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
    }

    fun setAnimating(animate: Boolean) {
        this.animate = animate
        if (animate) postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w == 0 || h == 0) return

        paint.shader = skyShader
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null

        paint.color = Color.argb(140, 210, 230, 255)
        for (s in stars) {
            canvas.drawCircle(s[0] * w, s[1] * h, s[2], paint)
        }

        paint.shader = horizonGlowShader
        canvas.drawCircle(w * 0.78f, h * 0.36f, w * 0.35f, paint)
        paint.shader = null

        paint.color = Color.parseColor("#0A1D30")
        var x = -180f
        while (x < w + 240f) {
            val sx = x - (scrollX * 0.25f % 220f)
            canvas.drawCircle(sx + 110f, h * 0.78f, 130f, paint)
            x += 220f
        }

        val trackY = h * 0.80f

        paint.color = Color.parseColor("#122B40")
        paint.strokeWidth = 4f
        canvas.drawLine(0f, trackY - 46f, w.toFloat(), trackY - 46f, paint)
        var bx = -(scrollX % 80f)
        while (bx < w + 80f) {
            canvas.drawLine(bx, trackY, bx + 40f, trackY - 46f, paint)
            canvas.drawLine(bx + 40f, trackY - 46f, bx + 80f, trackY, paint)
            bx += 80f
        }

        paint.color = Color.parseColor("#060E18")
        canvas.drawRect(0f, trackY, w.toFloat(), h.toFloat(), paint)
        paint.color = Color.parseColor("#6B7D8C")
        canvas.drawRect(0f, trackY, w.toFloat(), trackY + 4f, paint)

        drawMiniSteamTrain(canvas, trainX, trackY)

        for (e in embers) {
            paint.color = Color.argb(120, 255, 200, 95)
            canvas.drawCircle(e[0] * w, e[1] * h, e[2], paint)
            if (animate) {
                e[1] -= e[3]
                e[0] -= e[3] * 0.4f
                if (e[1] < 0f) e[1] = 1f
                if (e[0] < 0f) e[0] = 1f
            }
        }

        if (animate) {
            scrollX += 2.2f
            trainX += 4.2f
            wheelAngle += 0.22f
            if (trainX > w + 640f) {
                trainX = -320f
            }
            postInvalidateOnAnimation()
        }
    }

    private fun drawMiniSteamTrain(canvas: Canvas, frontX: Float, trackY: Float) {
        val locoW = 195f
        val tenderW = 92f
        val bodyBottom = trackY - 14f
        val bodyTop = bodyBottom - 54f
        val locoLeft = frontX - locoW
        val tenderLeft = locoLeft - tenderW - 6f

        for (i in 1..2) {
            val cRight = tenderLeft - 10f - (i - 1) * 185f
            val cLeft = cRight - 175f
            paint.color = Color.parseColor("#B82626")
            rect.set(cLeft, bodyTop + 4, cRight, bodyBottom)
            canvas.drawRoundRect(rect, 6f, 6f, paint)
            paint.color = Color.parseColor("#FFE082")
            var wx = cLeft + 18f
            while (wx < cRight - 22f) {
                canvas.drawRect(wx, bodyTop + 14f, wx + 15f, bodyTop + 28f, paint)
                wx += 24f
            }
            drawWheel(canvas, cLeft + 30f, trackY - 8f, 8f)
            drawWheel(canvas, cRight - 30f, trackY - 8f, 8f)
        }

        paint.color = Color.parseColor("#181C20")
        rect.set(tenderLeft, bodyTop + 14f, locoLeft - 6f, bodyBottom)
        canvas.drawRoundRect(rect, 4f, 4f, paint)
        drawWheel(canvas, tenderLeft + 22f, trackY - 8f, 8f)
        drawWheel(canvas, locoLeft - 26f, trackY - 8f, 8f)

        for (s in 0 until 5) {
            paint.color = Color.argb(145 - s * 22, 32, 36, 42)
            canvas.drawCircle(frontX - 48f - s * 28f, bodyTop - 26f - s * 8f, 12f + s * 4f, paint)
        }

        paint.color = Color.parseColor("#1E2226")
        canvas.drawRoundRect(locoLeft, bodyTop - 6f, locoLeft + 46f, bodyBottom, 4f, 4f, paint)
        canvas.drawRect(locoLeft + 44f, bodyTop + 4f, frontX - 64f, bodyBottom - 10f, paint)
        paint.color = Color.parseColor("#DCE3EA")
        canvas.drawRoundRect(frontX - 64f, bodyTop + 4f, frontX - 12f, bodyBottom - 10f, 5f, 5f, paint)

        canvas.drawRect(frontX - 48f, bodyTop - 20f, frontX - 36f, bodyTop + 6f, paint)
        paint.color = Color.parseColor("#E0B228")
        canvas.drawCircle(locoLeft + 74f, bodyTop + 2f, 8f, paint)
        paint.color = Color.parseColor("#FFF59D")
        canvas.drawCircle(frontX - 14f, bodyTop - 4f, 5f, paint)

        nosePath.reset()
        nosePath.moveTo(frontX - 10f, bodyTop - 4f)
        nosePath.lineTo(frontX + 260f, bodyTop - 52f)
        nosePath.lineTo(frontX + 260f, trackY + 6f)
        nosePath.close()
        shaderMatrix.reset()
        shaderMatrix.setTranslate(frontX - 10f, 0f)
        beamShader.setLocalMatrix(shaderMatrix)
        paint.shader = beamShader
        canvas.drawPath(nosePath, paint)
        paint.shader = null

        nosePath.reset()
        nosePath.moveTo(frontX - 16f, bodyBottom - 8f)
        nosePath.lineTo(frontX + 14f, trackY - 2f)
        nosePath.lineTo(frontX - 20f, trackY - 2f)
        nosePath.close()
        paint.color = Color.parseColor("#B71C1C")
        canvas.drawPath(nosePath, paint)

        val dXs = floatArrayOf(locoLeft + 26f, locoLeft + 62f, locoLeft + 98f)
        for (dx in dXs) {
            drawWheel(canvas, dx, trackY - 12f, 12f)
        }
        val cxOff = cos(wheelAngle.toDouble()).toFloat() * 5.5f
        val cyOff = sin(wheelAngle.toDouble()).toFloat() * 5.5f
        paint.color = Color.parseColor("#D5DFE8")
        paint.strokeWidth = 3f
        canvas.drawLine(dXs[0] + cxOff, trackY - 12f + cyOff, dXs[2] + cxOff, trackY - 12f + cyOff, paint)
    }

    private fun drawWheel(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.color = Color.parseColor("#8FA0B0")
        canvas.drawCircle(cx, cy, r, paint)
        paint.color = Color.parseColor("#081827")
        val dx = cos(wheelAngle.toDouble()).toFloat() * (r * 0.72f)
        val dy = sin(wheelAngle.toDouble()).toFloat() * (r * 0.72f)
        canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, paint)
    }
}

// Animated menu sky gradient, distant horizon, and passing train loop notes
