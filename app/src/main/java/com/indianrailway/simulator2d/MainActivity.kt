package com.indianrailway.simulator2d

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.indianrailway.simulator2d.databinding.ActivityMainBinding
import kotlin.math.roundToInt

/**
 * Main Menu Hub Dashboard using ViewBinding and unified design tokens.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var saveManager: GameSaveManager
    private var soundManager: SoundManager? = null
    private var lastDisplayedCoins = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        saveManager = GameSaveManager(this)
        soundManager = SoundManager(this, saveManager)

        binding.swMainRealLife.isChecked = saveManager.isRealLifeMode()
        binding.swMainRealLife.setOnCheckedChangeListener { _, isChecked ->
            saveManager.setRealLifeMode(isChecked)
            updateRealLifeLabel(isChecked)
            Toast.makeText(
                this,
                getString(if (isChecked) R.string.real_life_on_toast else R.string.real_life_off_toast),
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.btnPlayCareer.setOnClickListener {
            val intent = Intent(this, GameActivity::class.java).apply {
                putExtra(GameActivity.EXTRA_LEVEL_NUM, saveManager.getHighestUnlockedLevel())
                putExtra(GameActivity.EXTRA_GAME_MODE, LevelManager.GameMode.CAREER.name)
            }
            startActivity(intent)
            UiEffects.applyTransition(this)
        }

        binding.btnPlayRealLife.setOnClickListener {
            saveManager.setRealLifeMode(true)
            binding.swMainRealLife.isChecked = true
            val intent = Intent(this, GameActivity::class.java).apply {
                putExtra(GameActivity.EXTRA_LEVEL_NUM, saveManager.getHighestUnlockedLevel())
                putExtra(GameActivity.EXTRA_GAME_MODE, LevelManager.GameMode.REAL_LIFE.name)
            }
            startActivity(intent)
            UiEffects.applyTransition(this)
        }

        binding.btnFreeDrive.setOnClickListener {
            val intent = Intent(this, LevelSelectActivity::class.java).apply {
                putExtra(LevelSelectActivity.EXTRA_INITIAL_TAB, "FREE_DRIVE")
            }
            startActivity(intent)
            UiEffects.applyTransition(this)
        }

        binding.btnLevelSelect.setOnClickListener {
            val intent = Intent(this, LevelSelectActivity::class.java).apply {
                putExtra(LevelSelectActivity.EXTRA_INITIAL_TAB, "CAREER")
            }
            startActivity(intent)
            UiEffects.applyTransition(this)
        }

        binding.btnTrainGarage.setOnClickListener {
            startActivity(Intent(this, GarageActivity::class.java))
            UiEffects.applyTransition(this)
        }

        binding.btnSuppliesShop.setOnClickListener {
            val intent = Intent(this, GarageActivity::class.java).apply {
                putExtra(GarageActivity.EXTRA_OPEN_SHOP_TAB, true)
            }
            startActivity(intent)
            UiEffects.applyTransition(this)
        }

        binding.btnMissions.setOnClickListener {
            startActivity(Intent(this, MissionsActivity::class.java))
            UiEffects.applyTransition(this)
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            UiEffects.applyTransition(this)
        }

        binding.btnTopSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            UiEffects.applyTransition(this)
        }

        binding.btnDailyReward.setOnClickListener { v ->
            if (saveManager.claimDailyReward()) {
                soundManager?.playStationChime()
                UiEffects.animateRewardPop(v, binding.mainRewardHost, getString(R.string.reward_popup))
                refreshHeader()
                Toast.makeText(this, getString(R.string.daily_claimed), Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this, getString(R.string.daily_already), Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnAchievements.setOnClickListener {
            val intent = Intent(this, MissionsActivity::class.java).apply {
                putExtra("OPEN_TAB", "ACHIEVEMENTS")
            }
            startActivity(intent)
            UiEffects.applyTransition(this)
        }

        binding.btnAbout.setOnClickListener {
            startActivity(Intent(this, AboutActivity::class.java))
            UiEffects.applyTransition(this)
        }
        binding.btnMainExit.setOnClickListener { confirmExit() }

        UiEffects.applyPressAnimation(
            binding.btnPlayCareer, binding.btnPlayRealLife, binding.btnFreeDrive, binding.btnLevelSelect,
            binding.btnTrainGarage, binding.btnSuppliesShop, binding.btnMissions, binding.btnSettings,
            binding.btnTopSettings, binding.btnDailyReward, binding.btnAchievements, binding.btnAbout,
            binding.btnMainExit
        )

        UiEffects.animateEntrance(
            binding.mainHeader,
            binding.cardMainShowcase,
            binding.cardMainActions,
            binding.mainFooter
        )
    }

    private fun confirmExit() {
        AlertDialog.Builder(this, R.style.ThemeOverlay_Irs_Dialog)
            .setTitle(R.string.exit_title)
            .setMessage(R.string.exit_message)
            .setPositiveButton(R.string.exit_confirm) { _, _ -> finishAffinity() }
            .setNegativeButton(R.string.exit_stay, null)
            .show()
    }

    private fun updateRealLifeLabel(enabled: Boolean) {
        binding.tvMainRealLifeStatus.setText(if (enabled) R.string.real_life_on else R.string.real_life_off)
        binding.tvMainRealLifeStatus.setTextColor(
            getColor(if (enabled) R.color.railway_green else R.color.text_secondary)
        )
    }

    private fun refreshHeader() {
        val targetCoins = saveManager.getCoins()
        if (lastDisplayedCoins >= 0 && lastDisplayedCoins != targetCoins) {
            UiEffects.animateCountUp(binding.tvMainCoins, lastDisplayedCoins, targetCoins, "", "")
        } else {
            binding.tvMainCoins.text = targetCoins.toString()
        }
        lastDisplayedCoins = targetCoins

        binding.tvPilotRank.text = saveManager.getPilotRank()
        val lvl = saveManager.getHighestUnlockedLevel()
        binding.btnPlayCareer.text = if (lvl > 1) {
            getString(R.string.continue_level, lvl)
        } else {
            getString(R.string.play_level, lvl)
        }

        val active = Train.findById(saveManager.getSelectedTrainId())
        binding.tvMainSelectedTrain.text = getString(R.string.active_loco, active.name, active.locoCode)
        binding.tvMainStars.text = getString(R.string.stars_summary, saveManager.getTotalStars())
        binding.mainTrainPreview.setTrain(active, saveManager.getTrainLivery(active.id))
        val spd = active.getEffectiveMaxSpeed(saveManager.getTrainUpgradeLevel(active.id, "speed")).roundToInt()
        binding.tvMainShowcaseSpecs.text = getString(R.string.showcase_specs, active.category.label, spd, active.coachCount)

        val rl = saveManager.isRealLifeMode()
        binding.swMainRealLife.isChecked = rl
        updateRealLifeLabel(rl)
    }

    override fun onResume() {
        super.onResume()
        refreshHeader()
        binding.menuBackgroundView.setAnimating(true)
        soundManager?.resumeAll()
    }

    override fun onPause() {
        super.onPause()
        binding.menuBackgroundView.setAnimating(false)
        soundManager?.pauseAll()
    }

    override fun onDestroy() {
        super.onDestroy()
        soundManager?.release()
        soundManager = null
    }
}

// Main menu screen navigation, coin counter display, and button listeners
