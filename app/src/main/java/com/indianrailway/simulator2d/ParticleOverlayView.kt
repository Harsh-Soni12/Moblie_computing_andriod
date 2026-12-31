package com.indianrailway.simulator2d

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import java.util.Random
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight 60 FPS particle overlay for Victory celebrations, reward sparks,
 * or ambient golden/crimson dust embers on Results & Splash screens.
 */
class ParticleOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private class Particle {
        var x = 0f
        var y = 0f
        var vx = 0f
        var vy = 0f
        var size = 0f
        var alpha = 0f
        var color = Color.WHITE
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val particles = ArrayList<Particle>(48)
    private val rng = Random()
    private var victoryMode = true
    private var running = false

    fun startBurst(victory: Boolean) {
        this.victoryMode = victory
        this.running = true
        particles.clear()
        postInvalidateOnAnimation()
    }

    fun stop() {
        this.running = false
    }

    private fun seedParticles(w: Int, h: Int) {
        val palette = if (victoryMode) {
            intArrayOf(
                Color.parseColor("#FFD54F"), Color.parseColor("#FFA726"),
                Color.parseColor("#34D399"), Color.parseColor("#38BDF8")
            )
        } else {
            intArrayOf(
                Color.parseColor("#EF4444"), Color.parseColor("#FFA726"),
                Color.parseColor("#94A3B8")
            )
        }

        for (i in 0 until 48) {
            val p = Particle().apply {
                x = w * 0.5f + (rng.nextFloat() - 0.5f) * w * 0.45f
                y = if (victoryMode) h * 0.45f + (rng.nextFloat() - 0.5f) * h * 0.2f else rng.nextFloat() * h
                vx = (rng.nextFloat() - 0.5f) * (if (victoryMode) 5.2f else 1.5f)
                vy = if (victoryMode) (-1.5f - rng.nextFloat() * 4.5f) else (0.6f + rng.nextFloat() * 1.4f)
                size = 3f + rng.nextFloat() * 5.5f
                alpha = 0.7f + rng.nextFloat() * 0.3f
                color = palette[rng.nextInt(palette.size)]
            }
            particles.add(p)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!running) return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        if (particles.isEmpty()) {
            seedParticles(w, h)
        }

        for (p in particles) {
            p.x += p.vx
            p.y += p.vy
            if (victoryMode) p.vy += 0.08f
            p.alpha -= 0.006f

            if (p.alpha <= 0f || p.y > h + 20f) {
                p.x = rng.nextFloat() * w
                p.y = if (victoryMode) h * 0.15f + rng.nextFloat() * h * 0.25f else -10f
                p.vx = (rng.nextFloat() - 0.5f) * 2.4f
                p.vy = if (victoryMode) (-1.2f - rng.nextFloat() * 2.5f) else (0.8f + rng.nextFloat() * 1.5f)
                p.alpha = 0.85f
            }

            paint.color = p.color
            paint.alpha = max(0, min(255, (p.alpha * 220f).toInt()))
            canvas.drawCircle(p.x, p.y, p.size, paint)
        }

        postInvalidateOnAnimation()
    }
}

// Exhaust smoke plume and wheel-brake spark particle lifecycle notes
