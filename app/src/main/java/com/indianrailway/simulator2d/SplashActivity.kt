package com.indianrailway.simulator2d

import android.content.Intent
import android.os.Bundle
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.app.AppCompatActivity
import com.indianrailway.simulator2d.databinding.ActivitySplashBinding

/**
 * Animated Kotlin Splash Screen using ViewBinding and design tokens.
 */
class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var progress = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.splashParticles.startBurst(false)

        binding.splashLogoGroup.alpha = 0f
        binding.splashLogoGroup.scaleX = 0.88f
        binding.splashLogoGroup.scaleY = 0.88f
        binding.splashLogoGroup.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(750)
            .setInterpolator(DecelerateInterpolator())
            .start()

        binding.splashLogoIcon.animate()
            .scaleX(1.04f)
            .scaleY(1.04f)
            .setDuration(900)
            .start()

        val ticker = object : Runnable {
            override fun run() {
                progress += 4
                binding.splashProgressBar.progress = progress.coerceAtMost(100)

                when {
                    progress < 35 -> {
                        binding.splashSignalLight.setBackgroundResource(R.drawable.signal_dot_red)
                        binding.splashStatusText.setText(R.string.splash_status_tracks)
                    }
                    progress < 75 -> {
                        binding.splashSignalLight.setBackgroundResource(R.drawable.signal_dot_orange)
                        binding.splashStatusText.setText(R.string.splash_status_locos)
                    }
                    else -> {
                        binding.splashSignalLight.setBackgroundResource(R.drawable.signal_dot_green)
                        binding.splashStatusText.setText(R.string.splash_status_ready)
                    }
                }

                if (progress < 100) {
                    handler.postDelayed(this, 55)
                } else {
                    startActivity(Intent(this@SplashActivity, MainActivity::class.java))
                    UiEffects.applyTransition(this@SplashActivity)
                    finish()
                }
            }
        }
        handler.postDelayed(ticker, 80)
    }

    override fun onDestroy() {
        super.onDestroy()
        binding.splashParticles.stop()
        handler.removeCallbacksAndMessages(null)
    }
}
