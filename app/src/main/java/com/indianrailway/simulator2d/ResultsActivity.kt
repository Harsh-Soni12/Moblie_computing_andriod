package com.indianrailway.simulator2d

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.OvershootInterpolator
import androidx.appcompat.app.AppCompatActivity
import com.indianrailway.simulator2d.databinding.ActivityResultsBinding

/**
 * Displays animated Level Complete / Incident summary using ViewBinding and design tokens.
 */
class ResultsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityResultsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResultsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val success = intent.getBooleanExtra("SUCCESS", false)
        val levelNum = intent.getIntExtra("LEVEL_NUM", 1)
        val routeName = intent.getStringExtra("ROUTE_NAME") ?: getString(R.string.brand_kicker)
        val gameMode = intent.getStringExtra("GAME_MODE") ?: LevelManager.GameMode.CAREER.name
        val stars = intent.getIntExtra("STARS", 0)
        val coins = intent.getIntExtra("COINS", 0)
        val timeSec = intent.getFloatExtra("TIME_SEC", 0f)
        val distMeters = intent.getFloatExtra("DIST_METERS", 0f)
        val maxSpeed = intent.getFloatExtra("MAX_SPEED", 0f)
        val smoothness = intent.getFloatExtra("SMOOTHNESS", 0f)
        val summary = intent.getStringExtra("SUMMARY") ?: ""

        binding.resultsParticles.startBurst(success)

        binding.tvResultsBadge.setText(if (success) R.string.results_badge_win else R.string.results_badge_lose)
        binding.tvResultsBadge.setTextColor(getColor(if (success) R.color.railway_green else R.color.danger_red))

        binding.tvResultsTitle.setText(if (success) R.string.results_title_win else R.string.results_title_lose)
        binding.tvResultsTitle.setTextColor(getColor(if (success) R.color.gold_highlight else R.color.danger_red))
        binding.tvResultsRoute.text = getString(R.string.results_route, levelNum, routeName)

        binding.ivResultStar1.alpha = if (stars >= 1) 1.0f else 0.25f
        binding.ivResultStar2.alpha = if (stars >= 2) 1.0f else 0.25f
        binding.ivResultStar3.alpha = if (stars >= 3) 1.0f else 0.25f

        val finalScore = if (success) {
            (stars * 500) + Math.round(smoothness * 10f) + Math.round(distMeters / 10f)
        } else {
            Math.round(distMeters / 15f) + Math.round(smoothness * 2f)
        }

        UiEffects.animateCountUp(binding.tvResultsScore, 0, finalScore, "", "")
        UiEffects.animateCountUp(binding.tvResultsCoins, 0, coins, "+", "")

        binding.resultsCard.scaleX = 0.88f
        binding.resultsCard.scaleY = 0.88f
        binding.resultsCard.alpha = 0f
        binding.resultsCard.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(420)
            .setInterpolator(OvershootInterpolator(1.1f))
            .start()

        binding.layoutResultsStars.scaleX = 0.5f
        binding.layoutResultsStars.scaleY = 0.5f
        binding.layoutResultsStars.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(220)
            .setDuration(450)
            .setInterpolator(OvershootInterpolator(1.7f))
            .start()

        val mins = (timeSec / 60).toInt()
        val secs = (timeSec % 60).toInt()
        binding.tvResultsStats.text = getString(
            R.string.results_stats,
            distMeters / 1000f, mins, secs, maxSpeed, smoothness
        )
        binding.tvResultsSummary.text = summary

        if (!success || levelNum >= LevelManager.TOTAL_LEVELS) {
            binding.btnResultsNext.visibility = View.GONE
        }

        UiEffects.applyPressAnimation(binding.btnResultsNext, binding.btnResultsReplay, binding.btnResultsMenu)

        binding.btnResultsNext.setOnClickListener {
            val next = Intent(this, GameActivity::class.java).apply {
                putExtra(GameActivity.EXTRA_LEVEL_NUM, levelNum + 1)
                putExtra(GameActivity.EXTRA_GAME_MODE, gameMode)
            }
            startActivity(next)
            UiEffects.applyTransition(this)
            finish()
        }

        binding.btnResultsReplay.setOnClickListener {
            val replay = Intent(this, GameActivity::class.java).apply {
                putExtra(GameActivity.EXTRA_LEVEL_NUM, levelNum)
                putExtra(GameActivity.EXTRA_GAME_MODE, gameMode)
            }
            startActivity(replay)
            UiEffects.applyTransition(this)
            finish()
        }

        binding.btnResultsMenu.setOnClickListener {
            finish()
            UiEffects.applyTransition(this)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        binding.resultsParticles.stop()
    }
}

// Post-run performance summary, star rating display, and coin bonus breakdown notes
