package com.indianrailway.simulator2d

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Renders an authentic, real-life Indian Railways side-view profile for all 15 locomotives
 * (Steam WP/WG, WDS-6, WDM-3A, WDG-4G, WAG-9, WAM-4, WAP-4, WAP-7, WAP-5, EMU, Tejas, Vande Bharat)
 * across the Main Menu Showcase and Garage Depot.
 */
class TrainPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val nosePath = Path()

    private var train: Train = Train.getCatalog()[0]
    private var liveryIndex = 0

    private var shedShader: LinearGradient? = null
    private var bodyShader: LinearGradient? = null
    private var tenderShader: LinearGradient? = null
    private var boilerShader: LinearGradient? = null
    private var smokeboxShader: LinearGradient? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders(w, h)
    }

    private fun rebuildShaders(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val trackY = h * 0.80f
        val bodyBottom = trackY - 18f
        val bodyTop = h * 0.25f
        val boilerTop = h * 0.33f
        val boilerBot = bodyBottom - 14f

        shedShader = LinearGradient(
            0f, 0f, 0f, trackY,
            Color.parseColor("#0A1A2B"), Color.parseColor("#16324B"), Shader.TileMode.CLAMP
        )

        val primary = train.getLiveryPrimary(liveryIndex)
        bodyShader = LinearGradient(
            0f, bodyTop, 0f, bodyBottom,
            blendColors(primary, Color.WHITE, 0.16f),
            blendColors(primary, Color.BLACK, 0.22f),
            Shader.TileMode.CLAMP
        )

        tenderShader = LinearGradient(
            0f, boilerTop + 8f, 0f, bodyBottom,
            Color.parseColor("#2B3036"), Color.parseColor("#111316"), Shader.TileMode.CLAMP
        )
        boilerShader = LinearGradient(
            0f, boilerTop, 0f, boilerBot,
            Color.parseColor("#424950"), Color.parseColor("#0F1215"), Shader.TileMode.CLAMP
        )
        val sbCol = train.secondaryColor
        smokeboxShader = LinearGradient(
            0f, boilerTop, 0f, boilerBot,
            blendColors(sbCol, Color.WHITE, 0.18f),
            blendColors(sbCol, Color.BLACK, 0.24f),
            Shader.TileMode.CLAMP
        )
    }

    fun setTrain(train: Train, liveryIndex: Int) {
        this.train = train
        this.liveryIndex = liveryIndex
        rebuildShaders(width, height)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        if (shedShader == null) rebuildShaders(w, h)

        val trackY = h * 0.80f

        paint.shader = shedShader
        canvas.drawRect(0f, 0f, w.toFloat(), trackY, paint)
        paint.shader = null

        // Ballast bed, sleepers & gleaming rail top
        paint.color = Color.parseColor("#1C242C")
        canvas.drawRect(0f, trackY, w.toFloat(), h.toFloat(), paint)
        paint.color = Color.parseColor("#495561")
        var sx = 8f
        while (sx < w) {
            canvas.drawRect(sx, trackY + 2f, sx + 9f, trackY + 8f, paint)
            sx += 16f
        }
        paint.color = Color.parseColor("#CBD6E2")
        canvas.drawRect(0f, trackY - 1f, w.toFloat(), trackY + 3f, paint)

        if (train.isSteam) {
            drawSteamPreview(canvas, w, h, trackY)
            return
        }

        if (train.isElectric) {
            paint.color = Color.parseColor("#486580")
            canvas.drawRect(0f, h * 0.13f, w.toFloat(), h * 0.13f + 2f, paint)
        }

        val locoRight = w * 0.84f
        val locoLeft = w * 0.25f
        val bodyBottom = trackY - 18f
        val bodyTop = h * 0.25f
        val bodyH = bodyBottom - bodyTop
        val stripeCol = train.getLiveryStripe(liveryIndex)
        val isSingleArmPanto = train.id in setOf(
            "wap7_electric", "rajdhani_lhb", "shatabdi_superfast",
            "tejas_express", "vande_premium", "amrit_bharat"
        )

        // Ground shadow
        paint.color = Color.argb(120, 0, 0, 0)
        canvas.drawRect(locoLeft, trackY - 4f, locoRight, trackY + 4f, paint)

        // Trailing authentic coach or freight wagon preview behind loco
        drawPreviewTrailingUnit(canvas, locoLeft - 14f, bodyTop, bodyBottom, stripeCol)

        // Solid chassis frame & crimson/chevron buffer skirt
        paint.color = Color.parseColor("#14191F")
        canvas.drawRect(locoLeft - 3f, bodyBottom - 4f, locoRight + 3f, bodyBottom + 4f, paint)

        // Authentic class-by-class locomotive profile
        when (train.id) {
            "vande_premium" -> {
                val noseTipX = locoRight + 18f
                paint.shader = bodyShader
                rect.set(locoLeft, bodyTop + 3f, locoRight - 36f, bodyBottom)
                canvas.drawRoundRect(rect, 7f, 7f, paint)
                nosePath.reset()
                nosePath.moveTo(locoRight - 42f, bodyTop + 3f)
                nosePath.quadTo(locoRight - 4f, bodyTop + bodyH * 0.14f, noseTipX, bodyBottom - 3f)
                nosePath.lineTo(locoRight - 42f, bodyBottom)
                nosePath.close()
                canvas.drawPath(nosePath, paint)
                paint.shader = null

                // Iconic Vande Bharat saffron/navy swept speed stripe & lower skirt
                paint.color = Color.parseColor("#0F233A")
                canvas.drawRect(locoLeft + 4f, bodyBottom - 10f, locoRight - 4f, bodyBottom + 3f, paint)
                nosePath.reset()
                nosePath.moveTo(locoLeft + 6f, bodyBottom - 15f)
                nosePath.lineTo(locoRight - 14f, bodyBottom - 15f)
                nosePath.lineTo(noseTipX - 4f, bodyBottom - 6f)
                nosePath.lineTo(locoLeft + 6f, bodyBottom - 9f)
                nosePath.close()
                paint.color = train.secondaryColor
                canvas.drawPath(nosePath, paint)

                // Smoked wraparound bullet cockpit visor + continuous panoramic passenger window band
                nosePath.reset()
                nosePath.moveTo(locoRight - 48f, bodyTop + 12f)
                nosePath.lineTo(locoRight - 16f, bodyTop + 12f)
                nosePath.lineTo(noseTipX - 10f, bodyTop + bodyH * 0.56f)
                nosePath.lineTo(locoRight - 48f, bodyTop + bodyH * 0.56f)
                nosePath.close()
                paint.color = Color.parseColor("#101D2A")
                canvas.drawPath(nosePath, paint)
                paint.color = Color.parseColor("#182838")
                canvas.drawRect(locoLeft + 10f, bodyTop + 13f, locoRight - 56f, bodyTop + bodyH * 0.52f, paint)
                paint.color = Color.parseColor("#88D4F7")
                canvas.drawRect(locoLeft + 14f, bodyTop + 16f, locoRight - 58f, bodyTop + bodyH * 0.45f, paint)
            }

            "wds6_shunter" -> {
                // Iconic Indian WDS-6: tall rear/offset cab + long low ventilated engine bonnet + chevron apron
                val cabL = locoLeft + 8f
                val cabR = locoLeft + (locoRight - locoLeft) * 0.34f
                paint.shader = bodyShader
                canvas.drawRoundRect(cabL, bodyTop + 2f, cabR, bodyBottom, 4f, 4f, paint)
                canvas.drawRoundRect(cabR - 4f, bodyTop + bodyH * 0.34f, locoRight - 4f, bodyBottom, 4f, 4f, paint)
                paint.shader = null
                paint.color = Color.parseColor("#1F2A35")
                canvas.drawRoundRect(cabL - 5f, bodyTop - 2f, cabR + 5f, bodyTop + 5f, 2f, 2f, paint)
                paint.color = Color.parseColor("#9AD4F5")
                canvas.drawRoundRect(cabL + 8f, bodyTop + 10f, cabR - 8f, bodyTop + 28f, 2f, 2f, paint)
                // Side louvers along engine hood + catwalk handrail
                paint.color = Color.argb(120, 10, 15, 22)
                var lx = cabR + 12f
                while (lx < locoRight - 22f) {
                    canvas.drawRect(lx, bodyTop + bodyH * 0.44f, lx + 8f, bodyBottom - 16f, paint)
                    lx += 16f
                }
                paint.color = Color.parseColor("#FACC15")
                canvas.drawRect(locoLeft - 4f, bodyBottom - 10f, locoRight + 4f, bodyBottom - 3f, paint)
                paint.color = Color.parseColor("#14191F")
                canvas.drawRect(locoLeft + 8f, bodyBottom - 10f, locoLeft + 22f, bodyBottom - 3f, paint)
                canvas.drawRect(locoRight - 22f, bodyBottom - 10f, locoRight - 8f, bodyBottom - 3f, paint)
            }

            "wdm3a_diesel" -> {
                // Signature Indian ALCO WDM-3A: raised cab overhang + short front nose + long rear radiator hood + cream V
                val hoodMid = locoRight - (locoRight - locoLeft) * 0.36f
                val cabR = locoRight - (locoRight - locoLeft) * 0.16f
                paint.shader = bodyShader
                canvas.drawRoundRect(locoLeft, bodyTop + bodyH * 0.18f, hoodMid + 6f, bodyBottom, 4f, 4f, paint)
                canvas.drawRoundRect(hoodMid, bodyTop, cabR, bodyBottom, 5f, 5f, paint)
                canvas.drawRoundRect(cabR - 4f, bodyTop + bodyH * 0.25f, locoRight, bodyBottom, 5f, 5f, paint)
                paint.shader = null

                // Iconic WDM-3A cream middle band & dark exhaust stack
                paint.color = train.secondaryColor
                canvas.drawRect(locoLeft + 2f, bodyTop + bodyH * 0.48f, locoRight - 2f, bodyTop + bodyH * 0.62f, paint)
                paint.color = stripeCol
                canvas.drawRect(locoLeft + 2f, bodyBottom - 11f, locoRight - 2f, bodyBottom - 3f, paint)

                // Exhaust stack + rear honeycomb radiator grill + deck handrail
                paint.color = Color.parseColor("#1E242B")
                canvas.drawRect(hoodMid - 28f, bodyTop + 2f, hoodMid - 14f, bodyTop + bodyH * 0.20f, paint)
                canvas.drawRect(locoLeft + 12f, bodyTop + bodyH * 0.26f, locoLeft + 46f, bodyTop + bodyH * 0.44f, paint)
                paint.color = Color.parseColor("#9AD4F5")
                canvas.drawRoundRect(hoodMid + 8f, bodyTop + 9f, cabR - 8f, bodyTop + 27f, 2f, 2f, paint)
                paint.color = Color.parseColor("#DCE6F0")
                paint.strokeWidth = 2f
                canvas.drawLine(locoLeft + 6f, bodyBottom - 14f, locoRight - 6f, bodyBottom - 14f, paint)
            }

            "wdg4g_ge" -> {
                // GE WDG-4G Evolution: muscular sloped front cab + flared rear radiator wings overhang
                val cabEnd = locoRight - (locoRight - locoLeft) * 0.28f
                paint.shader = bodyShader
                canvas.drawRoundRect(locoLeft, bodyTop + bodyH * 0.22f, cabEnd + 6f, bodyBottom, 4f, 4f, paint)
                canvas.drawRoundRect(cabEnd, bodyTop, locoRight - 14f, bodyBottom, 6f, 6f, paint)
                nosePath.reset()
                nosePath.moveTo(locoRight - 18f, bodyTop)
                nosePath.lineTo(locoRight + 2f, bodyTop + bodyH * 0.34f)
                nosePath.lineTo(locoRight + 4f, bodyBottom)
                nosePath.lineTo(locoRight - 18f, bodyBottom)
                nosePath.close()
                canvas.drawPath(nosePath, paint)
                paint.shader = null
                // Flared dynamic-brake radiator wings & black GE louver bays
                paint.color = train.secondaryColor
                canvas.drawRoundRect(locoLeft - 3f, bodyTop + bodyH * 0.14f, locoLeft + 64f, bodyTop + bodyH * 0.30f, 3f, 3f, paint)
                canvas.drawRect(locoLeft + 14f, bodyTop + bodyH * 0.38f, cabEnd - 12f, bodyBottom - 14f, paint)
                paint.color = stripeCol
                canvas.drawRect(locoLeft + 2f, bodyBottom - 11f, locoRight, bodyBottom - 4f, paint)
                paint.color = Color.parseColor("#9AD4F5")
                canvas.drawRoundRect(cabEnd + 10f, bodyTop + 10f, locoRight - 22f, bodyTop + 29f, 2f, 2f, paint)
            }

            "emu_suburban" -> {
                // Mumbai Local EMU: full-height flat motorman cab + amber top LED board + sliding commuter doors
                paint.shader = bodyShader
                canvas.drawRoundRect(locoLeft, bodyTop + 3f, locoRight, bodyBottom, 5f, 5f, paint)
                paint.shader = null
                paint.color = train.secondaryColor
                canvas.drawRect(locoLeft + 2f, bodyTop + bodyH * 0.50f, locoRight - 2f, bodyTop + bodyH * 0.72f, paint)
                paint.color = stripeCol
                canvas.drawRect(locoLeft + 2f, bodyTop + bodyH * 0.44f, locoRight - 2f, bodyTop + bodyH * 0.50f, paint)
                // Cab glass + sliding commuter doors + amber destination sign
                paint.color = Color.parseColor("#18222D")
                canvas.drawRect(locoRight - 28f, bodyTop + 12f, locoRight - 6f, bodyTop + 34f, paint)
                paint.color = Color.parseColor("#FFB300")
                canvas.drawRect(locoRight - 26f, bodyTop + 5f, locoRight - 6f, bodyTop + 10f, paint)
                paint.color = Color.parseColor("#9AD4F5")
                canvas.drawRect(locoRight - 26f, bodyTop + 14f, locoRight - 8f, bodyTop + 30f, paint)
                paint.color = Color.parseColor("#2A3542")
                canvas.drawRect(locoLeft + 46f, bodyTop + 18f, locoLeft + 68f, bodyBottom - 3f, paint)
                canvas.drawRect(locoLeft + 128f, bodyTop + 18f, locoLeft + 150f, bodyBottom - 3f, paint)
                paint.color = Color.parseColor("#8AC4E8")
                canvas.drawRect(locoLeft + 14f, bodyTop + 18f, locoLeft + 40f, bodyTop + 34f, paint)
                canvas.drawRect(locoLeft + 76f, bodyTop + 18f, locoLeft + 120f, bodyTop + 34f, paint)
            }

            else -> {
                // Iconic Indian Box/Aero Electrics: WAP-7 (crimson cab ends), WAP-4 (red+cream V), WAG-9 (green+yellow), WAP-5/Tejas (sloped aero)
                val isWap7 = train.id == "wap7_electric" || train.id == "rajdhani_lhb"
                val isAeroNose = train.id in setOf("shatabdi_superfast", "tejas_express", "amrit_bharat")
                paint.shader = bodyShader
                if (isAeroNose) {
                    canvas.drawRoundRect(locoLeft + 12f, bodyTop + 2f, locoRight - 16f, bodyBottom, 8f, 8f, paint)
                    nosePath.reset()
                    nosePath.moveTo(locoRight - 24f, bodyTop + 2f)
                    nosePath.lineTo(locoRight + 6f, bodyTop + bodyH * 0.42f)
                    nosePath.lineTo(locoRight + 6f, bodyBottom)
                    nosePath.lineTo(locoRight - 24f, bodyBottom)
                    nosePath.close()
                    canvas.drawPath(nosePath, paint)
                    // Rear chamfer for symmetric WAP-5 look
                    nosePath.reset()
                    nosePath.moveTo(locoLeft + 16f, bodyTop + 2f)
                    nosePath.lineTo(locoLeft - 4f, bodyTop + bodyH * 0.42f)
                    nosePath.lineTo(locoLeft - 4f, bodyBottom)
                    nosePath.lineTo(locoLeft + 16f, bodyBottom)
                    nosePath.close()
                    canvas.drawPath(nosePath, paint)
                } else {
                    canvas.drawRoundRect(locoLeft, bodyTop, locoRight - 8f, bodyBottom, 6f, 6f, paint)
                    nosePath.reset()
                    nosePath.moveTo(locoRight - 14f, bodyTop)
                    nosePath.lineTo(locoRight + 2f, bodyTop + bodyH * 0.25f)
                    nosePath.lineTo(locoRight + 3f, bodyBottom)
                    nosePath.lineTo(locoRight - 14f, bodyBottom)
                    nosePath.close()
                    canvas.drawPath(nosePath, paint)
                }
                paint.shader = null

                if (isWap7) {
                    // Authentic WAP-7 crimson red end cabs & white body center + IR medallion
                    paint.color = train.secondaryColor
                    canvas.drawRect(locoLeft + 2f, bodyTop + 2f, locoLeft + 44f, bodyBottom - 8f, paint)
                    canvas.drawRect(locoRight - 46f, bodyTop + 2f, locoRight - 4f, bodyBottom - 8f, paint)
                    paint.color = stripeCol
                    canvas.drawRect(locoLeft + 2f, bodyBottom - 15f, locoRight, bodyBottom - 8f, paint)
                } else {
                    paint.color = train.secondaryColor
                    canvas.drawRect(locoLeft + 4f, bodyTop + bodyH * 0.56f, locoRight - 4f, bodyTop + bodyH * 0.72f, paint)
                    paint.color = stripeCol
                    canvas.drawRect(locoLeft + 4f, bodyBottom - 14f, locoRight, bodyBottom - 7f, paint)
                }

                // Side ventilation grilles + cab windows
                paint.color = Color.argb(95, 10, 16, 24)
                var gx = locoLeft + 52f
                while (gx < locoRight - 64f) {
                    canvas.drawRect(gx, bodyTop + 14f, gx + 10f, bodyTop + 34f, paint)
                    gx += 16f
                }
                paint.color = Color.parseColor("#9AD4F5")
                canvas.drawRoundRect(locoRight - 44f, bodyTop + 10f, locoRight - 14f, bodyTop + 30f, 3f, 3f, paint)
                canvas.drawRoundRect(locoLeft + 12f, bodyTop + 10f, locoLeft + 38f, bodyTop + 30f, 3f, 3f, paint)
            }
        }

        // Electric roof pantograph (Modern Single-Arm Z vs Diamond AM-92)
        if (train.isElectric) {
            paint.color = Color.parseColor("#DCE6F0")
            paint.strokeWidth = 3f
            val px = locoRight - 88f
            val wireY = h * 0.13f
            val midY = (bodyTop + wireY) * 0.5f
            if (isSingleArmPanto) {
                canvas.drawLine(px - 16f, bodyTop + 2f, px + 14f, midY, paint)
                canvas.drawLine(px + 14f, midY, px - 4f, wireY, paint)
            } else {
                canvas.drawLine(px - 12f, bodyTop + 2f, px + 14f, midY, paint)
                canvas.drawLine(px + 14f, midY, px - 6f, wireY, paint)
                canvas.drawLine(px + 8f, bodyTop + 2f, px - 14f, midY, paint)
                canvas.drawLine(px - 14f, midY, px + 4f, wireY, paint)
            }
            canvas.drawLine(px - 20f, wireY, px + 12f, wireY, paint)
        }

        // Crimson buffer beam + crisp stencil code
        paint.color = Color.parseColor("#DC2626")
        canvas.drawRect(locoRight - 8f, bodyBottom - 6f, locoRight + 8f, bodyBottom + 5f, paint)
        paint.color = Color.parseColor("#FFF8B0")
        canvas.drawCircle(locoRight + 2f, bodyBottom - 16f, 4.5f, paint)

        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = max(14f, h * 0.105f)
        paint.isFakeBoldText = true
        paint.setShadowLayer(4f, 0f, 1.5f, Color.argb(185, 0, 0, 0))
        canvas.drawText(
            train.locoCode,
            (locoLeft + locoRight) * 0.48f,
            bodyTop + bodyH * 0.58f,
            paint
        )
        paint.clearShadowLayer()

        // Wheels & bogie frames (skirted on Vande Bharat!)
        val wy = trackY - 11f
        if (train.id != "vande_premium") {
            paint.color = Color.parseColor("#1D2228")
            canvas.drawRect(locoLeft + 18f, wy - 7f, locoLeft + 124f, wy + 2f, paint)
            canvas.drawRect(locoRight - 130f, wy - 7f, locoRight - 24f, wy + 2f, paint)
        }
        val wx = if (train.id == "wds6_shunter") {
            floatArrayOf(locoLeft + 34f, locoLeft + 74f, locoRight - 74f, locoRight - 34f)
        } else {
            floatArrayOf(
                locoLeft + 30f, locoLeft + 68f, locoLeft + 106f,
                locoRight - 112f, locoRight - 74f, locoRight - 36f
            )
        }
        for (xPos in wx) {
            paint.color = Color.parseColor("#1A2026")
            canvas.drawCircle(xPos, wy, 12f, paint)
            paint.color = Color.parseColor("#9FB0C0")
            canvas.drawCircle(xPos, wy, 7f, paint)
            paint.color = Color.parseColor("#475664")
            canvas.drawCircle(xPos, wy, 2.8f, paint)
        }
    }

    private fun drawPreviewTrailingUnit(canvas: Canvas, cRight: Float, bodyTop: Float, bodyBottom: Float, stripeCol: Int) {
        if (cRight <= 8f) return
        if (train.isCargo) {
            paint.color = Color.parseColor("#2A3036")
            canvas.drawRect(0f, bodyBottom - 8f, cRight, bodyBottom, paint)
            paint.color = Color.parseColor("#1565C0")
            rect.set(2f, bodyTop + 12f, cRight - 4f, bodyBottom - 8f)
            canvas.drawRoundRect(rect, 3f, 3f, paint)
            return
        }
        paint.color = train.coachColor
        rect.set(-16f, bodyTop + 4f, cRight, bodyBottom)
        canvas.drawRoundRect(rect, 5f, 5f, paint)
        paint.color = stripeCol
        canvas.drawRect(0f, bodyBottom - 16f, cRight - 2f, bodyBottom - 10f, paint)
        paint.color = Color.parseColor("#8AC4E8")
        canvas.drawRect(8f, bodyTop + 14f, max(12f, cRight - 18f), bodyTop + 34f, paint)
    }

    private fun drawSteamPreview(canvas: Canvas, w: Int, h: Int, trackY: Float) {
        val locoRight = w * 0.85f
        val locoLeft = w * 0.34f
        val tenderRight = locoLeft - 6f
        val tenderLeft = w * 0.11f
        val bodyBottom = trackY - 18f
        val boilerTop = h * 0.33f
        val boilerBot = bodyBottom - 14f
        val isWP = train.id == "steam_heritage"

        paint.color = Color.argb(145, 45, 50, 58)
        val stackX = locoRight - (locoRight - locoLeft) * 0.24f
        canvas.drawCircle(stackX - 18f, boilerTop - 32f, 12f, paint)
        canvas.drawCircle(stackX - 42f, boilerTop - 38f, 15f, paint)
        canvas.drawCircle(stackX - 70f, boilerTop - 42f, 18f, paint)

        paint.color = train.coachColor
        rect.set(-16f, boilerTop + 4f, tenderLeft - 8f, bodyBottom)
        canvas.drawRoundRect(rect, 5f, 5f, paint)

        paint.color = Color.parseColor("#111417")
        canvas.drawArc(tenderLeft + 8f, boilerTop - 2f, tenderRight - 8f, boilerTop + 22f, 180f, 180f, true, paint)
        paint.shader = tenderShader
        rect.set(tenderLeft, boilerTop + 8f, tenderRight, bodyBottom)
        canvas.drawRoundRect(rect, 4f, 4f, paint)
        paint.shader = null

        val cabRight = locoLeft + (locoRight - locoLeft) * 0.25f
        paint.color = Color.parseColor("#1E2328")
        rect.set(locoLeft, boilerTop - 12f, cabRight, bodyBottom)
        canvas.drawRoundRect(rect, 4f, 4f, paint)
        paint.color = Color.parseColor("#9ED2F0")
        canvas.drawRoundRect(locoLeft + 10f, boilerTop - 4f, cabRight - 10f, boilerTop + 14f, 2f, 2f, paint)
        paint.color = Color.parseColor("#F5C400")
        canvas.drawRoundRect(locoLeft + 12f, boilerTop + 20f, cabRight - 12f, boilerTop + 31f, 2f, 2f, paint)

        val smokeStart = locoRight - (locoRight - locoLeft) * 0.34f
        val boilerEnd = locoRight - 18f
        paint.shader = boilerShader
        canvas.drawRect(cabRight - 2f, boilerTop, smokeStart + 2f, boilerBot, paint)
        paint.shader = null

        paint.shader = smokeboxShader
        rect.set(smokeStart, boilerTop, boilerEnd, boilerBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
        paint.shader = null

        // WP Heritage iconic silver conical bullet nose cone vs Big Iron flat smokebox door
        if (isWP) {
            nosePath.reset()
            nosePath.moveTo(boilerEnd - 2f, boilerTop + 2f)
            nosePath.lineTo(boilerEnd + 16f, (boilerTop + boilerBot) * 0.5f)
            nosePath.lineTo(boilerEnd - 2f, boilerBot - 2f)
            nosePath.close()
            paint.color = Color.parseColor("#E2E8F0")
            canvas.drawPath(nosePath, paint)
            paint.color = Color.parseColor("#DC2626")
            canvas.drawCircle(boilerEnd + 5f, (boilerTop + boilerBot) * 0.5f, 4.5f, paint)
        }

        paint.color = Color.parseColor("#E0B228")
        canvas.drawCircle(cabRight + 26f, boilerTop - 4f, 10f, paint)
        canvas.drawCircle(cabRight + 62f, boilerTop - 3f, 8f, paint)
        paint.color = if (isWP) Color.parseColor("#E2E7EC") else Color.parseColor("#24292E")
        canvas.drawRect(stackX - 7f, boilerTop - 26f, stackX + 7f, boilerTop + 2f, paint)
        paint.color = Color.parseColor("#FFF59D")
        canvas.drawCircle(boilerEnd - 4f, boilerTop - 8f, 6f, paint)

        val cowCol = if (isWP) Color.parseColor("#B71C1C") else Color.parseColor("#383E45")
        nosePath.reset()
        nosePath.moveTo(boilerEnd - 6f, boilerBot + 2f)
        nosePath.lineTo(locoRight + 14f, trackY - 3f)
        nosePath.lineTo(boilerEnd - 12f, trackY - 3f)
        nosePath.close()
        paint.color = cowCol
        canvas.drawPath(nosePath, paint)

        val smallY = trackY - 9f
        val smallXs = floatArrayOf(
            tenderLeft + 20f, tenderLeft + 44f, tenderRight - 40f,
            tenderRight - 16f, locoRight - 52f, locoRight - 28f
        )
        for (sx in smallXs) {
            paint.color = Color.parseColor("#1D2228")
            canvas.drawCircle(sx, smallY, 9f, paint)
            paint.color = Color.parseColor("#9BAAB8")
            canvas.drawCircle(sx, smallY, 5f, paint)
        }

        val driveR = 16.5f
        val driveY = trackY - driveR
        val dXs = if (train.id == "steam_giant") {
            floatArrayOf(locoLeft + 26f, locoLeft + 62f, locoLeft + 98f, locoLeft + 134f)
        } else {
            floatArrayOf(locoLeft + 32f, locoLeft + 74f, locoLeft + 116f)
        }
        for (dx in dXs) {
            paint.color = if (isWP) Color.parseColor("#8E1A1A") else Color.parseColor("#181C20")
            canvas.drawCircle(dx, driveY, driveR, paint)
            paint.color = Color.parseColor("#8FA0B0")
            canvas.drawCircle(dx, driveY, driveR * 0.72f, paint)
            paint.color = Color.parseColor("#14171A")
            canvas.drawCircle(dx, driveY, driveR * 0.56f, paint)
        }
        paint.color = Color.parseColor("#D5DFE8")
        paint.strokeWidth = 4f
        canvas.drawLine(dXs[0], driveY + 5f, dXs[dXs.size - 1] + 28f, driveY + 5f, paint)
    }

    private fun blendColors(from: Int, to: Int, ratio: Float): Int {
        val ir = 1f - ratio
        val r = (Color.red(from) * ir + Color.red(to) * ratio).roundToInt()
        val g = (Color.green(from) * ir + Color.green(to) * ratio).roundToInt()
        val b = (Color.blue(from) * ir + Color.blue(to) * ratio).roundToInt()
        return Color.rgb(r, g, b)
    }
}

// Garage locomotive preview canvas aspect ratio and centering notes
