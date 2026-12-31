package com.indianrailway.simulator2d

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.indianrailway.simulator2d.databinding.ActivitySettingsBinding
import kotlin.math.roundToInt

/**
 * Settings screen organized into Audio, Controls, Display, and About using ViewBinding.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var saveManager: GameSaveManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        saveManager = GameSaveManager(this)

        binding.btnSettingsBack.setOnClickListener {
            finish()
            UiEffects.applyTransition(this)
        }

        binding.sbMusicVol.progress = (saveManager.getMusicVolume() * 100f).roundToInt()
        binding.sbSfxVol.progress = (saveManager.getSfxVolume() * 100f).roundToInt()

        val hornStyles = arrayOf(
            "Auto (Match Locomotive)",
            "Electric Dual-Tone (WAP)",
            "Diesel Alco Heavy Bass",
            "Steam Chime Whistle",
            "Vande Bharat Hi-Speed"
        )
        binding.spHornStyle.adapter =
            ArrayAdapter(this, R.layout.item_spinner_selected, hornStyles).apply {
                setDropDownViewResource(R.layout.item_spinner_dropdown)
            }
        binding.spHornStyle.setSelection(saveManager.getHornStyle().coerceIn(0, hornStyles.lastIndex))

        binding.sbSensitivity.progress = ((saveManager.getControlSensitivity() - 0.5f) * 100f).roundToInt()

        when (saveManager.getGraphicsQuality()) {
            0 -> binding.rgGraphicsQuality.check(R.id.rbGfxLow)
            1 -> binding.rgGraphicsQuality.check(R.id.rbGfxMed)
            else -> binding.rgGraphicsQuality.check(R.id.rbGfxHigh)
        }
        binding.rgGraphicsQuality.setOnCheckedChangeListener { _, checkedId ->
            val q = when (checkedId) {
                R.id.rbGfxLow -> 0
                R.id.rbGfxMed -> 1
                else -> 2
            }
            saveManager.setGraphicsQuality(q)
        }

        binding.swRealLifeMode.isChecked = saveManager.isRealLifeMode()
        binding.swVibration.isChecked = saveManager.isVibrationEnabled()
        binding.swLeftHanded.isChecked = saveManager.isLeftHandedControls()
        binding.swLeverSpringBack.isChecked = saveManager.isLeverSpringBackEnabled()
        binding.swHighContrast.isChecked = saveManager.isHighContrastMode()
        binding.swDebugOverlay.isChecked = saveManager.isDebugOverlayEnabled()

        UiEffects.applyPressAnimation(binding.btnSettingsBack, binding.btnSaveSettings)
        binding.btnSaveSettings.setOnClickListener {
            saveManager.setMusicVolume(binding.sbMusicVol.progress / 100f)
            saveManager.setSfxVolume(binding.sbSfxVol.progress / 100f)
            saveManager.setHornStyle(binding.spHornStyle.selectedItemPosition.coerceIn(0, hornStyles.lastIndex))
            saveManager.setControlSensitivity(0.5f + (binding.sbSensitivity.progress / 100f))

            val checked = binding.rgGraphicsQuality.checkedRadioButtonId
            val quality = when (checked) {
                R.id.rbGfxLow -> 0
                R.id.rbGfxMed -> 1
                else -> 2
            }
            saveManager.setGraphicsQuality(quality)

            saveManager.setRealLifeMode(binding.swRealLifeMode.isChecked)
            saveManager.setVibrationEnabled(binding.swVibration.isChecked)
            saveManager.setLeftHandedControls(binding.swLeftHanded.isChecked)
            saveManager.setLeverSpringBackEnabled(binding.swLeverSpringBack.isChecked)
            saveManager.setHighContrastMode(binding.swHighContrast.isChecked)
            saveManager.setDebugOverlayEnabled(binding.swDebugOverlay.isChecked)

            Toast.makeText(this, R.string.settings_saved, Toast.LENGTH_SHORT).show()
            finish()
            UiEffects.applyTransition(this)
        }
    }
}

// Sound effects toggle, background music switch, and control sensitivity notes
