package com.indianrailway.simulator2d

import android.app.Dialog
import android.content.Context
import androidx.appcompat.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.indianrailway.simulator2d.LevelManager.GameMode
import com.indianrailway.simulator2d.LevelManager.LevelConfig
import com.indianrailway.simulator2d.LevelManager.SignalAspect
import com.indianrailway.simulator2d.LevelManager.TimeOfDay
import com.indianrailway.simulator2d.LevelManager.WeatherType
import com.indianrailway.simulator2d.databinding.ActivityGameBinding
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Primary gameplay activity hosting the 60 FPS TrainGameView, safe-area cockpit HUD,
 * and the tactile locomotive cab console using ViewBinding.
 */
class GameActivity : AppCompatActivity(), MissionManager.MissionListener {

    private lateinit var binding: ActivityGameBinding
    private lateinit var saveManager: GameSaveManager
    private var soundManager: SoundManager? = null
    private lateinit var physics: TrainPhysics
    private lateinit var missionManager: MissionManager
    private lateinit var levelConfig: LevelConfig
    private lateinit var activeMode: GameMode

    private val announcementHandler = Handler(Looper.getMainLooper())
    private var levelNumber = 1
    private var pauseDialog: Dialog? = null
    private var missionFinished = false
    private var sessionWeatherAdhesion = 1.0f
    private var sessionUseBooster = false
    private var sessionUseBrakeKit = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding = ActivityGameBinding.inflate(layoutInflater)
        setContentView(binding.root)

        saveManager = GameSaveManager(this)
        soundManager = SoundManager(this, saveManager)

        applySafeAreaInsets()
        bindListeners()
        setupSessionFromIntent()
        setupControlListeners()
        applyLeftHandedPreference()
    }

    private fun applySafeAreaInsets() {
        val pad4 = resources.getDimensionPixelSize(R.dimen.space_4)
        val pad8 = resources.getDimensionPixelSize(R.dimen.space_8)
        val pad12 = resources.getDimensionPixelSize(R.dimen.space_12)
        ViewCompat.setOnApplyWindowInsetsListener(binding.gameRootLayout) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            binding.pbRouteProgress.setPadding(sys.left, sys.top, sys.right, 0)
            binding.topHudBar.setPadding(pad8 + sys.left, pad4, pad8 + sys.right, 0)

            val isLeftHanded = saveManager.isLeftHandedControls()
            if (isLeftHanded) {
                binding.leftControlCluster.setPadding(pad8, 0, pad12 + sys.right, pad12 + sys.bottom)
                binding.rightControlCluster.setPadding(pad12 + sys.left, 0, pad8, pad12 + sys.bottom)
            } else {
                binding.leftControlCluster.setPadding(pad12 + sys.left, 0, pad8, pad12 + sys.bottom)
                binding.rightControlCluster.setPadding(pad8, 0, pad12 + sys.right, pad12 + sys.bottom)
            }
            binding.centerConsoleCluster.setPadding(pad12, pad4, pad12, pad4 + sys.bottom)
            insets
        }
    }

    private fun bindListeners() {
        binding.btnPauseGame.setOnClickListener {
            vibrateLight(18)
            showPauseDialog()
        }

        val camCycleListener = View.OnClickListener {
            vibrateLight(15)
            binding.trainGameView.cycleCameraDirection(1)
            updateCameraBadge()
        }
        binding.btnCamera.setOnClickListener(camCycleListener)
        binding.tvHudCameraMode.setOnClickListener(camCycleListener)

        val openShopListener = View.OnClickListener { showQuickShopDialog() }
        binding.pillHudStats.setOnClickListener(openShopListener)
        binding.topLeftGlassCard.setOnClickListener(openShopListener)

        binding.centerConsoleCluster.setOnClickListener {
            val nextSpring = !saveManager.isLeverSpringBackEnabled()
            saveManager.setLeverSpringBackEnabled(nextSpring)
            binding.leverThrottleBrake.invalidate()
            vibrateLight(16)
            showAnnouncement(
                if (nextSpring) "Throttle Mode: Auto-Return to N" else "Throttle Hold: P1–P8 Locked",
                false
            )
        }

        // Hold-to-horn: do NOT pass btnHorn to UiEffects.applyPressAnimation (would replace listener).
        binding.btnHorn.setOnTouchListener { v, event ->
            UiEffects.handlePressScale(v, event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!v.isPressed) {
                        v.isPressed = true
                        v.isActivated = true
                        soundManager?.startHornLoop()
                        vibrateLight(35)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_OUTSIDE -> {
                    v.isPressed = false
                    v.isActivated = false
                    soundManager?.stopHornLoop()
                    if (event.actionMasked == MotionEvent.ACTION_UP) v.performClick()
                    true
                }
                else -> false
            }
        }

        binding.tvHornTypeBadge.setOnClickListener {
            val nextStyle = (saveManager.getHornStyle() + 1) % 5
            saveManager.setHornStyle(nextStyle)
            updateHornBadge()
            soundManager?.playHorn()
            vibrateLight(16)
            showAnnouncement("Horn: ${soundManager?.getHornAnnouncementTitle() ?: "Express"}", false)
        }

        UiEffects.applyPressAnimation(
            binding.btnPauseGame,
            binding.btnCamera,
            binding.btnDirection,
            binding.btnDoors,
            binding.btnHeadlight,
            binding.btnEmergencyBrake
        )
    }

    private fun setupSessionFromIntent() {
        levelNumber = intent.getIntExtra(EXTRA_LEVEL_NUM, 1).coerceIn(1, LevelManager.TOTAL_LEVELS)
        val modeStr = intent.getStringExtra(EXTRA_GAME_MODE)
        activeMode = runCatching { GameMode.valueOf(modeStr ?: GameMode.CAREER.name) }
            .getOrDefault(GameMode.CAREER)

        val baseConfig = LevelManager.getLevel(levelNumber)

        val weather = if (intent.hasExtra(EXTRA_WEATHER)) {
            runCatching { WeatherType.valueOf(intent.getStringExtra(EXTRA_WEATHER) ?: baseConfig.weather.name) }
                .getOrDefault(baseConfig.weather)
        } else {
            baseConfig.weather
        }

        val timeOfDay = if (intent.hasExtra(EXTRA_TIME)) {
            runCatching { TimeOfDay.valueOf(intent.getStringExtra(EXTRA_TIME) ?: baseConfig.timeOfDay.name) }
                .getOrDefault(baseConfig.timeOfDay)
        } else {
            baseConfig.timeOfDay
        }

        levelConfig = LevelConfig(
            baseConfig.levelNumber,
            baseConfig.challengeTitle,
            baseConfig.fromStation,
            baseConfig.toStation,
            if (activeMode == GameMode.ENDLESS) 999999f else baseConfig.totalDistanceMeters,
            baseConfig.timeLimitSeconds,
            baseConfig.baseSpeedLimitKmh,
            activeMode,
            weather,
            timeOfDay,
            baseConfig.theme,
            baseConfig.intermediateStops,
            baseConfig.rewardCoins,
            baseConfig.difficulty,
            baseConfig.briefing
        )

        val trainId = intent.getStringExtra(EXTRA_TRAIN_ID) ?: saveManager.getSelectedTrainId()
        val train = Train.findById(trainId)

        val spdUpg = saveManager.getTrainUpgradeLevel(train.id, "speed")
        val accUpg = saveManager.getTrainUpgradeLevel(train.id, "accel")
        val brkUpg = saveManager.getTrainUpgradeLevel(train.id, "brake")
        val livery = saveManager.getTrainLivery(train.id)

        val worldTrack = LevelManager.generateTrack(levelConfig)
        physics = TrainPhysics(train, spdUpg, accUpg, brkUpg)

        val realLifeActive = (activeMode == GameMode.REAL_LIFE) || saveManager.isRealLifeMode()
        sessionUseBooster = saveManager.consumeShopPack(GameSaveManager.getBoosterPackKey())
        sessionUseBrakeKit = saveManager.consumeShopPack(GameSaveManager.getBrakeKitKey())
        val useSander = saveManager.consumeShopPack(GameSaveManager.getSanderKitKey())

        sessionWeatherAdhesion = when (levelConfig.weather) {
            WeatherType.RAIN -> 0.76f
            WeatherType.STORM -> 0.64f
            WeatherType.SNOW -> 0.72f
            WeatherType.FOG -> 0.88f
            WeatherType.CLEAR -> 1.0f
        }
        if (useSander) sessionWeatherAdhesion = 0.98f

        physics.configureRealLife(realLifeActive, sessionWeatherAdhesion, sessionUseBooster, sessionUseBrakeKit)
        missionManager = MissionManager(levelConfig, activeMode, worldTrack, this)

        binding.trainGameView.configure(
            levelConfig, worldTrack, train, livery,
            physics, missionManager, soundManager, saveManager,
            ::onHudTick
        )

        soundManager?.setActiveTrainForHorn(train)
        binding.tvHudRoute.text = (if (realLifeActive) "RL " else "L") + levelConfig.levelNumber
        binding.tvHudStars.text = saveManager.getTotalStars().toString()
        binding.tvHudCoins.text = saveManager.getCoins().toString()
        binding.tvHudNextStation.text = missionManager.getNextStationName()
        binding.gaugeSpeedometer.setLimitValue(levelConfig.baseSpeedLimitKmh.toFloat())
        binding.gaugePressure.setValue(if (realLifeActive) 72f else 45f)
        updateCameraBadge()
        updateDirectionBadge()
        updateHornBadge()

        val kitInfo = if (sessionUseBooster || sessionUseBrakeKit || useSander) getString(R.string.hud_kits_active) else ""
        showAnnouncement("${levelConfig.getRouteDisplay()} · ${levelConfig.challengeTitle}$kitInfo", false)
    }

    private fun updateCameraBadge() {
        val resId = when (binding.trainGameView.getCameraMode()) {
            TrainGameView.CameraMode.CAB_VIEW -> R.string.hud_camera_cab
            TrainGameView.CameraMode.LOCO_CLOSE -> R.string.hud_camera_close
            TrainGameView.CameraMode.WIDE -> R.string.hud_camera_wide
            TrainGameView.CameraMode.CHASE -> R.string.hud_camera_chase
        }
        binding.tvHudCameraMode.setText(resId)
    }

    private fun updateHornBadge() {
        binding.tvHornTypeBadge.text = soundManager?.getHornBadgeText() ?: getString(R.string.horn)
    }

    private fun showQuickShopDialog() {
        binding.trainGameView.setPaused(true)
        soundManager?.pauseAll()

        val coins = saveManager.getCoins()
        val energyPacks = saveManager.getEnergyPackCount()
        val options = arrayOf(
            "Use Energy Pack (+60% Energy) [Owned: $energyPacks]",
            "Buy & Use Energy Pack (120 Coins)",
            "Buy Air-Brake Kit for Next Run (180 Coins)",
            "Buy Turbo Booster for Next Run (200 Coins)",
            if (saveManager.isRealLifeMode()) "Real Life Mode: ON (Tap to toggle)" else "Real Life Mode: OFF (Tap to toggle)",
            "Open Full Garage & Supplies"
        )

        AlertDialog.Builder(this, R.style.ThemeOverlay_Irs_Dialog)
            .setTitle(getString(R.string.shop_title, coins))
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        if (saveManager.consumeShopPack(GameSaveManager.getEnergyPackKey())) {
                            physics.refuelPartial(60f)
                            soundManager?.playStationChime()
                            showAnnouncement("Energy Pack Used · +60% Power Restored", false)
                        } else {
                            Toast.makeText(this, "No Energy Packs owned! Buy one below.", Toast.LENGTH_SHORT).show()
                        }
                    }
                    1 -> {
                        if (saveManager.spendCoins(120)) {
                            physics.refuelPartial(60f)
                            soundManager?.playStationChime()
                            binding.tvHudCoins.text = saveManager.getCoins().toString()
                            showAnnouncement("Energy Pack Purchased · +60% Power", false)
                        } else {
                            Toast.makeText(this, "Need 120 coins!", Toast.LENGTH_SHORT).show()
                        }
                    }
                    2 -> {
                        if (saveManager.buyShopPack(GameSaveManager.getBrakeKitKey(), 180)) {
                            soundManager?.playStationChime()
                            binding.tvHudCoins.text = saveManager.getCoins().toString()
                            Toast.makeText(this, "Air-Brake Kit purchased!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "Need 180 coins!", Toast.LENGTH_SHORT).show()
                        }
                    }
                    3 -> {
                        if (saveManager.buyShopPack(GameSaveManager.getBoosterPackKey(), 200)) {
                            soundManager?.playStationChime()
                            binding.tvHudCoins.text = saveManager.getCoins().toString()
                            Toast.makeText(this, "Turbo Booster purchased!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "Need 200 coins!", Toast.LENGTH_SHORT).show()
                        }
                    }
                    4 -> {
                        val next = !saveManager.isRealLifeMode()
                        saveManager.setRealLifeMode(next)
                        val rl = (activeMode == GameMode.REAL_LIFE) || next
                        physics.configureRealLife(rl, sessionWeatherAdhesion, sessionUseBooster, sessionUseBrakeKit)
                        binding.trainGameView.setRealLifeVisuals(rl)
                        Toast.makeText(this, getString(if (rl) R.string.real_life_on else R.string.real_life_off), Toast.LENGTH_SHORT).show()
                    }
                    5 -> {
                        val shopIntent = Intent(this, GarageActivity::class.java).apply {
                            putExtra(GarageActivity.EXTRA_OPEN_SHOP_TAB, true)
                        }
                        startActivity(shopIntent)
                        UiEffects.applyTransition(this)
                        return@setItems
                    }
                }
                binding.trainGameView.setPaused(false)
                soundManager?.resumeAll()
            }
            .setOnCancelListener {
                binding.trainGameView.setPaused(false)
                soundManager?.resumeAll()
            }
            .show()
    }

    private fun updateDirectionBadge() {
        if (!::physics.isInitialized) return
        when {
            physics.isReverseGear() -> {
                binding.tvDirectionState.setText(R.string.hud_dir_rev)
                binding.tvDirectionState.setTextColor(getColor(R.color.danger_red))
                binding.btnDirection.isActivated = false
            }
            physics.isSlowModeCap() -> {
                binding.tvDirectionState.setText(R.string.hud_dir_slow)
                binding.tvDirectionState.setTextColor(getColor(R.color.signal_orange))
                binding.btnDirection.isActivated = false
            }
            else -> {
                binding.tvDirectionState.setText(R.string.hud_dir_fwd)
                binding.tvDirectionState.setTextColor(getColor(R.color.railway_green))
                binding.btnDirection.isActivated = true
            }
        }
    }

    private fun setupControlListeners() {
        binding.btnDirection.setOnClickListener {
            when {
                physics.isReverseGear() -> {
                    if (physics.setReverseGearDirect(false)) {
                        physics.setSlowModeCap(false)
                        vibrateLight(20)
                        showAnnouncement("Drive Gear: FWD (Full Express Speed)", false)
                    } else {
                        Toast.makeText(this, "Stop completely before shifting out of REV!", Toast.LENGTH_SHORT).show()
                    }
                }
                physics.isSlowModeCap() -> {
                    if (physics.setReverseGearDirect(true)) {
                        physics.setSlowModeCap(false)
                        vibrateLight(25)
                        showAnnouncement("Drive Gear: REV (Reverse)", false)
                    } else {
                        Toast.makeText(this, "Stop completely before engaging REV!", Toast.LENGTH_SHORT).show()
                    }
                }
                else -> {
                    if (physics.setReverseGearDirect(false)) {
                        physics.setSlowModeCap(true)
                        vibrateLight(18)
                        showAnnouncement("Drive Gear: SLOW (Yard / Caution 50 km/h)", false)
                    } else {
                        Toast.makeText(this, "Stop completely before shifting gear!", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            updateDirectionBadge()
        }

        binding.leverThrottleBrake.setOnLeverChangeListener { value, fromUser ->
            if (!fromUser) return@setOnLeverChangeListener
            when {
                value > 0.08f -> {
                    physics.setBrakeAmount(0f)
                    physics.setThrottleFraction(value)
                    binding.btnBrake.isActivated = false
                }
                value < -0.08f -> {
                    val brakeFrac = min(1f, abs(value))
                    if (brakeFrac > 0.88f) {
                        physics.engageEmergencyBrake()
                        soundManager?.playBrakeHiss()
                        binding.btnBrake.isActivated = true
                    } else {
                        if (physics.isEmergencyBrake()) physics.releaseEmergencyBrake()
                        physics.setBrakeAmount(brakeFrac)
                        binding.btnBrake.isActivated = true
                        if (brakeFrac > 0.45f && physics.getSpeedKmh() > 12f) {
                            soundManager?.playBrakeHiss()
                        }
                    }
                }
                else -> {
                    if (physics.isEmergencyBrake()) physics.releaseEmergencyBrake()
                    physics.setThrottleNotch(0)
                    physics.setBrakeAmount(0f)
                    binding.btnBrake.isActivated = false
                }
            }
        }

        binding.btnBrake.setOnTouchListener { v, event ->
            UiEffects.handlePressScale(v, event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    v.isActivated = true
                    if (physics.isEmergencyBrake()) physics.releaseEmergencyBrake()
                    physics.setThrottleNotch(0)
                    physics.setBrakeAmount(0.86f)
                    binding.leverThrottleBrake.setLeverValue(-0.82f)
                    if (physics.getSpeedKmh() > 8f) soundManager?.playBrakeHiss()
                    vibrateLight(26)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    v.isActivated = false
                    if (!physics.isEmergencyBrake()) {
                        physics.setBrakeAmount(0f)
                        binding.leverThrottleBrake.setLeverValue(0f)
                    }
                    if (event.actionMasked == MotionEvent.ACTION_UP) v.performClick()
                    true
                }
                else -> false
            }
        }

        binding.btnEmergencyBrake.setOnClickListener {
            if (physics.isEmergencyBrake()) {
                physics.releaseEmergencyBrake()
                physics.setBrakeAmount(0f)
                binding.leverThrottleBrake.setLeverValue(0f)
                binding.btnEmergencyBrake.isActivated = false
                vibrateLight(30)
                showAnnouncement("Emergency Brake Released", false)
            } else {
                physics.engageEmergencyBrake()
                binding.leverThrottleBrake.setLeverValue(-1f)
                binding.btnEmergencyBrake.isActivated = true
                soundManager?.playBrakeHiss()
                vibrateLight(90)
                showAnnouncement("EMERGENCY BRAKE APPLIED!", true)
            }
        }

        binding.btnHeadlight.setOnClickListener {
            vibrateLight(20)
            binding.trainGameView.toggleHeadlights()
            val on = binding.trainGameView.isHeadlightsOn()
            binding.btnHeadlight.isActivated = on
            binding.tvLightLabel.setText(if (on) R.string.light_on else R.string.light_off)
            showAnnouncement(if (on) "Headlights ON · High Beam" else "Headlights OFF", false)
        }

        binding.btnDoors.setOnClickListener {
            if (physics.toggleDoors()) {
                vibrateLight(25)
                soundManager?.playStationChime()
                val open = physics.isDoorsOpen()
                binding.btnDoors.isActivated = open
                binding.tvDoorLabel.setText(if (open) R.string.doors_open else R.string.doors)
                showAnnouncement(if (open) "Train Doors Open" else "Train Doors Closed", false)
            } else {
                Toast.makeText(this, "Stop train at platform before opening doors!", Toast.LENGTH_SHORT).show()
            }
        }

        val lightInit = binding.trainGameView.isHeadlightsOn()
        binding.btnHeadlight.isActivated = lightInit
        binding.tvLightLabel.setText(if (lightInit) R.string.light_on else R.string.light_off)
    }

    private fun applyLeftHandedPreference() {
        val lpLeft = binding.leftControlCluster.layoutParams as RelativeLayout.LayoutParams
        val lpRight = binding.rightControlCluster.layoutParams as RelativeLayout.LayoutParams
        if (saveManager.isLeftHandedControls()) {
            lpLeft.removeRule(RelativeLayout.ALIGN_PARENT_START)
            lpLeft.addRule(RelativeLayout.ALIGN_PARENT_END)
            lpRight.removeRule(RelativeLayout.ALIGN_PARENT_END)
            lpRight.addRule(RelativeLayout.ALIGN_PARENT_START)
        } else {
            lpLeft.removeRule(RelativeLayout.ALIGN_PARENT_END)
            lpLeft.addRule(RelativeLayout.ALIGN_PARENT_START)
            lpRight.removeRule(RelativeLayout.ALIGN_PARENT_START)
            lpRight.addRule(RelativeLayout.ALIGN_PARENT_END)
        }
        binding.leftControlCluster.layoutParams = lpLeft
        binding.rightControlCluster.layoutParams = lpRight
    }

    private fun onHudTick(phys: TrainPhysics, mission: MissionManager, speedLimit: Float) {
        runOnUiThread {
            if (missionFinished || isFinishing || isDestroyed) return@runOnUiThread

            val kmh = phys.getSpeedKmh()
            binding.gaugeSpeedometer.setValue(kmh)
            binding.gaugeSpeedometer.setLimitValue(speedLimit)
            binding.tvHudSpeedLimit.text = speedLimit.toInt().toString()
            binding.tvHudDigitalSpeed.text = kmh.roundToInt().toString()
            binding.tvHudDigitalSpeed.setTextColor(
                getColor(if (kmh > speedLimit + 2f) R.color.danger_red else R.color.text_white)
            )

            when {
                phys.isEmergencyBrake() -> {
                    binding.tvHudNotchBadge.setText(R.string.hud_estop_state)
                    binding.tvHudNotchBadge.setTextColor(getColor(R.color.danger_red))
                }
                phys.getBrakeAmount() > 0.08f -> {
                    binding.tvHudNotchBadge.setText(R.string.hud_brk_state)
                    binding.tvHudNotchBadge.setTextColor(getColor(R.color.signal_orange))
                }
                phys.getThrottleNotch() > 0 -> {
                    binding.tvHudNotchBadge.text = getString(R.string.hud_notch_val, phys.getThrottleNotch())
                    binding.tvHudNotchBadge.setTextColor(getColor(R.color.railway_green))
                }
                else -> {
                    binding.tvHudNotchBadge.setText(R.string.hud_coast)
                    binding.tvHudNotchBadge.setTextColor(getColor(R.color.gold_highlight))
                }
            }

            val pressureVal = if (phys.isRealLifeMode()) {
                (phys.getBrakePipeBar() * 15f) + (phys.getThrottleNotch() * 4.5f)
            } else {
                25f + (phys.getThrottleNotch() * 9.5f) + (phys.getBrakeAmount() * 30f)
            }
            binding.gaugePressure.setValue(min(120f, pressureVal))

            if (phys.isRealLifeMode()) {
                if (phys.isWheelSlipping()) {
                    binding.tvHudRealLifeTelemetry.setText(R.string.hud_wheel_slip)
                    binding.tvHudRealLifeTelemetry.setTextColor(getColor(R.color.danger_red))
                } else {
                    binding.tvHudRealLifeTelemetry.text =
                        getString(R.string.hud_telemetry_real, phys.getBrakePipeBar(), phys.getThrottleNotch())
                    binding.tvHudRealLifeTelemetry.setTextColor(getColor(R.color.railway_green))
                }
            } else {
                binding.tvHudRealLifeTelemetry.text =
                    getString(R.string.hud_telemetry_arcade, phys.getThrottleNotch())
                binding.tvHudRealLifeTelemetry.setTextColor(getColor(R.color.railway_blue_light))
            }

            updateDebugOverlay(phys)

            if (activeMode == GameMode.ENDLESS) {
                binding.tvHudNextStation.setText(R.string.hud_endless)
                binding.tvHudDistance.text = getString(R.string.distance_km, phys.getPositionMeters() / 1000f)
                val pct = (((phys.getPositionMeters() % 1500f) / 1500f) * 100f).roundToInt()
                binding.pbRouteProgress.progress = pct
                binding.tvHudRoutePercent.text = getString(R.string.route_percent, pct)
                binding.tvHudTimer.setText(R.string.hud_endless)
            } else {
                binding.tvHudNextStation.text = mission.getNextStationName()
                val pct = min(100f, (phys.getPositionMeters() / max(1f, levelConfig.totalDistanceMeters)) * 100f).roundToInt()
                binding.pbRouteProgress.progress = pct
                binding.tvHudRoutePercent.text = getString(R.string.route_percent, pct)
                val remKm = max(0f, (levelConfig.totalDistanceMeters - phys.getPositionMeters()) / 1000f)
                binding.tvHudDistance.text = getString(R.string.distance_km, remKm)

                if (activeMode == GameMode.FREE_DRIVE) {
                    binding.tvHudTimer.setText(R.string.hud_free)
                } else {
                    val remSec = mission.getRemainingSeconds().roundToInt()
                    binding.tvHudTimer.text = String.format(Locale.US, "%02d:%02d", remSec / 60, remSec % 60)
                }
            }

            binding.tvHudEnergy.text = String.format(Locale.US, "%.0f%%", phys.getEnergyPercent())
            val doorsOpen = phys.isDoorsOpen()
            val lightOn = binding.trainGameView.isHeadlightsOn()
            binding.btnDoors.isActivated = doorsOpen
            binding.tvDoorLabel.setText(if (doorsOpen) R.string.doors_open else R.string.doors)
            binding.btnHeadlight.isActivated = lightOn
            binding.tvLightLabel.setText(if (lightOn) R.string.light_on else R.string.light_off)
            binding.btnEmergencyBrake.isActivated = phys.isEmergencyBrake()
            updateDirectionBadge()

            val nextSig = mission.getNextSignal(phys.getPositionMeters())
            if (nextSig != null) {
                val dSig = max(0f, nextSig.positionMeters - phys.getPositionMeters())
                val actionCue = when (nextSig.aspect) {
                    SignalAspect.RED -> "STOP"
                    SignalAspect.GREEN -> "CLEAR"
                    else -> "CAUTION"
                }
                binding.tvHudSignalStatus.text = String.format(Locale.US, "%s · %.0fm", actionCue, dSig)
                binding.viewHudSignalDot.setBackgroundResource(
                    when (nextSig.aspect) {
                        SignalAspect.RED -> R.drawable.signal_dot_red
                        SignalAspect.GREEN -> R.drawable.signal_dot_green
                        else -> R.drawable.signal_dot_orange
                    }
                )
            } else {
                binding.tvHudSignalStatus.setText(R.string.signal_clear)
                binding.viewHudSignalDot.setBackgroundResource(R.drawable.signal_dot_green)
            }

            if (mission.isCurrentlyBoarding()) {
                showAnnouncement(
                    getString(R.string.hud_boarding, mission.getNextStationName(), mission.getBoardingTimer()),
                    false
                )
            }
        }
    }

    private fun updateDebugOverlay(phys: TrainPhysics) {
        if (!saveManager.isDebugOverlayEnabled()) {
            if (binding.tvDebugOverlay.visibility != View.GONE) {
                binding.tvDebugOverlay.visibility = View.GONE
            }
            return
        }
        val gradePercent = phys.getLastGradientPercent()
        val slopeDeg = Math.toDegrees(atan((gradePercent / 100.0)))
        binding.tvDebugOverlay.visibility = View.VISIBLE
        binding.tvDebugOverlay.text = getString(
            R.string.debug_overlay_format,
            phys.getThrottleNotch(),
            phys.getBrakeAmount(),
            slopeDeg,
            gradePercent,
            phys.getAccelerationMs2(),
            phys.getSpeedKmh()
        )
    }

    private fun showAnnouncement(msg: String, isAlert: Boolean) {
        if (msg == binding.tvHudAnnouncement.text.toString() && binding.tvHudAnnouncement.alpha > 0.9f) {
            return
        }
        announcementHandler.removeCallbacksAndMessages(null)
        binding.tvHudAnnouncement.text = msg
        binding.tvHudAnnouncement.setTextColor(
            if (isAlert) Color.parseColor("#FF9F1C") else getColor(R.color.text_white)
        )
        binding.tvHudAnnouncement.alpha = 0f
        binding.tvHudAnnouncement.animate().alpha(1f).setDuration(260).start()
        if (!isAlert) {
            announcementHandler.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    binding.tvHudAnnouncement.animate().alpha(0.72f).setDuration(550).start()
                }
            }, 4200)
        }
    }

    override fun onAnnouncement(message: String, isAlert: Boolean) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                showAnnouncement(message, isAlert)
            }
        }
    }

    override fun onStationChime() {
        soundManager?.playStationChime()
    }

    override fun onMissionCompleted(result: MissionManager.MissionResult) {
        if (missionFinished) return
        missionFinished = true
        saveManager.recordLevelCompletion(
            levelConfig.levelNumber, result.stars, result.coinsEarned,
            result.distanceMeters / 1000f, result.smoothnessPercent
        )

        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                openResults(
                    true, result.stars, result.coinsEarned,
                    result.elapsedSeconds, result.distanceMeters, result.maxSpeedKmh,
                    result.smoothnessPercent, result.summary
                )
            }
        }
    }

    override fun onMissionFailed(reason: String) {
        if (missionFinished) return
        missionFinished = true
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                openResults(
                    false, 0, 25,
                    missionManager.getElapsedSeconds(), physics.getPositionMeters(),
                    physics.getMaxRecordedSpeedKmh(), physics.getSmoothnessScore(), reason
                )
            }
        }
    }

    private fun openResults(
        success: Boolean,
        stars: Int,
        coins: Int,
        timeSec: Float,
        distMeters: Float,
        maxSpeed: Float,
        smooth: Float,
        summary: String
    ) {
        binding.trainGameView.setPaused(true)
        soundManager?.pauseAll()
        val intent = Intent(this, ResultsActivity::class.java).apply {
            putExtra("SUCCESS", success)
            putExtra("LEVEL_NUM", levelConfig.levelNumber)
            putExtra("ROUTE_NAME", levelConfig.getRouteDisplay())
            putExtra("GAME_MODE", activeMode.name)
            putExtra("STARS", stars)
            putExtra("COINS", coins)
            putExtra("TIME_SEC", timeSec)
            putExtra("DIST_METERS", distMeters)
            putExtra("MAX_SPEED", maxSpeed)
            putExtra("SMOOTHNESS", smooth)
            putExtra("SUMMARY", summary)
        }
        startActivity(intent)
        UiEffects.applyTransition(this)
        finish()
    }

    private fun showPauseDialog() {
        binding.trainGameView.setPaused(true)
        soundManager?.pauseAll()

        val dialog = Dialog(this)
        pauseDialog = dialog
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_pause)
        dialog.setCancelable(false)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val tvStats = dialog.findViewById<TextView>(R.id.tvPauseStats)
        tvStats.text = getString(R.string.pause_stats, physics.getSpeedKmh(), physics.getPositionMeters() / 1000f)

        val btnResume = dialog.findViewById<View>(R.id.btnPauseResume)
        val btnRestart = dialog.findViewById<View>(R.id.btnPauseRestart)
        val btnSettings = dialog.findViewById<View>(R.id.btnPauseSettings)
        val btnMainMenu = dialog.findViewById<View>(R.id.btnPauseMainMenu)

        btnResume.setOnClickListener {
            dialog.dismiss()
            binding.trainGameView.setPaused(false)
            soundManager?.resumeAll()
        }

        btnRestart.setOnClickListener {
            dialog.dismiss()
            recreate()
        }

        btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            UiEffects.applyTransition(this)
        }

        btnMainMenu.setOnClickListener {
            dialog.dismiss()
            finish()
            UiEffects.applyTransition(this)
        }

        UiEffects.applyPressAnimation(btnResume, btnRestart, btnSettings, btnMainMenu)
        dialog.show()
    }

    private fun vibrateLight(ms: Long) {
        if (!saveManager.isVibrationEnabled()) return
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator != null && vibrator.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(ms)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        binding.tvHudCoins.text = saveManager.getCoins().toString()
        binding.tvHudStars.text = saveManager.getTotalStars().toString()
        applyLeftHandedPreference()
        updateHornBadge()
        binding.trainGameView.refreshSettings()
        soundManager?.updateVolumes()

        if (activeMode != GameMode.REAL_LIFE) {
            val rl = saveManager.isRealLifeMode()
            binding.trainGameView.setRealLifeVisuals(rl)
            if (::physics.isInitialized) {
                physics.configureRealLife(rl, sessionWeatherAdhesion, sessionUseBooster, sessionUseBrakeKit)
            }
        }
        if (pauseDialog?.isShowing != true) {
            binding.trainGameView.setPaused(false)
            soundManager?.resumeAll()
        }
    }

    override fun onPause() {
        super.onPause()
        binding.btnHorn.isPressed = false
        binding.btnHorn.isActivated = false
        binding.trainGameView.setPaused(true)
        soundManager?.pauseAll()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            binding.btnHorn.isPressed = false
            binding.btnHorn.isActivated = false
            soundManager?.stopHornLoop()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        soundManager?.stopHornLoop()
        announcementHandler.removeCallbacksAndMessages(null)
        pauseDialog?.let { if (it.isShowing) it.dismiss() }
        soundManager?.release()
        soundManager = null
    }

    companion object {
        const val EXTRA_LEVEL_NUM = "extra_level_num"
        const val EXTRA_GAME_MODE = "extra_game_mode"
        const val EXTRA_WEATHER = "extra_weather"
        const val EXTRA_TIME = "extra_time"
        const val EXTRA_TRAIN_ID = "extra_train_id"
    }
}

// Gameplay HUD control bindings, horn/door triggers, and pause lifecycle notes
