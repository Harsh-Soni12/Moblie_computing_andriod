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
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.indianrailway.simulator2d.LevelManager.GameMode
import com.indianrailway.simulator2d.LevelManager.LevelConfig
import com.indianrailway.simulator2d.LevelManager.SceneryStructure
import com.indianrailway.simulator2d.LevelManager.SceneryTheme
import com.indianrailway.simulator2d.LevelManager.SignalAspect
import com.indianrailway.simulator2d.LevelManager.StationFeature
import com.indianrailway.simulator2d.LevelManager.TimeOfDay
import com.indianrailway.simulator2d.LevelManager.WeatherType
import com.indianrailway.simulator2d.LevelManager.WorldTrack
import java.util.Locale
import java.util.Random
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * 60 FPS 2D & 2.5D Canvas SurfaceView rendering realistic Indian Railways:
 * - CHASE, LOCO_CLOSE, WIDE (full overscan), and layered 2.5D CAB_VIEW interior
 * - C1-smooth track elevation & true percent-gradient physics integration
 * - Articulated multi-car / per-bogie rail-following train consist
 * - Zero object allocations inside the render loop (pre-built Shaders, Paths, Matrix)
 */
class TrainGameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : SurfaceView(context, attrs), SurfaceHolder.Callback, Runnable {

    fun interface HudUpdateCallback {
        fun onHudTick(physics: TrainPhysics, mission: MissionManager, currentLimitKmh: Float)
    }

    enum class CameraMode { CHASE, LOCO_CLOSE, WIDE, CAB_VIEW }

    private class SmokePuff(
        var x: Float,
        var y: Float,
        var radius: Float,
        var vx: Float,
        var vy: Float,
        val isWhiteSteam: Boolean
    ) {
        var alpha: Float = if (isWhiteSteam) 0.68f else 0.85f
    }

    private var renderThread: Thread? = null
    @Volatile private var running = false
    @Volatile private var paused = false

    private var levelConfig: LevelConfig? = null
    private var worldTrack: WorldTrack? = null
    private var train: Train? = null
    private var trainLiveryIndex = 0
    private var physics: TrainPhysics? = null
    private var missionManager: MissionManager? = null
    private var soundManager: SoundManager? = null
    private var saveManager: GameSaveManager? = null
    private var hudCallback: HudUpdateCallback? = null

    private var headlightsOn = false
    private var realLifeVisuals = true
    private var cameraMode = CameraMode.CHASE
    private var cameraScale = 1.0f
    private var targetCameraScale = 1.0f

    private var graphicsQuality = 2
    private var sensitivityMultiplier = 1.0f
    private var highContrast = false

    private val skyPaint = Paint()
    private val hillPaintFar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hillPaintNear = Paint(Paint.ANTI_ALIAS_FLAG)
    private val groundPaint = Paint()
    private val ballastPaint = Paint()
    private val railPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sleeperPaint = Paint()
    private val wirePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mastPaint = Paint()
    private val trainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wheelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val windowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lightConePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val boardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val weatherPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val signalPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val smokePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cabPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cabStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val cabTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D6EBFF")
        textSize = 11f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val mountainPath = Path()
    private val embankmentPath = Path()
    private val pinePath = Path()
    private val lightPath = Path()
    private val nosePath = Path()
    private val cabFramePath = Path()
    private val cabDashPath = Path()
    private val cabLeftSideWinPath = Path()
    private val cabRightSideWinPath = Path()
    private val tempRect = RectF()
    private val shaderMatrix = Matrix()

    // Pre-built reusable shaders (populated in init / onSizeChanged / quantized night-step)
    private var cachedShaderW = -1
    private var cachedShaderH = -1
    private var cachedNightStep = -1
    private var cachedTrainId = ""
    private var cachedLiveryIdx = -1
    private var cachedTheme: SceneryTheme? = null
    private var cachedWeather: WeatherType? = null

    private var skyShader: LinearGradient? = null
    private var baseGroundShader: LinearGradient? = null
    private var embankmentShader: LinearGradient? = null
    private var fogShader: LinearGradient? = null
    private var cabGroundShader: LinearGradient? = null
    private var cabGlassSheenShader: LinearGradient? = null
    private var cabHoodShader: LinearGradient? = null
    private var cabSteamBoilerShader: LinearGradient? = null
    private var cabHeadlightShader: LinearGradient? = null
    private var cabDashShader: LinearGradient? = null
    private var cabConsoleStandShader: LinearGradient? = null
    private var cabFrameShader: LinearGradient? = null
    private var cabDashShadowShader: LinearGradient? = null
    private var locoBodyShader: LinearGradient? = null
    private var coachBodyShader: LinearGradient? = null
    private var steamBoilerShader: LinearGradient? = null
    private var steamSmokeboxShader: LinearGradient? = null
    private var steamCabShader: LinearGradient? = null
    private var tenderBodyShader: LinearGradient? = null

    private val sunGlowShader = RadialGradient(
        0f, 0f, 1f,
        Color.argb(95, 255, 220, 140), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )
    private val moonGlowShader = RadialGradient(
        0f, 0f, 1f,
        Color.argb(65, 180, 210, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )
    private val cabSunGlareShader = RadialGradient(
        0f, 0f, 1f,
        Color.argb(75, 255, 232, 165), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )
    private val sigRedGlowShader = RadialGradient(
        0f, 0f, 1f,
        Color.argb(125, 255, 59, 59), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )
    private val sigGreenGlowShader = RadialGradient(
        0f, 0f, 1f,
        Color.argb(125, 46, 230, 138), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )
    private val sigAmberGlowShader = RadialGradient(
        0f, 0f, 1f,
        Color.argb(125, 255, 159, 28), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )
    private val lampGlowShader = RadialGradient(
        0f, 0f, 1f,
        Color.argb(120, 255, 224, 140), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )
    private val sparkGlowShader = RadialGradient(
        0f, 0f, 1f,
        Color.argb(230, 140, 220, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP
    )
    private val softShadowShader = RadialGradient(
        0f, 0f, 1f,
        Color.argb(135, 0, 0, 0), Color.argb(0, 0, 0, 0), Shader.TileMode.CLAMP
    )
    private val windowGlassShader = LinearGradient(
        -16f, -18f, 16f, 18f,
        Color.argb(125, 255, 255, 255), Color.argb(18, 255, 255, 255), Shader.TileMode.CLAMP
    )
    private val roofHighlightShader = LinearGradient(
        0f, 0f, 0f, 8f,
        Color.argb(115, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP
    )
    private val locoHeadlightShader = LinearGradient(
        0f, 0f, 410f, 0f,
        Color.argb(145, 255, 246, 175), Color.argb(0, 255, 246, 175), Shader.TileMode.CLAMP
    )
    private val steamHeadlightShader = LinearGradient(
        0f, 0f, 430f, 0f,
        Color.argb(145, 255, 246, 175), Color.argb(0, 255, 246, 175), Shader.TileMode.CLAMP
    )
    private val waterfallShader = LinearGradient(
        0f, 0f, 0f, 1f,
        Color.argb(170, 210, 240, 255), Color.argb(90, 175, 225, 245), Shader.TileMode.CLAMP
    )
    private val passingHeadlightLeftShader = LinearGradient(
        0f, 0f, -340f, 0f,
        Color.argb(145, 255, 244, 170), Color.argb(0, 255, 244, 170), Shader.TileMode.CLAMP
    )
    private val passingBeamPath = Path()
    private val passingDepthPath = Path()

    private val rainDrops = ArrayList<FloatArray>(110)
    private val stars = ArrayList<FloatArray>(65)
    private val clouds = ArrayList<FloatArray>(8)
    private val smokePuffs = ArrayList<SmokePuff>(64)

    private data class PassingTrain(
        var positionMeters: Float,
        val speedMps: Float,
        val locoColor: Int,
        val stripeColor: Int,
        val coachColor: Int,
        val coachCount: Int,
        val isFreight: Boolean,
        val isElectric: Boolean,
        val isAero: Boolean,
        var hornPlayed: Boolean = false,
        var whooshPlayed: Boolean = false,
        var passedPlayer: Boolean = false
    )

    private val passingTrains = ArrayList<PassingTrain>(4)
    private var nextPassingSpawnMeters = 260f
    private var passingTrainSeed = 0

    private var smokeAccumulator = 0f
    private var dynamicCycleTime = 0f
    private var signalBlinkTimer = 0f
    private var hudEmitAccumulator = 0f
    private var screenFlashAlpha = 0f
    private var pantographSparkTimer = 0f
    private var wiperAngle = 0f

    init {
        holder.addCallback(this)
        isFocusable = true
        val r = Random(42)
        for (i in 0 until 110) {
            rainDrops.add(floatArrayOf(r.nextFloat(), r.nextFloat(), 16f + r.nextFloat() * 20f))
        }
        for (i in 0 until 65) {
            stars.add(floatArrayOf(r.nextFloat(), r.nextFloat() * 0.45f, 1.3f + r.nextFloat() * 2.1f))
        }
        for (i in 0 until 8) {
            clouds.add(floatArrayOf(r.nextFloat(), 0.08f + r.nextFloat() * 0.24f, 65f + r.nextFloat() * 85f, 0.3f + r.nextFloat() * 0.5f))
        }
    }

    fun configure(
        config: LevelConfig,
        track: WorldTrack,
        train: Train,
        liveryIndex: Int,
        physics: TrainPhysics,
        missionManager: MissionManager,
        soundManager: SoundManager?,
        saveManager: GameSaveManager,
        callback: HudUpdateCallback?
    ) {
        this.levelConfig = config
        this.worldTrack = track
        this.train = train
        this.trainLiveryIndex = liveryIndex
        this.physics = physics
        this.missionManager = missionManager
        this.soundManager = soundManager
        this.saveManager = saveManager
        this.hudCallback = callback

        this.graphicsQuality = saveManager.getGraphicsQuality()
        this.sensitivityMultiplier = saveManager.getControlSensitivity()
        this.highContrast = saveManager.isHighContrastMode()
        this.realLifeVisuals = (config.mode == GameMode.REAL_LIFE) || saveManager.isRealLifeMode()
        this.headlightsOn = (config.timeOfDay == TimeOfDay.NIGHT || config.weather == WeatherType.FOG)
        this.passingTrains.clear()
        this.nextPassingSpawnMeters = 260f
        this.passingTrainSeed = config.levelNumber
        applyGraphicsQualityToPaints()
        this.cachedShaderW = -1
        if (width > 0 && height > 0) {
            rebuildCachedShaders(width, height, getNightFactor())
        }
    }

    fun configure(
        config: LevelConfig,
        track: WorldTrack,
        train: Train,
        liveryIndex: Int,
        physics: TrainPhysics,
        missionManager: MissionManager,
        soundManager: SoundManager?,
        saveManager: GameSaveManager,
        callback: (TrainPhysics, MissionManager, Float) -> Unit
    ) {
        configure(
            config, track, train, liveryIndex, physics, missionManager,
            soundManager, saveManager, HudUpdateCallback(callback)
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            rebuildCabGeometry(w, h)
            if (levelConfig != null && train != null) {
                rebuildCachedShaders(w, h, getNightFactor())
            }
        }
    }

    private fun rebuildCabGeometry(w: Int, h: Int) {
        val wf = w.toFloat()
        val hf = h.toFloat()

        // Slender modern curved windshield bulkhead surround with true see-through side cab windows
        cabFramePath.reset()
        cabFramePath.fillType = Path.FillType.EVEN_ODD
        cabFramePath.moveTo(0f, 0f)
        cabFramePath.lineTo(wf, 0f)
        cabFramePath.lineTo(wf, hf * 0.72f)
        cabFramePath.lineTo(wf * 0.93f, hf * 0.68f)
        cabFramePath.lineTo(wf * 0.91f, hf * 0.115f)
        cabFramePath.quadTo(wf * 0.50f, hf * 0.040f, wf * 0.09f, hf * 0.115f)
        cabFramePath.lineTo(wf * 0.07f, hf * 0.68f)
        cabFramePath.lineTo(0f, hf * 0.72f)
        cabFramePath.close()

        // Left & right angled driver side windows punched directly through cab pillars
        cabLeftSideWinPath.reset()
        cabLeftSideWinPath.moveTo(wf * 0.008f, hf * 0.135f)
        cabLeftSideWinPath.lineTo(wf * 0.066f, hf * 0.120f)
        cabLeftSideWinPath.lineTo(wf * 0.054f, hf * 0.595f)
        cabLeftSideWinPath.lineTo(wf * 0.008f, hf * 0.630f)
        cabLeftSideWinPath.close()
        cabFramePath.addPath(cabLeftSideWinPath)

        cabRightSideWinPath.reset()
        cabRightSideWinPath.moveTo(wf * 0.992f, hf * 0.135f)
        cabRightSideWinPath.lineTo(wf * 0.934f, hf * 0.120f)
        cabRightSideWinPath.lineTo(wf * 0.946f, hf * 0.595f)
        cabRightSideWinPath.lineTo(wf * 0.992f, hf * 0.630f)
        cabRightSideWinPath.close()
        cabFramePath.addPath(cabRightSideWinPath)

        // Molded sloped driver control dashboard curving cleanly into the floor
        cabDashPath.reset()
        cabDashPath.moveTo(0f, hf * 0.72f)
        cabDashPath.lineTo(wf * 0.07f, hf * 0.675f)
        cabDashPath.lineTo(wf * 0.32f, hf * 0.642f)
        cabDashPath.lineTo(wf * 0.68f, hf * 0.642f)
        cabDashPath.lineTo(wf * 0.93f, hf * 0.675f)
        cabDashPath.lineTo(wf, hf * 0.72f)
        cabDashPath.lineTo(wf, hf)
        cabDashPath.lineTo(0f, hf)
        cabDashPath.close()
    }

    private fun ensureShadersForFrame(w: Int, h: Int, nightFactor: Float) {
        val nightStep = (nightFactor * 24f).roundToInt()
        val tid = train?.id ?: ""
        val th = levelConfig?.theme
        val wt = levelConfig?.weather
        if (w != cachedShaderW || h != cachedShaderH || nightStep != cachedNightStep ||
            tid != cachedTrainId || trainLiveryIndex != cachedLiveryIdx ||
            th != cachedTheme || wt != cachedWeather
        ) {
            rebuildCachedShaders(w, h, nightFactor)
        }
    }

    private fun rebuildCachedShaders(w: Int, h: Int, nightFactor: Float) {
        if (w <= 0 || h <= 0) return
        cachedShaderW = w
        cachedShaderH = h
        cachedNightStep = (nightFactor * 24f).roundToInt()
        cachedTrainId = train?.id ?: ""
        cachedLiveryIdx = trainLiveryIndex
        cachedTheme = levelConfig?.theme
        cachedWeather = levelConfig?.weather

        val dayTop = Color.parseColor("#5CA8DB")
        val dayHorizon = Color.parseColor("#DDF0FA")
        val sunsetTop = Color.parseColor("#2A3566")
        val sunsetHorizon = Color.parseColor("#F7944D")
        val nightTop = Color.parseColor("#040B16")
        val nightHorizon = Color.parseColor("#102742")

        var topColor: Int
        var botColor: Int
        if (nightFactor < 0.45f) {
            val t = nightFactor / 0.45f
            topColor = blendColors(dayTop, sunsetTop, t)
            botColor = blendColors(dayHorizon, sunsetHorizon, t)
        } else {
            val t = (nightFactor - 0.45f) / 0.55f
            topColor = blendColors(sunsetTop, nightTop, t)
            botColor = blendColors(sunsetHorizon, nightHorizon, t)
        }
        if (cachedWeather == WeatherType.RAIN || cachedWeather == WeatherType.STORM) {
            topColor = blendColors(topColor, Color.parseColor("#3E4F5E"), 0.58f)
            botColor = blendColors(botColor, Color.parseColor("#6A7B8A"), 0.55f)
        }
        skyShader = LinearGradient(0f, 0f, 0f, h * 0.78f, topColor, botColor, Shader.TileMode.CLAMP)

        val soilTop = blendColors(
            if (cachedTheme == SceneryTheme.SNOW_HIMALAYA) Color.parseColor("#CBD8E3") else Color.parseColor("#5B4332"),
            Color.parseColor("#16110D"), nightFactor * 0.78f
        )
        val soilBot = blendColors(
            if (cachedTheme == SceneryTheme.SNOW_HIMALAYA) Color.parseColor("#8D9FAD") else Color.parseColor("#38261A"),
            Color.parseColor("#0B0806"), nightFactor * 0.80f
        )
        baseGroundShader = LinearGradient(0f, h * 0.65f, 0f, h.toFloat(), soilTop, soilBot, Shader.TileMode.CLAMP)
        embankmentShader = LinearGradient(0f, h * 0.64f, 0f, h * 1.28f, soilTop, soilBot, Shader.TileMode.CLAMP)

        fogShader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            Color.argb((145 * (1f - nightFactor * 0.35f)).toInt(), 200, 214, 226),
            Color.argb((185 * (1f - nightFactor * 0.35f)).toInt(), 180, 196, 210), Shader.TileMode.CLAMP
        )

        val horizonY = h * 0.405f
        val cabTop = if (cachedTheme == SceneryTheme.DESERT) {
            blendColors(Color.parseColor("#C2A774"), Color.parseColor("#1D1912"), nightFactor * 0.85f)
        } else {
            blendColors(Color.parseColor("#4D703A"), Color.parseColor("#0D180B"), nightFactor * 0.85f)
        }
        val cabBot = if (cachedTheme == SceneryTheme.DESERT) {
            blendColors(Color.parseColor("#9C8253"), Color.parseColor("#14110C"), nightFactor * 0.85f)
        } else {
            blendColors(Color.parseColor("#314B25"), Color.parseColor("#070F06"), nightFactor * 0.85f)
        }
        cabGroundShader = LinearGradient(0f, horizonY, 0f, h.toFloat(), cabTop, cabBot, Shader.TileMode.CLAMP)
        cabGlassSheenShader = LinearGradient(
            0f, 0f, w * 0.34f, h * 0.56f,
            Color.argb(34, 210, 238, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        cabSteamBoilerShader = LinearGradient(
            w * 0.08f, h * 0.54f, w * 0.32f, h * 0.72f,
            Color.parseColor("#3B4249"), Color.parseColor("#111418"), Shader.TileMode.CLAMP
        )
        cabHeadlightShader = LinearGradient(
            0f, h.toFloat(), 0f, horizonY,
            Color.argb(175, 255, 248, 195), Color.argb(18, 255, 245, 185), Shader.TileMode.CLAMP
        )
        cabFrameShader = LinearGradient(
            0f, 0f, 0f, h * 0.72f,
            blendColors(Color.parseColor("#2A3642"), Color.parseColor("#0C1218"), nightFactor * 0.65f),
            blendColors(Color.parseColor("#121922"), Color.parseColor("#060A0F"), nightFactor * 0.7f),
            Shader.TileMode.CLAMP
        )
        cabDashShader = LinearGradient(
            0f, h * 0.64f, 0f, h.toFloat(),
            blendColors(Color.parseColor("#2A3540"), Color.parseColor("#121820"), nightFactor * 0.55f),
            Color.parseColor("#0A0F14"),
            Shader.TileMode.CLAMP
        )
        cabConsoleStandShader = LinearGradient(
            0f, h * 0.68f, 0f, h * 0.90f,
            Color.parseColor("#394654"), Color.parseColor("#141A21"), Shader.TileMode.CLAMP
        )
        cabDashShadowShader = LinearGradient(
            0f, h * 0.71f, 0f, h * 0.80f,
            Color.argb(150, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP
        )

        train?.let { t ->
            val hoodCol = t.getLiveryPrimary(trainLiveryIndex)
            cabHoodShader = LinearGradient(
                0f, h * 0.62f, 0f, h * 0.71f,
                blendColors(hoodCol, Color.WHITE, 0.16f),
                blendColors(hoodCol, Color.BLACK, 0.35f),
                Shader.TileMode.CLAMP
            )
            locoBodyShader = LinearGradient(
                0f, -98f, 0f, -20f,
                blendColors(hoodCol, Color.WHITE, 0.22f),
                blendColors(hoodCol, Color.BLACK, 0.28f),
                Shader.TileMode.CLAMP
            )
            val coachCol = t.coachColor
            coachBodyShader = LinearGradient(
                0f, -93f, 0f, -20f,
                blendColors(coachCol, Color.WHITE, 0.18f),
                blendColors(coachCol, Color.BLACK, 0.24f),
                Shader.TileMode.CLAMP
            )
            val sbCol = t.secondaryColor
            steamSmokeboxShader = LinearGradient(
                0f, -92f, 0f, -36f,
                blendColors(sbCol, Color.WHITE, 0.22f),
                blendColors(sbCol, Color.BLACK, 0.30f),
                Shader.TileMode.CLAMP
            )
        }
        steamBoilerShader = LinearGradient(
            0f, -92f, 0f, -36f,
            Color.parseColor("#444B53"), Color.parseColor("#0F1215"), Shader.TileMode.CLAMP
        )
        steamCabShader = LinearGradient(
            0f, -108f, 0f, -20f,
            Color.parseColor("#2F353C"), Color.parseColor("#121518"), Shader.TileMode.CLAMP
        )
        tenderBodyShader = LinearGradient(
            0f, -84f, 0f, -20f,
            Color.parseColor("#2F343A"), Color.parseColor("#101215"), Shader.TileMode.CLAMP
        )
    }

    fun setRealLifeVisuals(realLife: Boolean) { this.realLifeVisuals = realLife }
    fun isRealLifeVisuals(): Boolean = realLifeVisuals

    /** Re-reads graphics, sensitivity, high-contrast, and realism settings after returning from SettingsActivity. */
    fun refreshSettings() {
        val sm = saveManager ?: return
        val newGfx = sm.getGraphicsQuality()
        val gfxChanged = (newGfx != graphicsQuality)
        graphicsQuality = newGfx
        sensitivityMultiplier = sm.getControlSensitivity()
        highContrast = sm.isHighContrastMode()
        realLifeVisuals = (levelConfig?.mode == GameMode.REAL_LIFE) || sm.isRealLifeMode()
        applyGraphicsQualityToPaints()
        if (gfxChanged && width > 0 && height > 0) {
            cachedShaderW = -1
            rebuildCachedShaders(width, height, getNightFactor())
        }
        invalidate()
    }

    private fun applyGraphicsQualityToPaints() {
        val aa = graphicsQuality >= 1
        hillPaintFar.isAntiAlias = aa
        hillPaintNear.isAntiAlias = aa
        railPaint.isAntiAlias = aa
        wirePaint.isAntiAlias = aa
        trainPaint.isAntiAlias = aa
        accentPaint.isAntiAlias = aa
        darkPaint.isAntiAlias = aa
        wheelPaint.isAntiAlias = aa
        windowPaint.isAntiAlias = aa
        lightConePaint.isAntiAlias = aa
        weatherPaint.isAntiAlias = aa
        signalPaint.isAntiAlias = aa
        smokePaint.isAntiAlias = aa
        shadowPaint.isAntiAlias = aa
    }
    fun setPaused(paused: Boolean) { this.paused = paused }
    fun isPaused(): Boolean = paused
    fun toggleHeadlights() { headlightsOn = !headlightsOn }
    fun isHeadlightsOn(): Boolean = headlightsOn

    fun cycleCameraDirection(delta: Int) {
        val vals = CameraMode.values()
        val next = (cameraMode.ordinal + delta + vals.size) % vals.size
        cameraMode = vals[next]
        updateTargetScale()
    }

    fun cycleCameraMode(): CameraMode {
        cycleCameraDirection(1)
        return cameraMode
    }

    private fun updateTargetScale() {
        targetCameraScale = when (cameraMode) {
            CameraMode.WIDE -> 0.78f
            CameraMode.LOCO_CLOSE -> 1.24f
            else -> 1.0f
        }
    }

    fun getCameraMode(): CameraMode = cameraMode

    override fun surfaceCreated(holder: SurfaceHolder) {
        running = true
        renderThread = Thread(this, "TrainGameLoop").apply { start() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        renderThread?.let { t ->
            try { t.join(1000L) } catch (_: InterruptedException) {}
            renderThread = null
        }
    }

    override fun run() {
        var lastTimeNs = System.nanoTime()
        val targetFrameNs = 16_666_667L

        while (running) {
            val nowNs = System.nanoTime()
            var dt = (nowNs - lastTimeNs) / 1_000_000_000f
            lastTimeNs = nowNs
            if (dt > 0.05f) dt = 0.05f

            if (!paused && physics != null && missionManager != null &&
                levelConfig != null && worldTrack != null && train != null
            ) {
                updateSimulation(dt)
            }

            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas()
                if (canvas != null) {
                    synchronized(holder) {
                        drawScene(canvas)
                    }
                }
            } finally {
                if (canvas != null) {
                    holder.unlockCanvasAndPost(canvas)
                }
            }

            val frameDuration = System.nanoTime() - nowNs
            val sleepMs = (targetFrameNs - frameDuration) / 1_000_000L
            if (sleepMs > 1L) {
                try { Thread.sleep(sleepMs) } catch (_: InterruptedException) {}
            }
        }
    }

    private fun updateSimulation(dt: Float) {
        val phys = physics ?: return
        val mission = missionManager ?: return
        val cfg = levelConfig ?: return
        val track = worldTrack ?: return
        val activeTrain = train ?: return

        dynamicCycleTime += dt
        signalBlinkTimer += dt
        wiperAngle = sin(dynamicCycleTime * 3.4f)
        if (pantographSparkTimer > 0f) pantographSparkTimer -= dt
        cameraScale += (targetCameraScale - cameraScale) * min(1f, dt * 6f)

        val pos = phys.getPositionMeters()
        val slopeDeg = getTrackSlopeDegrees(pos)
        // Screen Y points downward, so positive slopeDeg is downhill; negate for physics (+uphill).
        val gradientPercent = (100.0 * tan(Math.toRadians((-slopeDeg).toDouble()))).toFloat()

        // Feed the live limit to physics so gravity alone can never run the train away on a downgrade.
        phys.setSpeedLimitKmh(mission.getCurrentSpeedLimitKmh())
        val step = phys.update(dt, gradientPercent, sensitivityMultiplier)
        if (step.triggerWheelClack) {
            soundManager?.playWheelClack(phys.getSpeedKmh())
        }
        soundManager?.updateEngineSound(phys.getSpeedKmh(), phys.getThrottleNotch())

        if (realLifeVisuals && activeTrain.isElectric && phys.getThrottleNotch() >= 5 && phys.getSpeedKmh() > 25f) {
            if (Math.random() < (if (cfg.weather == WeatherType.RAIN) 0.045 else 0.015)) {
                pantographSparkTimer = 0.12f
            }
        }

        val spawnInterval = if (graphicsQuality == 0) 999f else if (activeTrain.isSteam) 0.07f else 0.14f
        smokeAccumulator += dt * (1.2f + phys.getThrottleNotch() * 0.75f)
        if (graphicsQuality >= 1 && smokeAccumulator >= spawnInterval &&
            (activeTrain.isSteam || !activeTrain.isElectric || phys.getThrottleNotch() > 0)
        ) {
            smokeAccumulator = 0f
            val maxPuffs = if (activeTrain.isSteam) 58 else 30
            if (smokePuffs.size < maxPuffs && width > 0 && height > 0) {
                val locoFrontX = width * 0.72f
                val trackY = getTrackScreenY(pos, height)
                if (activeTrain.isSteam) {
                    val stackX = locoFrontX - 66f
                    val stackY = trackY - 124f
                    smokePuffs.add(
                        SmokePuff(
                            stackX, stackY, 12f + Math.random().toFloat() * 11f,
                            -120f - phys.getSpeedKmh() * 1.7f, -46f - Math.random().toFloat() * 26f, false
                        )
                    )
                    if (phys.getSpeedKmh() > 2f || phys.getThrottleNotch() > 0) {
                        smokePuffs.add(
                            SmokePuff(
                                locoFrontX - 78f, trackY - 26f, 7f + Math.random().toFloat() * 6f,
                                -85f - phys.getSpeedKmh() * 1.2f, -12f - Math.random().toFloat() * 14f, true
                            )
                        )
                    }
                } else {
                    val sx = width * 0.56f
                    val sy = trackY - 98f
                    smokePuffs.add(
                        SmokePuff(
                            sx, sy, 9f + Math.random().toFloat() * 9f,
                            -105f - phys.getSpeedKmh() * 1.5f, -34f - Math.random().toFloat() * 22f, false
                        )
                    )
                }
            }
        }

        val it = smokePuffs.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.radius += (if (activeTrain.isSteam && !p.isWhiteSteam) 24f else 19f) * dt
            p.alpha -= (if (p.isWhiteSteam) 0.65f else if (activeTrain.isSteam) 0.28f else if (activeTrain.isElectric) 0.72f else 0.42f) * dt
            if (p.alpha <= 0f) it.remove()
        }

        for (s in track.structures) {
            if (s.type == SceneryStructure.Type.CROSSING && !s.bellPlayed) {
                val d = s.startMeters - pos
                if (d > 0f && d < 205f && phys.getSpeedKmh() > 2f) {
                    s.bellPlayed = true
                    soundManager?.playCrossingBell()
                }
            }
        }

        updatePassingTrains(dt, pos, phys, cfg)

        if (cfg.weather == WeatherType.STORM) {
            if (screenFlashAlpha > 0f) screenFlashAlpha = max(0f, screenFlashAlpha - dt * 2.5f)
            else if (Math.random() < 0.005) screenFlashAlpha = 0.48f
        }

        if (cfg.weather == WeatherType.RAIN || cfg.weather == WeatherType.STORM) {
            for (drop in rainDrops) {
                drop[0] -= dt * (0.18f + phys.getSpeedKmh() * 0.0045f)
                drop[1] += dt * 1.55f
                if (drop[1] > 1f) { drop[1] = 0f; drop[0] = Math.random().toFloat() }
                if (drop[0] < 0f) drop[0] += 1f
            }
        } else if (cfg.weather == WeatherType.SNOW) {
            for (flake in rainDrops) {
                flake[0] -= dt * (0.04f + phys.getSpeedKmh() * 0.0018f)
                flake[1] += dt * 0.24f
                if (flake[1] > 1f) { flake[1] = 0f; flake[0] = Math.random().toFloat() }
                if (flake[0] < 0f) flake[0] += 1f
            }
        }

        mission.update(dt, phys)

        hudEmitAccumulator += dt
        if (hudEmitAccumulator >= 0.08f) {
            hudEmitAccumulator = 0f
            hudCallback?.onHudTick(phys, mission, mission.getCurrentSpeedLimitKmh())
        }
    }

    private fun getTrackElevationOffsetPx(meterPos: Float): Float {
        var hillWeight = 1f
        val track = worldTrack
        if (track != null) {
            for (st in track.stations) {
                val leftFlat = st.stopTargetMeters - STATION_FLAT_BEFORE_M
                val rightFlat = st.stopTargetMeters + STATION_FLAT_AFTER_M
                val distOut = when {
                    meterPos < leftFlat -> leftFlat - meterPos
                    meterPos > rightFlat -> meterPos - rightFlat
                    else -> 0f
                }
                if (distOut <= 0f) {
                    hillWeight = 0f
                    break
                } else if (distOut < STATION_BLEND_M) {
                    val t = distOut / STATION_BLEND_M
                    val smooth = t * t * (3f - 2f * t)
                    hillWeight = min(hillWeight, smooth)
                }
            }
        }
        val amp = if (levelConfig?.theme == SceneryTheme.MOUNTAIN) 24f else 12f
        return sin(meterPos * 0.0075f) * amp * hillWeight
    }

    private fun getTrackScreenY(meterPos: Float, h: Int): Float =
        h * 0.68f + getTrackElevationOffsetPx(meterPos)

    private fun getTrackSlopeDegrees(meterPos: Float): Float {
        val deltaM = 1.25f
        val y1 = getTrackElevationOffsetPx(meterPos - deltaM)
        val y2 = getTrackElevationOffsetPx(meterPos + deltaM)
        val deg = Math.toDegrees(atan2((y2 - y1).toDouble(), (2f * deltaM * PIXELS_PER_METER).toDouble())).toFloat()
        return max(-MAX_TRACK_SLOPE_DEG, min(MAX_TRACK_SLOPE_DEG, deg))
    }

    private fun getNightFactor(): Float {
        val cfg = levelConfig ?: return 0f
        return when (cfg.timeOfDay) {
            TimeOfDay.NIGHT -> 1.0f
            TimeOfDay.SUNSET -> 0.42f
            TimeOfDay.DYNAMIC -> ((sin(dynamicCycleTime * 0.045 - Math.PI / 2.0) + 1.0) * 0.5).toFloat()
            else -> 0f
        }
    }

    private fun drawScene(canvas: Canvas) {
        val w = canvas.width
        val h = canvas.height
        val phys = physics ?: return
        val cfg = levelConfig ?: return
        val track = worldTrack ?: return
        val activeTrain = train ?: return
        if (w <= 0 || h <= 0) return

        val nightFactor = getNightFactor()
        ensureShadersForFrame(w, h, nightFactor)

        if (cameraMode == CameraMode.CAB_VIEW) {
            drawFirstPersonCabScene(canvas, w, h, nightFactor, phys, cfg, track, activeTrain)
            return
        }

        drawSkyAndCelestial(canvas, w, h, nightFactor, phys, cfg)

        val worldPos = phys.getPositionMeters()
        val locoScreenX = w * 0.72f
        val cameraLeftMeters = worldPos - (locoScreenX / PIXELS_PER_METER)
        val baseTrackY = h * 0.68f

        // Screen-space base ground fill below horizon prevents blank gaps at any zoom level
        groundPaint.shader = baseGroundShader
        canvas.drawRect(0f, baseTrackY - 8f, w.toFloat(), h.toFloat(), groundPaint)
        groundPaint.shader = null

        val pivotX = w * 0.55f
        val pivotY = baseTrackY
        val invScale = if (cameraScale < 1f) (1f / max(0.55f, cameraScale)) else 1f
        val worldLeftPx = min(0f, pivotX - (pivotX * invScale) - 180f)
        val worldRightPx = max(w.toFloat(), pivotX + ((w - pivotX) * invScale) + 180f)
        val worldBottomPx = max(h.toFloat(), pivotY + ((h - pivotY) * invScale) + 160f)

        canvas.save()
        if (cameraScale != 1.0f) {
            canvas.scale(cameraScale, cameraScale, pivotX, pivotY)
        }

        drawParallaxLandscape(canvas, w, h, baseTrackY, worldPos, nightFactor, worldLeftPx, worldRightPx, cfg)

        var insideTunnel = false
        for (s in track.structures) {
            if (s.type == SceneryStructure.Type.BRIDGE) {
                drawBridge(canvas, s, cameraLeftMeters, h, worldLeftPx, worldRightPx, worldBottomPx, nightFactor)
            } else if (s.type == SceneryStructure.Type.TUNNEL) {
                drawTunnelBack(canvas, s, cameraLeftMeters, h, worldLeftPx, worldRightPx)
                if (worldPos >= s.startMeters && worldPos <= s.endMeters) insideTunnel = true
            }
        }

        for (st in track.stations) {
            drawStation(canvas, st, cameraLeftMeters, getTrackScreenY(st.stopTargetMeters, h), worldLeftPx, worldRightPx, nightFactor)
        }

        for (s in track.structures) {
            if (s.type == SceneryStructure.Type.CROSSING) {
                drawCrossing(canvas, s, cameraLeftMeters, getTrackScreenY(s.startMeters, h), worldLeftPx, worldRightPx, worldPos, nightFactor)
            }
        }

        drawSlopedTrackAndCatenary(canvas, h, cameraLeftMeters, worldLeftPx, worldRightPx, worldBottomPx, nightFactor, cfg, activeTrain)
        drawPassingTrainsExterior(canvas, cameraLeftMeters, h, worldLeftPx, worldRightPx, nightFactor)
        drawKmPosts(canvas, cameraLeftMeters, h, worldLeftPx, worldRightPx, nightFactor)
        drawSignalsAndSpeedBoards(canvas, cameraLeftMeters, h, worldLeftPx, worldRightPx, track)

        for (p in smokePuffs) {
            val alphaInt = max(0, min(255, (p.alpha * 215f).toInt()))
            smokePaint.color = when {
                p.isWhiteSteam -> Color.argb(alphaInt, 232, 238, 245)
                activeTrain.isSteam -> Color.argb(alphaInt, 36, 40, 46)
                else -> {
                    val smokeBase = if (activeTrain.isElectric) 235 else 85
                    Color.argb(alphaInt, smokeBase, smokeBase + 4, smokeBase + 8)
                }
            }
            canvas.drawCircle(p.x, p.y, p.radius, smokePaint)
        }

        drawTrainConsist(canvas, locoScreenX, cameraLeftMeters, h, nightFactor, insideTunnel, worldLeftPx, phys, activeTrain)

        for (s in track.structures) {
            if (s.type == SceneryStructure.Type.TUNNEL) {
                drawTunnelFront(canvas, s, cameraLeftMeters, h, worldLeftPx, worldRightPx, nightFactor)
            }
        }

        canvas.restore()
        drawWeatherOverlay(canvas, w, h, nightFactor, insideTunnel, cfg)
    }

    private fun drawRadialGlow(canvas: Canvas, unitShader: RadialGradient, cx: Float, cy: Float, radius: Float) {
        shaderMatrix.reset()
        shaderMatrix.setScale(radius, radius)
        shaderMatrix.postTranslate(cx, cy)
        unitShader.setLocalMatrix(shaderMatrix)
        lightConePaint.shader = unitShader
        canvas.drawCircle(cx, cy, radius, lightConePaint)
        lightConePaint.shader = null
    }

    private fun getCabCurveOffset(meterPos: Float): Float =
        sin(meterPos * 0.0085f) * 0.085f + cos(meterPos * 0.0037f) * 0.045f

    private fun getCabTrackCenterX(meterPos: Float, worldPos: Float, t: Float, w: Int): Float {
        val delta = getCabCurveOffset(meterPos) - getCabCurveOffset(worldPos)
        return w * 0.50f + delta * (w * 1.45f) * (1f - t * 0.88f)
    }

    private fun getCabPerspectiveT(dz: Float): Float =
        max(0f, min(1f, 19.5f / max(1.0f, dz)))

    private fun getCabPerspectiveY(t: Float, horizonY: Float, h: Int): Float =
        horizonY + (h - horizonY) * t.toDouble().pow(0.86).toFloat()

    private fun getCabPassingCarWidth(t: Float, w: Int): Float =
        max(10f, (w * 0.292f) * t + 2.6f)

    private fun getCabPassingCarHeight(t: Float, w: Int, h: Int): Float {
        val cw = getCabPassingCarWidth(t, w)
        return max(12f, min(h * 0.74f * t, cw * 1.25f))
    }

    private fun getCabOheWireY(t: Float, horizonY: Float, w: Int, h: Int): Float {
        val roofY = getCabPerspectiveY(t, horizonY, h) - getCabPassingCarHeight(t, w, h)
        val wireClearance = max(4f * (1f - min(1f, t)), getCabPassingCarHeight(t, w, h) * 0.165f)
        return roofY - wireClearance
    }

    /**
     * Phase 2 Realistic First-Person 2.5D Indian Locomotive Driver's Cab View:
     * - Perspective curved rails, sleepers, OHE, signals, stations & rushing foliage
     * - Curved molded windshield + driver side windows + moving time-of-day sun glare
     * - Layered 3D dashboard with live Speedometer, BP Pressure Dial, Notch & Signal Repeater
     * - Throttle & Brake control stand with animated gloved hands tracking lever positions
     */
    private fun drawFirstPersonCabScene(
        canvas: Canvas,
        w: Int,
        h: Int,
        nightFactor: Float,
        phys: TrainPhysics,
        cfg: LevelConfig,
        track: WorldTrack,
        activeTrain: Train
    ) {
        if (cabDashPath.isEmpty) rebuildCabGeometry(w, h)
        drawSkyAndCelestial(canvas, w, h, nightFactor, phys, cfg)

        val worldPos = phys.getPositionMeters()
        val speedKmh = phys.getSpeedKmh()
        val speedFrac = min(1f, speedKmh / 160f)
        // Speed-linked cab suspension bounce & rail-joint thump rhythm so velocity is felt physically
        val vibY = if (speedKmh > 8f) {
            sin(dynamicCycleTime * (14f + speedFrac * 24f)) * (0.8f + speedFrac * 3.0f) +
                sin(worldPos * 0.48f) * (0.6f + speedFrac * 1.4f)
        } else 0f
        val vibX = if (speedKmh > 25f) {
            cos(dynamicCycleTime * (11f + speedFrac * 18f)) * (speedFrac * 1.8f)
        } else 0f
        val horizonY = h * 0.38f + vibY

        // Terrain & horizon ridge
        groundPaint.shader = cabGroundShader
        canvas.drawRect(0f, horizonY, w.toFloat(), h.toFloat(), groundPaint)
        groundPaint.shader = null

        val horizonCenterX = getCabTrackCenterX(worldPos + 350f, worldPos, 0f, w)
        val ridgeCol = blendColors(Color.parseColor("#6A8A9E"), Color.parseColor("#0D1C28"), nightFactor * 0.85f)
        drawSmoothRidge(
            canvas, 0f, w.toFloat(), horizonY + 2f,
            (horizonCenterX - w * 0.5f) * 0.8f + worldPos * 0.2f, h * 0.14f, 0.006f, ridgeCol, hillPaintFar
        )

        var insideTunnel = false
        var activeTunnel: SceneryStructure? = null
        for (s in track.structures) {
            if (s.type == SceneryStructure.Type.TUNNEL && worldPos >= s.startMeters && worldPos <= s.endMeters) {
                insideTunnel = true
                activeTunnel = s
                break
            }
        }

        for (s in track.structures) {
            if (s.type == SceneryStructure.Type.BRIDGE && s.endMeters > worldPos && s.startMeters < worldPos + 280f) {
                val dz1 = max(2f, s.startMeters - worldPos)
                val dz2 = min(280f, s.endMeters - worldPos)
                val y1 = getCabPerspectiveY(getCabPerspectiveT(dz1), horizonY, h)
                val y2 = getCabPerspectiveY(getCabPerspectiveT(dz2), horizonY, h)
                accentPaint.color = blendColors(Color.parseColor("#1B6E9C"), Color.parseColor("#082030"), nightFactor * 0.82f)
                canvas.drawRect(0f, min(y1, y2), w.toFloat(), max(y1, y2) + 40f, accentPaint)
            }
        }

        val ballastCol = blendColors(Color.parseColor("#4D5054"), Color.parseColor("#14171A"), nightFactor * 0.82f)
        val shoulderCol = blendColors(Color.parseColor("#6B5A48"), Color.parseColor("#1C1712"), nightFactor * 0.82f)
        val railWebCol = blendColors(Color.parseColor("#545E68"), Color.parseColor("#1B2126"), nightFactor * 0.72f)
        val railHeadCol = if (highContrast) Color.WHITE else blendColors(
            Color.parseColor("#DCE6F0"), Color.parseColor("#738494"), nightFactor * 0.60f
        )

        val sliceDists = floatArrayOf(340f, 220f, 150f, 105f, 72f, 48f, 32f, 22f, 15f, 10f, 6.5f, 4.0f, 2.2f, 1.2f)
        for (i in 0 until sliceDists.size - 1) {
            val dzFar = sliceDists[i]
            val dzNear = sliceDists[i + 1]
            val tFar = getCabPerspectiveT(dzFar)
            val tNear = getCabPerspectiveT(dzNear)
            val yFar = getCabPerspectiveY(tFar, horizonY, h)
            val yNear = getCabPerspectiveY(tNear, horizonY, h)
            val cxFar = getCabTrackCenterX(worldPos + dzFar, worldPos, tFar, w)
            val cxNear = getCabTrackCenterX(worldPos + dzNear, worldPos, tNear, w)

            val balHalfFar = w * 0.34f * tFar + 4f
            val balHalfNear = w * 0.34f * tNear + 4f

            // Parallel adjacent crossing-track gravel embankment & ballast bed on the left
            val adjShiftFar = w * 0.36f * tFar + 6f * tFar
            val adjShiftNear = w * 0.36f * tNear + 6f * tNear
            val adjCxFar = cxFar - adjShiftFar
            val adjCxNear = cxNear - adjShiftNear
            val adjBalHalfFar = w * 0.25f * tFar + 3f
            val adjBalHalfNear = w * 0.25f * tNear + 3f

            embankmentPath.reset()
            embankmentPath.moveTo(adjCxFar - adjBalHalfFar * 1.25f, yFar)
            embankmentPath.lineTo(adjCxFar + adjBalHalfFar * 1.25f, yFar)
            embankmentPath.lineTo(adjCxNear + adjBalHalfNear * 1.25f, yNear)
            embankmentPath.lineTo(adjCxNear - adjBalHalfNear * 1.25f, yNear)
            embankmentPath.close()
            groundPaint.color = shoulderCol
            canvas.drawPath(embankmentPath, groundPaint)

            embankmentPath.reset()
            embankmentPath.moveTo(adjCxFar - adjBalHalfFar, yFar)
            embankmentPath.lineTo(adjCxFar + adjBalHalfFar, yFar)
            embankmentPath.lineTo(adjCxNear + adjBalHalfNear, yNear)
            embankmentPath.lineTo(adjCxNear - adjBalHalfNear, yNear)
            embankmentPath.close()
            ballastPaint.color = ballastCol
            canvas.drawPath(embankmentPath, ballastPaint)

            embankmentPath.reset()
            embankmentPath.moveTo(cxFar - balHalfFar * 1.28f, yFar)
            embankmentPath.lineTo(cxFar + balHalfFar * 1.28f, yFar)
            embankmentPath.lineTo(cxNear + balHalfNear * 1.28f, yNear)
            embankmentPath.lineTo(cxNear - balHalfNear * 1.28f, yNear)
            embankmentPath.close()
            groundPaint.color = shoulderCol
            canvas.drawPath(embankmentPath, groundPaint)

            embankmentPath.reset()
            embankmentPath.moveTo(cxFar - balHalfFar, yFar)
            embankmentPath.lineTo(cxFar + balHalfFar, yFar)
            embankmentPath.lineTo(cxNear + balHalfNear, yNear)
            embankmentPath.lineTo(cxNear - balHalfNear, yNear)
            embankmentPath.close()
            ballastPaint.color = ballastCol
            canvas.drawPath(embankmentPath, ballastPaint)
        }

        val sleeperSpacing = 1.9f
        val startM = floor((worldPos / sleeperSpacing).toDouble()).toFloat() * sleeperSpacing
        sleeperPaint.color = blendColors(Color.parseColor("#73777C"), Color.parseColor("#1E2228"), nightFactor * 0.80f)
        val fastenerCol = blendColors(Color.parseColor("#2A2F35"), Color.parseColor("#0D0F12"), nightFactor * 0.78f)
        var m = startM + 1.5f
        while (m < worldPos + 210f) {
            val dz = m - worldPos
            if (dz > 1.2f) {
                val t = getCabPerspectiveT(dz)
                if (t >= 0.04f) {
                    val y = getCabPerspectiveY(t, horizonY, h)
                    val cx = getCabTrackCenterX(m, worldPos, t, w)
                    val adjCx = cx - (w * 0.36f * t + 6f * t)
                    val halfW = (w * 0.24f) * t + 3f
                    val adjHalfW = (w * 0.20f) * t + 2f
                    val thick = max(1.5f, 10f * t)
                    // Parallel left crossing-track concrete sleepers
                    canvas.drawRect(adjCx - adjHalfW, y - thick * 0.45f, adjCx + adjHalfW, y + thick * 0.45f, sleeperPaint)
                    // Main player track concrete sleepers & pandrol fasteners
                    canvas.drawRect(cx - halfW, y - thick * 0.5f, cx + halfW, y + thick * 0.5f, sleeperPaint)
                    if (t > 0.22f) {
                        val rHalf = (w * 0.165f) * t + 1.5f
                        darkPaint.color = fastenerCol
                        canvas.drawRect(cx - rHalf - 4f * t, y - thick * 0.6f, cx - rHalf + 4f * t, y + thick * 0.6f, darkPaint)
                        canvas.drawRect(cx + rHalf - 4f * t, y - thick * 0.6f, cx + rHalf + 4f * t, y + thick * 0.6f, darkPaint)
                    }
                }
            }
            m += sleeperSpacing
        }

        for (i in 0 until sliceDists.size - 1) {
            val dzFar = sliceDists[i]
            val dzNear = sliceDists[i + 1]
            val tFar = getCabPerspectiveT(dzFar)
            val tNear = getCabPerspectiveT(dzNear)
            val yFar = getCabPerspectiveY(tFar, horizonY, h)
            val yNear = getCabPerspectiveY(tNear, horizonY, h)
            val cxFar = getCabTrackCenterX(worldPos + dzFar, worldPos, tFar, w)
            val cxNear = getCabTrackCenterX(worldPos + dzNear, worldPos, tNear, w)
            val rFar = w * 0.165f * tFar + 1.5f
            val rNear = w * 0.165f * tNear + 1.5f

            val strokeW = max(2f, 9f * ((tFar + tNear) * 0.5f))
            railPaint.color = railWebCol
            railPaint.strokeWidth = strokeW + 2.5f
            canvas.drawLine(cxFar - rFar, yFar + 1f, cxNear - rNear, yNear + 1f, railPaint)
            canvas.drawLine(cxFar + rFar, yFar + 1f, cxNear + rNear, yNear + 1f, railPaint)

            railPaint.color = railHeadCol
            railPaint.strokeWidth = max(1.2f, strokeW * 0.55f)
            canvas.drawLine(cxFar - rFar, yFar - 0.5f, cxNear - rNear, yNear - 0.5f, railPaint)
            canvas.drawLine(cxFar + rFar, yFar - 0.5f, cxNear + rNear, yNear - 0.5f, railPaint)

            // Adjacent parallel Up/Down track on the left aligned clearly through cab windshield
            val adjShiftFar = w * 0.36f * tFar + 6f * tFar
            val adjShiftNear = w * 0.36f * tNear + 6f * tNear
            val adjCxFar = cxFar - adjShiftFar
            val adjCxNear = cxNear - adjShiftNear
            val adjRFar = rFar * 0.85f
            val adjRNear = rNear * 0.85f
            railPaint.color = railWebCol
            railPaint.strokeWidth = max(1.4f, strokeW * 0.72f)
            canvas.drawLine(adjCxFar - adjRFar, yFar + 1f, adjCxNear - adjRNear, yNear + 1f, railPaint)
            canvas.drawLine(adjCxFar + adjRFar, yFar + 1f, adjCxNear + adjRNear, yNear + 1f, railPaint)
            railPaint.color = railHeadCol
            railPaint.strokeWidth = max(1f, strokeW * 0.42f)
            canvas.drawLine(adjCxFar - adjRFar, yFar - 0.5f, adjCxNear - adjRNear, yNear - 0.5f, railPaint)
            canvas.drawLine(adjCxFar + adjRFar, yFar - 0.5f, adjCxNear + adjRNear, yNear - 0.5f, railPaint)
        }

        for (s in track.structures) {
            if (s.type == SceneryStructure.Type.CROSSING) {
                val dz = s.startMeters - worldPos
                if (dz in 1.5f..280f) {
                    val t = getCabPerspectiveT(dz)
                    val y = getCabPerspectiveY(t, horizonY, h)
                    val cx = getCabTrackCenterX(s.startMeters, worldPos, t, w)
                    val roadHalfW = max(w * 0.92f * t, w * 0.48f)
                    val roadH = max(6f, 22f * t)

                    // Full-width Asphalt Road Crossing + Yellow Edge Curbs + Concrete Rail Apron + White Dashes
                    darkPaint.color = blendColors(Color.parseColor("#2A3036"), Color.parseColor("#0D1014"), nightFactor * 0.78f)
                    canvas.drawRect(cx - roadHalfW, y - roadH * 0.48f, cx + roadHalfW, y + roadH * 0.56f, darkPaint)
                    accentPaint.color = blendColors(Color.parseColor("#6B7785"), Color.parseColor("#252D35"), nightFactor * 0.75f)
                    canvas.drawRect(cx - w * 0.62f * t, y - roadH * 0.34f, cx + w * 0.24f * t, y + roadH * 0.36f, accentPaint)
                    boardPaint.color = blendColors(Color.parseColor("#E6ECF2"), Color.parseColor("#546270"), nightFactor * 0.70f)
                    canvas.drawRect(cx - roadHalfW * 0.85f, y - 1.6f * t, cx - w * 0.25f * t, y + 1.6f * t, boardPaint)
                    canvas.drawRect(cx + w * 0.25f * t, y - 1.6f * t, cx + roadHalfW * 0.85f, y + 1.6f * t, boardPaint)

                    // Gatekeeper "PHATAK" Cabin on Right Embankment
                    val cabinX = cx + w * 0.46f * t
                    accentPaint.color = blendColors(Color.parseColor("#E2CFA8"), Color.parseColor("#2E281F"), nightFactor * 0.78f)
                    canvas.drawRect(cabinX, y - 54f * t, cabinX + 46f * t, y, accentPaint)
                    signalPaint.color = blendColors(Color.parseColor("#B84A39"), Color.parseColor("#3B1812"), nightFactor * 0.74f)
                    canvas.drawRect(cabinX - 4f * t, y - 62f * t, cabinX + 50f * t, y - 52f * t, signalPaint)
                    windowPaint.color = if (nightFactor > 0.3f) Color.parseColor("#FFE082") else Color.parseColor("#7AB8DF")
                    canvas.drawRect(cabinX + 8f * t, y - 42f * t, cabinX + 26f * t, y - 24f * t, windowPaint)

                    // Left & Right Gate Signal Posts + Crossbuck "X" Sign
                    val gateXLeft = cx - w * 0.34f * t
                    val gateXRight = cx + w * 0.34f * t
                    darkPaint.color = Color.parseColor("#202830")
                    canvas.drawRect(gateXLeft - 4f * t, y - 52f * t, gateXLeft + 4f * t, y, darkPaint)
                    canvas.drawRect(gateXRight - 4f * t, y - 52f * t, gateXRight + 4f * t, y, darkPaint)
                    boardPaint.color = Color.parseColor("#FFD166")
                    boardPaint.strokeWidth = max(1.5f, 3.6f * t)
                    canvas.drawLine(gateXLeft - 10f * t, y - 46f * t, gateXLeft + 10f * t, y - 34f * t, boardPaint)
                    canvas.drawLine(gateXLeft - 10f * t, y - 34f * t, gateXLeft + 10f * t, y - 46f * t, boardPaint)
                    canvas.drawLine(gateXRight - 10f * t, y - 46f * t, gateXRight + 10f * t, y - 34f * t, boardPaint)
                    canvas.drawLine(gateXRight - 10f * t, y - 34f * t, gateXRight + 10f * t, y - 46f * t, boardPaint)

                    // Yellow & Red Striped Boom Arms lowered across road approaches
                    signalPaint.color = Color.parseColor("#FFD166")
                    signalPaint.strokeWidth = max(2.2f, 6.5f * t)
                    canvas.drawLine(gateXLeft, y - 28f * t, cx - w * 0.03f * t, y - 28f * t, signalPaint)
                    canvas.drawLine(gateXRight, y - 28f * t, cx + w * 0.03f * t, y - 28f * t, signalPaint)
                    signalPaint.color = Color.parseColor("#E53935")
                    signalPaint.strokeWidth = max(1.6f, 4.5f * t)
                    canvas.drawLine(gateXLeft + 11f * t, y - 28f * t, cx - w * 0.14f * t, y - 28f * t, signalPaint)
                    canvas.drawLine(gateXRight - 11f * t, y - 28f * t, cx + w * 0.14f * t, y - 28f * t, signalPaint)

                    // Twin Alternating Flashing Red Warning Beacons
                    val blinkOn = ((signalBlinkTimer * 5.2f).toInt() and 1) == 0
                    val lampX = if (blinkOn) gateXLeft else gateXRight
                    val lampY = y - 56f * t
                    drawRadialGlow(canvas, sigRedGlowShader, lampX, lampY, max(8f, 24f * t))
                    signalPaint.color = Color.parseColor("#FF3B3B")
                    canvas.drawCircle(lampX, lampY, max(2.2f, 6.5f * t), signalPaint)

                    // Waiting Indian Vehicles on BOTH sides of closed gates
                    if (t > 0.11f) {
                        // Left: Saffron Car + Black/Yellow Auto-Rickshaw
                        val carLX = gateXLeft - 48f * t
                        accentPaint.color = blendColors(Color.parseColor("#F59E0B"), Color.parseColor("#543A08"), nightFactor * 0.72f)
                        tempRect.set(carLX - 26f * t, y - 26f * t, carLX + 14f * t, y - 3f * t)
                        canvas.drawRoundRect(tempRect, 4f * t, 4f * t, accentPaint)
                        windowPaint.color = Color.parseColor("#9AD4F5")
                        canvas.drawRect(carLX - 18f * t, y - 23f * t, carLX + 4f * t, y - 13f * t, windowPaint)

                        val autoX = carLX - 44f * t
                        darkPaint.color = blendColors(Color.parseColor("#1B222A"), Color.parseColor("#0A0D10"), nightFactor * 0.70f)
                        tempRect.set(autoX - 18f * t, y - 23f * t, autoX + 10f * t, y - 3f * t)
                        canvas.drawRoundRect(tempRect, 3f * t, 3f * t, darkPaint)
                        signalPaint.color = blendColors(Color.parseColor("#FACC15"), Color.parseColor("#6B5808"), nightFactor * 0.70f)
                        canvas.drawRect(autoX - 16f * t, y - 12f * t, autoX + 8f * t, y - 5f * t, signalPaint)

                        // Right: Blue/Orange Indian Cargo Truck
                        val truckX = gateXRight + 18f * t
                        accentPaint.color = blendColors(Color.parseColor("#2563EB"), Color.parseColor("#102960"), nightFactor * 0.72f)
                        tempRect.set(truckX - 12f * t, y - 34f * t, truckX + 34f * t, y - 3f * t)
                        canvas.drawRoundRect(tempRect, 4f * t, 4f * t, accentPaint)
                        windowPaint.color = Color.parseColor("#BFDBFE")
                        canvas.drawRect(truckX - 8f * t, y - 28f * t, truckX + 8f * t, y - 16f * t, windowPaint)

                        if (nightFactor > 0.30f) {
                            boardPaint.color = Color.parseColor("#FFF8B0")
                            canvas.drawCircle(carLX + 13f * t, y - 11f * t, max(1.6f, 4f * t), boardPaint)
                            canvas.drawCircle(truckX - 11f * t, y - 12f * t, max(1.8f, 4.5f * t), boardPaint)
                        }
                    }
                }
            }
        }

        // Rail Turnout / Track Crossover Switches before Stations
        for (st in track.stations) {
            val swDz = (st.startMeters - 55f) - worldPos
            if (swDz in 2f..240f) {
                val tN = getCabPerspectiveT(swDz)
                val tF = getCabPerspectiveT(swDz + 38f)
                val yN = getCabPerspectiveY(tN, horizonY, h)
                val yF = getCabPerspectiveY(tF, horizonY, h)
                val cxN = getCabTrackCenterX(worldPos + swDz, worldPos, tN, w)
                val cxF = getCabTrackCenterX(worldPos + swDz + 38f, worldPos, tF, w)
                val adjF = cxF - (w * 0.36f * tF + 6f * tF)
                railPaint.color = railHeadCol
                railPaint.strokeWidth = max(1.2f, 4.5f * tN)
                canvas.drawLine(cxN - w * 0.165f * tN, yN, adjF - w * 0.08f * tF, yF, railPaint)
                canvas.drawLine(cxN + w * 0.165f * tN, yN, adjF + w * 0.08f * tF, yF, railPaint)
            }
        }

        val treeStep = 20f
        val tStart = floor((worldPos / treeStep).toDouble()).toFloat() * treeStep
        val minDim = min(w, h).toFloat()
        val foliageDark = blendColors(Color.parseColor("#244A27"), Color.parseColor("#0A1A0C"), nightFactor * 0.82f)
        val foliageLit = blendColors(
            if (cfg.theme == SceneryTheme.DESERT) Color.parseColor("#8A9B4B") else Color.parseColor("#4D7E42"),
            Color.parseColor("#132815"), nightFactor * 0.82f
        )
        val trunkCol = blendColors(Color.parseColor("#4E3524"), Color.parseColor("#18100A"), nightFactor * 0.75f)

        var tm = tStart + treeStep * 14f
        while (tm > worldPos + 1.5f) {
            val dz = tm - worldPos
            val blockedByStructure = track.structures.any {
                (it.type == SceneryStructure.Type.TUNNEL && tm in (it.startMeters - 16f)..(it.endMeters + 16f)) ||
                    (it.type == SceneryStructure.Type.CROSSING && abs(tm - it.startMeters) < 26f)
            }
            val nearStation = track.stations.any { tm >= it.startMeters - 24f && tm <= it.stopTargetMeters + 90f }
            if (!blockedByStructure && !nearStation && dz in 1.5f..310f) {
                val t = getCabPerspectiveT(dz)
                val yBase = getCabPerspectiveY(t, horizonY, h)
                val cx = getCabTrackCenterX(tm, worldPos, t, w)

                val sideSeed = abs((tm / treeStep).roundToInt())
                val treeH = (minDim * 0.23f + (sideSeed % 3) * (minDim * 0.045f)) * t
                val treeR = (minDim * 0.075f + (sideSeed % 2) * (minDim * 0.025f)) * t

                // Keep left embankment trees well clear to the left of the second track rails and OHE masts
                val leftLateralDist = (w * 0.74f) * t + 58f * t + (sideSeed % 3) * (42f * t)
                val lx = cx - leftLateralDist
                darkPaint.color = trunkCol
                canvas.drawRect(lx - 4f * t, yBase - treeH * 0.55f, lx + 4f * t, yBase, darkPaint)
                accentPaint.color = foliageDark
                canvas.drawCircle(lx, yBase - treeH * 0.72f, treeR, accentPaint)
                accentPaint.color = foliageLit
                canvas.drawCircle(lx - treeR * 0.25f, yBase - treeH * 0.82f, treeR * 0.78f, accentPaint)

                // Keep right embankment trees cleanly outside the main track & right OHE masts
                val rightLateralDist = (w * 0.56f) * t + 44f * t + ((sideSeed + 1) % 3) * (38f * t)
                val rx = cx + rightLateralDist
                darkPaint.color = trunkCol
                canvas.drawRect(rx - 4f * t, yBase - treeH * 0.5f, rx + 4f * t, yBase, darkPaint)
                accentPaint.color = foliageDark
                canvas.drawCircle(rx, yBase - treeH * 0.68f, treeR * 0.92f, accentPaint)
                accentPaint.color = foliageLit
                canvas.drawCircle(rx + treeR * 0.2f, yBase - treeH * 0.78f, treeR * 0.72f, accentPaint)
            }
            tm -= treeStep
        }

        for (s in track.structures) {
            if (s.type == SceneryStructure.Type.BRIDGE && s.endMeters > worldPos && s.startMeters < worldPos + 280f) {
                val bStart = max(worldPos + 2f, s.startMeters)
                var bm = min(s.endMeters, worldPos + 260f)
                while (bm >= bStart) {
                    val dz = bm - worldPos
                    val t = getCabPerspectiveT(dz)
                    val yBase = getCabPerspectiveY(t, horizonY, h)
                    val cx = getCabTrackCenterX(bm, worldPos, t, w)
                    val trussHalf = (w * 0.28f) * t + 12f * t
                    val trussH = (h * 0.44f) * t
                    darkPaint.color = blendColors(Color.parseColor("#3B4754"), Color.parseColor("#12171D"), nightFactor * 0.75f)
                    darkPaint.strokeWidth = max(2f, 9f * t)
                    canvas.drawLine(cx - trussHalf, yBase, cx - trussHalf, yBase - trussH, darkPaint)
                    canvas.drawLine(cx + trussHalf, yBase, cx + trussHalf, yBase - trussH, darkPaint)
                    canvas.drawLine(cx - trussHalf, yBase - trussH, cx + trussHalf, yBase - trussH, darkPaint)
                    bm -= 22f
                }
            }
        }

        // Twin-Track Electrified Overhead Catenary (Curve-Following Contact Wire + Messenger Wire + Portal Masts)
        mastPaint.color = blendColors(Color.parseColor("#546778"), Color.parseColor("#18232D"), nightFactor * 0.7f)
        wirePaint.color = blendColors(Color.parseColor("#9DB0C2"), Color.parseColor("#3B4D5E"), nightFactor * 0.62f)
        val wireDists = floatArrayOf(340f, 220f, 140f, 82f, 44f, 23f, 12f, 5f)
        for (wi in 0 until wireDists.size - 1) {
            val wDzF = wireDists[wi]
            val wDzN = wireDists[wi + 1]
            val wtF = if (wDzF >= 19.5f) 19.5f / wDzF else (1.0f + (19.5f - wDzF) * 0.052f)
            val wtN = if (wDzN >= 19.5f) 19.5f / wDzN else (1.0f + (19.5f - wDzN) * 0.052f)
            val wCxF = getCabTrackCenterX(worldPos + wDzF, worldPos, min(1f, wtF), w)
            val wCxN = getCabTrackCenterX(worldPos + wDzN, worldPos, min(1f, wtN), w)
            val wAdjF = wCxF - (w * 0.36f * wtF + 6f * wtF)
            val wAdjN = wCxN - (w * 0.36f * wtN + 6f * wtN)
            val wyF = getCabOheWireY(wtF, horizonY, w, h)
            val wyN = getCabOheWireY(wtN, horizonY, w, h)
            val msgGapF = max(2.5f, getCabPassingCarHeight(wtF, w, h) * 0.085f + 4f * (1f - min(1f, wtF)))
            val msgGapN = max(2.5f, getCabPassingCarHeight(wtN, w, h) * 0.085f + 4f * (1f - min(1f, wtN)))
            val myF = wyF - msgGapF
            val myN = wyN - msgGapN

            wirePaint.strokeWidth = max(1.4f, min(3.2f, 2.2f * wtN))
            canvas.drawLine(wCxF, wyF, wCxN, wyN, wirePaint)
            canvas.drawLine(wAdjF, wyF, wAdjN, wyN, wirePaint)
            wirePaint.strokeWidth = max(1f, min(2.2f, 1.4f * wtN))
            canvas.drawLine(wCxF, myF, wCxN, myN, wirePaint)
            canvas.drawLine(wAdjF, myF, wAdjN, myN, wirePaint)
        }

        val oheSpanM = 30f
        val oheStartM = floor((worldPos / oheSpanM).toDouble()).toFloat() * oheSpanM
        var oheM = oheStartM + oheSpanM * 9f
        while (oheM > worldPos + 2f) {
            val dz = oheM - worldPos
            val inTun = track.structures.any {
                it.type == SceneryStructure.Type.TUNNEL && oheM in (it.startMeters - 8f)..(it.endMeters + 8f)
            }
            if (!inTun && dz in 2f..280f) {
                val t = if (dz >= 19.5f) 19.5f / dz else (1.0f + (19.5f - dz) * 0.052f)
                val tCurve = min(1f, t)
                val yBase = getCabPerspectiveY(t, horizonY, h)
                val cx = getCabTrackCenterX(oheM, worldPos, tCurve, w)
                val adjCxM = cx - (w * 0.36f * t + 6f * t)
                val mastX = cx + (w * 0.28f) * t + 12f * t
                val leftMastX = adjCxM - (w * 0.24f) * t - 10f * t
                val wireYAtT = getCabOheWireY(t, horizonY, w, h)
                val msgYAtT = wireYAtT - max(2.5f, getCabPassingCarHeight(t, w, h) * 0.085f + 4f * (1f - tCurve))
                val boomY = msgYAtT - max(2f, 7f * t)

                // Twin-track steel H-masts OUTSIDE both tracks (zero obstruction of oncoming trains)
                mastPaint.strokeWidth = max(1.6f, min(14f, 7.2f * t))
                canvas.drawLine(mastX, yBase, mastX, boomY - 4f * t, mastPaint)
                canvas.drawLine(leftMastX, yBase, leftMastX, boomY - 4f * t, mastPaint)

                // Overhead OHE portal girder + diagonal stay wire + ceramic insulators
                mastPaint.strokeWidth = max(1.2f, min(10f, 4.8f * t))
                canvas.drawLine(leftMastX, boomY, mastX, boomY, mastPaint)
                mastPaint.strokeWidth = max(1f, min(5f, 2.2f * t))
                canvas.drawLine(cx, boomY, cx, wireYAtT, mastPaint)
                canvas.drawLine(adjCxM, boomY, adjCxM, wireYAtT, mastPaint)
                if (t > 0.14f) {
                    canvas.drawLine(cx, msgYAtT, cx, wireYAtT, wirePaint)
                    canvas.drawLine(adjCxM, msgYAtT, adjCxM, wireYAtT, wirePaint)
                    boardPaint.color = blendColors(Color.parseColor("#CBD5E1"), Color.parseColor("#475569"), nightFactor * 0.65f)
                    canvas.drawCircle(cx, boomY + 3f * t, max(1.4f, min(5f, 3.2f * t)), boardPaint)
                    canvas.drawCircle(adjCxM, boomY + 3f * t, max(1.4f, min(5f, 3.2f * t)), boardPaint)
                }
            }
            oheM -= oheSpanM
        }

        for (st in track.stations) {
            if (st.stopTargetMeters + 85f < worldPos || st.startMeters > worldPos + 340f) continue
            val dzNear = max(1.6f, st.startMeters - worldPos)
            val dzFar = min(340f, st.stopTargetMeters + 75f - worldPos)
            if (dzFar > dzNear) {
                val tN = getCabPerspectiveT(dzNear)
                val tF = getCabPerspectiveT(dzFar)
                val yN = getCabPerspectiveY(tN, horizonY, h)
                val yF = getCabPerspectiveY(tF, horizonY, h)
                val cxN = getCabTrackCenterX(worldPos + dzNear, worldPos, tN, w)
                val cxF = getCabTrackCenterX(worldPos + dzFar, worldPos, tF, w)

                // Adjacent Parallel Station Track & Left-Side Island Platform Edge
                val adjNearX = cxN - w * 0.44f * tN
                val adjFarX = cxF - w * 0.44f * tF
                railPaint.color = railWebCol
                railPaint.strokeWidth = max(1.6f, 5.5f * tN)
                canvas.drawLine(adjFarX - w * 0.08f * tF, yF, adjNearX - w * 0.08f * tN, yN, railPaint)
                canvas.drawLine(adjFarX + w * 0.08f * tF, yF, adjNearX + w * 0.08f * tN, yN, railPaint)

                val leftEdgeNearX = cxN - w * 0.62f * tN
                val leftEdgeFarX = cxF - w * 0.62f * tF
                val leftOutNearX = min(-40f, cxN - w * 0.96f * tN)
                val leftOutFarX = cxF - w * 0.92f * tF
                val platHNear = 36f * tN
                val platHFar = 36f * tF

                embankmentPath.reset()
                embankmentPath.moveTo(leftOutFarX, yF - platHFar)
                embankmentPath.lineTo(leftEdgeFarX, yF - platHFar)
                embankmentPath.lineTo(leftEdgeNearX, yN - platHNear)
                embankmentPath.lineTo(leftOutNearX, yN - platHNear)
                embankmentPath.close()
                boardPaint.color = blendColors(Color.parseColor("#9DA7B2"), Color.parseColor("#242D35"), nightFactor * 0.72f)
                canvas.drawPath(embankmentPath, boardPaint)

                // Main Right-Side Raised 3D Concrete Platform Deck (sweeps past right frame cleanly)
                val edgeNearX = cxN + w * 0.205f * tN
                val edgeFarX = cxF + w * 0.205f * tF
                val outerNearX = max(w + 60f, cxN + w * 0.85f * tN)
                val outerFarX = cxF + w * 0.76f * tF

                embankmentPath.reset()
                embankmentPath.moveTo(edgeFarX, yF - platHFar)
                embankmentPath.lineTo(outerFarX, yF - platHFar)
                embankmentPath.lineTo(outerNearX, yN - platHNear)
                embankmentPath.lineTo(edgeNearX, yN - platHNear)
                embankmentPath.close()
                boardPaint.color = blendColors(Color.parseColor("#B5BCC4"), Color.parseColor("#2E3740"), nightFactor * 0.72f)
                canvas.drawPath(embankmentPath, boardPaint)

                // Vertical Trackside Platform Coping Riser Wall (brick/concrete apron)
                embankmentPath.reset()
                embankmentPath.moveTo(edgeFarX, yF - platHFar)
                embankmentPath.lineTo(edgeNearX, yN - platHNear)
                embankmentPath.lineTo(edgeNearX, yN)
                embankmentPath.lineTo(edgeFarX, yF)
                embankmentPath.close()
                darkPaint.color = blendColors(Color.parseColor("#545C64"), Color.parseColor("#181C21"), nightFactor * 0.75f)
                canvas.drawPath(embankmentPath, darkPaint)

                // Tactile Yellow Platform Edge Coping Strip
                accentPaint.color = blendColors(Color.parseColor("#FFC107"), Color.parseColor("#8A6D14"), nightFactor * 0.50f)
                accentPaint.strokeWidth = max(2f, 6.5f * tN)
                canvas.drawLine(edgeFarX, yF - platHFar, edgeNearX, yN - platHNear, accentPaint)

                // Overhead Foot Overbridge (FOB) Gantry spanning tracks mid-station
                val fobM = st.startMeters + 95f
                val fobDz = fobM - worldPos
                if (fobDz in 4f..310f) {
                    val ft = getCabPerspectiveT(fobDz)
                    val fy = getCabPerspectiveY(ft, horizonY, h)
                    val fcx = getCabTrackCenterX(fobM, worldPos, ft, w)
                    val fSpanL = fcx - w * 0.55f * ft
                    val fSpanR = fcx + w * 0.45f * ft
                    val fDeckY = fy - 195f * ft
                    darkPaint.color = blendColors(Color.parseColor("#35485C"), Color.parseColor("#111A22"), nightFactor * 0.72f)
                    canvas.drawRect(fSpanL - 6f * ft, fDeckY, fSpanL + 6f * ft, fy, darkPaint)
                    canvas.drawRect(fSpanR - 6f * ft, fDeckY, fSpanR + 6f * ft, fy, darkPaint)
                    boardPaint.color = blendColors(Color.parseColor("#5B728A"), Color.parseColor("#1E2C3A"), nightFactor * 0.72f)
                    canvas.drawRect(fSpanL, fDeckY, fSpanR, fDeckY + 26f * ft, boardPaint)
                    accentPaint.color = blendColors(Color.parseColor("#FF9F1C"), Color.parseColor("#7A4D0E"), nightFactor * 0.65f)
                    canvas.drawRect(fSpanL, fDeckY + 22f * ft, fSpanR, fDeckY + 27f * ft, accentPaint)
                }

                // Station Building Facade & Corrugated Platform Canopy Roof (mid platform zone)
                val shedStartM = max(worldPos + 2f, st.startMeters + 25f)
                val shedEndM = min(worldPos + 320f, st.stopTargetMeters + 35f)
                if (shedEndM > shedStartM) {
                    val shTN = getCabPerspectiveT(shedStartM - worldPos)
                    val shTF = getCabPerspectiveT(shedEndM - worldPos)
                    val shYN = getCabPerspectiveY(shTN, horizonY, h) - 36f * shTN
                    val shYF = getCabPerspectiveY(shTF, horizonY, h) - 36f * shTF
                    val shCxN = getCabTrackCenterX(shedStartM, worldPos, shTN, w)
                    val shCxF = getCabTrackCenterX(shedEndM, worldPos, shTF, w)

                    val roofHN = 148f * shTN
                    val roofHF = 148f * shTF
                    val rInN = shCxN + w * 0.21f * shTN
                    val rInF = shCxF + w * 0.21f * shTF
                    val rOutN = max(w + 40f, shCxN + w * 0.68f * shTN)
                    val rOutF = shCxF + w * 0.66f * shTF

                    // Warm Cream/Terracotta Indian Station Building Wall behind platform
                    embankmentPath.reset()
                    embankmentPath.moveTo(shCxF + w * 0.45f * shTF, shYF)
                    embankmentPath.lineTo(shCxF + w * 0.45f * shTF, shYF - roofHF * 0.85f)
                    embankmentPath.lineTo(shCxN + w * 0.45f * shTN, shYN - roofHN * 0.85f)
                    embankmentPath.lineTo(shCxN + w * 0.45f * shTN, shYN)
                    embankmentPath.close()
                    accentPaint.color = blendColors(Color.parseColor("#D8C5A0"), Color.parseColor("#2A251D"), nightFactor * 0.78f)
                    canvas.drawPath(embankmentPath, accentPaint)

                    // Corrugated Steel Blue Platform Canopy Roof
                    embankmentPath.reset()
                    embankmentPath.moveTo(rInF, shYF - roofHF)
                    embankmentPath.lineTo(rOutF, shYF - roofHF * 1.12f)
                    embankmentPath.lineTo(rOutN, shYN - roofHN * 1.12f)
                    embankmentPath.lineTo(rInN, shYN - roofHN)
                    embankmentPath.close()
                    hillPaintNear.color = blendColors(Color.parseColor("#1D4E78"), Color.parseColor("#0B1C2B"), nightFactor * 0.70f)
                    canvas.drawPath(embankmentPath, hillPaintNear)

                    // Steel Canopy Pillars & Under-Canopy Hanging Lamps every 28m
                    var pm = shedStartM
                    while (pm <= shedEndM) {
                        val pt = getCabPerspectiveT(pm - worldPos)
                        val py = getCabPerspectiveY(pt, horizonY, h) - 36f * pt
                        val pcx = getCabTrackCenterX(pm, worldPos, pt, w)
                        val px = pcx + w * 0.34f * pt
                        val pH = 152f * pt
                        darkPaint.color = blendColors(Color.parseColor("#314252"), Color.parseColor("#111920"), nightFactor * 0.72f)
                        canvas.drawRect(px - 4.5f * pt, py - pH, px + 4.5f * pt, py, darkPaint)

                        // Warm glowing platform lamp mounted below canopy
                        val lampX = pcx + w * 0.25f * pt
                        val lampY = py - pH * 0.86f
                        if (nightFactor > 0.2f || realLifeVisuals) {
                            drawRadialGlow(canvas, lampGlowShader, lampX, lampY, max(6f, 26f * pt))
                        }
                        boardPaint.color = Color.parseColor("#FFF4B8")
                        canvas.drawCircle(lampX, lampY, max(1.8f, 5.5f * pt), boardPaint)
                        pm += 28f
                    }
                }
            }

            // Indian Railways Yellow Station Name Board & Red/Yellow Stop Target Marker
            val dzBoard = st.stopTargetMeters - worldPos
            if (dzBoard in -10f..340f) {
                val effDz = max(24f, dzBoard)
                val t = getCabPerspectiveT(effDz)
                val yBase = getCabPerspectiveY(t, horizonY, h) - 36f * t
                val cx = getCabTrackCenterX(worldPos + effDz, worldPos, t, w)
                val platX = min(w * 0.65f, cx + (w * 0.22f) * t + 8f * t)

                // Twin vertical steel posts
                darkPaint.color = Color.parseColor("#1A232B")
                canvas.drawRect(platX + 14f * t, yBase - 148f * t, platX + 21f * t, yBase, darkPaint)
                canvas.drawRect(platX + 148f * t, yBase - 148f * t, platX + 155f * t, yBase, darkPaint)

                // Enameled Yellow Station Name Board with Dark Border
                boardPaint.color = Color.parseColor("#F5C400")
                tempRect.set(platX, yBase - 146f * t, platX + 170f * t, yBase - 90f * t)
                canvas.drawRoundRect(tempRect, 4f, 4f, boardPaint)
                cabStrokePaint.strokeWidth = max(1f, 2.5f * t)
                cabStrokePaint.color = Color.parseColor("#14181D")
                canvas.drawRoundRect(tempRect, 4f, 4f, cabStrokePaint)
                if (t > 0.20f) {
                    textPaint.color = Color.BLACK
                    textPaint.textAlign = Paint.Align.CENTER
                    textPaint.textSize = max(9.5f, 20f * t)
                    textPaint.isFakeBoldText = true
                    canvas.drawText(st.name.uppercase(Locale.US), tempRect.centerX(), tempRect.centerY() + 6f * t, textPaint)
                }

                // Trackside Stopping Board ('STOP') right at target marker
                if (dzBoard >= -4f) {
                    val stopT = getCabPerspectiveT(max(12f, dzBoard))
                    val stopY = getCabPerspectiveY(stopT, horizonY, h) - 36f * stopT
                    val stopX = cx + w * 0.195f * stopT
                    darkPaint.color = Color.parseColor("#C62828")
                    tempRect.set(stopX - 11f * stopT, stopY - 56f * stopT, stopX + 11f * stopT, stopY - 22f * stopT)
                    canvas.drawRoundRect(tempRect, 3f, 3f, darkPaint)
                    if (stopT > 0.25f) {
                        textPaint.color = Color.WHITE
                        textPaint.textSize = max(7.5f, 12f * stopT)
                        canvas.drawText("S", tempRect.centerX(), tempRect.centerY() + 4f * stopT, textPaint)
                    }
                }
            }
        }

        for (zone in track.speedZones) {
            val dz = zone.startMeters - worldPos
            if (dz in 2f..320f) {
                val t = getCabPerspectiveT(dz)
                val yBase = getCabPerspectiveY(t, horizonY, h)
                val cx = getCabTrackCenterX(zone.startMeters, worldPos, t, w)
                val bx = cx - (w * 0.26f) * t - 10f * t
                darkPaint.color = Color.parseColor("#9BAAB8")
                canvas.drawRect(bx - 2f * t, yBase - 95f * t, bx + 2f * t, yBase, darkPaint)
                boardPaint.color = Color.parseColor("#FFD166")
                canvas.drawCircle(bx, yBase - 105f * t, max(4f, 20f * t), boardPaint)
                if (t > 0.28f) {
                    textPaint.color = Color.BLACK
                    textPaint.textAlign = Paint.Align.CENTER
                    textPaint.textSize = max(9f, 17f * t)
                    canvas.drawText(zone.limitKmh.toString(), bx, yBase - 100f * t, textPaint)
                }
            }
        }

        for (sig in track.signals) {
            val dz = sig.positionMeters - worldPos
            if (dz in 2f..400f) {
                val t = getCabPerspectiveT(dz)
                val yBase = getCabPerspectiveY(t, horizonY, h)
                val cx = getCabTrackCenterX(sig.positionMeters, worldPos, t, w)
                val sx = cx + (w * 0.26f) * t + 12f * t
                val postH = (h * 0.38f) * t
                darkPaint.color = Color.parseColor("#2A323A")
                canvas.drawRect(sx - 3.5f * t, yBase - postH, sx + 3.5f * t, yBase, darkPaint)
                tempRect.set(sx - 11f * t, yBase - postH - 22f * t, sx + 11f * t, yBase - postH + 28f * t)
                darkPaint.color = Color.parseColor("#11171D")
                canvas.drawRoundRect(tempRect, 4f, 4f, darkPaint)

                val sigCol = when (sig.aspect) {
                    SignalAspect.RED -> Color.parseColor("#FF3B3B")
                    SignalAspect.GREEN -> Color.parseColor("#2EE68A")
                    else -> Color.parseColor("#FF9F1C")
                }
                signalPaint.color = sigCol
                canvas.drawCircle(sx, yBase - postH + 4f * t, max(3f, 10f * t), signalPaint)
                val sg = when (sig.aspect) {
                    SignalAspect.RED -> sigRedGlowShader
                    SignalAspect.GREEN -> sigGreenGlowShader
                    else -> sigAmberGlowShader
                }
                drawRadialGlow(canvas, sg, sx, yBase - postH + 4f * t, max(8f, 28f * t))
            }
        }

        for (s in track.structures) {
            if (s.type == SceneryStructure.Type.TUNNEL) {
                if (insideTunnel && s === activeTunnel) {
                    val exitDz = max(2f, s.endMeters - worldPos)
                    val tExit = getCabPerspectiveT(min(360f, exitDz)).coerceAtLeast(0.028f)
                    val yExit = getCabPerspectiveY(tExit, horizonY, h)
                    val cxExit = getCabTrackCenterX(s.endMeters, worldPos, tExit, w)
                    val boreHalfW = max(18f, (w * 0.34f) * tExit)
                    val boreH = max(22f, (h * 0.44f) * tExit)

                    // Solid enclosed tunnel concrete/rock liner & vaulted ceiling (eliminates any exterior leak)
                    embankmentPath.reset()
                    embankmentPath.fillType = Path.FillType.EVEN_ODD
                    embankmentPath.addRect(0f, 0f, w.toFloat(), h * 0.74f, Path.Direction.CW)
                    embankmentPath.moveTo(cxExit - boreHalfW, yExit)
                    embankmentPath.lineTo(cxExit - boreHalfW, yExit - boreH * 0.56f)
                    embankmentPath.quadTo(cxExit, yExit - boreH * 1.18f, cxExit + boreHalfW, yExit - boreH * 0.56f)
                    embankmentPath.lineTo(cxExit + boreHalfW, yExit)
                    embankmentPath.lineTo(w * 0.78f, h * 0.74f)
                    embankmentPath.lineTo(w * 0.22f, h * 0.74f)
                    embankmentPath.close()
                    darkPaint.color = if (headlightsOn) Color.argb(246, 14, 19, 27) else Color.argb(254, 4, 7, 11)
                    canvas.drawPath(embankmentPath, darkPaint)
                    embankmentPath.fillType = Path.FillType.WINDING

                    // Gradual depth veil inside exit aperture so far exits transition smoothly instead of popping
                    val boreVeilFrac = ((exitDz - 55f) / 230f).coerceIn(0f, 1f)
                    if (boreVeilFrac > 0.03f) {
                        nosePath.reset()
                        nosePath.moveTo(cxExit - boreHalfW, yExit)
                        nosePath.lineTo(cxExit - boreHalfW, yExit - boreH * 0.56f)
                        nosePath.quadTo(cxExit, yExit - boreH * 1.18f, cxExit + boreHalfW, yExit - boreH * 0.56f)
                        nosePath.lineTo(cxExit + boreHalfW, yExit)
                        nosePath.close()
                        val maxVeilAlpha = if (headlightsOn) 218 else 245
                        darkPaint.color = Color.argb((maxVeilAlpha * boreVeilFrac).toInt(), 5, 8, 13)
                        canvas.drawPath(nosePath, darkPaint)
                    }

                    // Converging Longitudinal Concrete Liner Seams & Overhead Tunnel OHE Rigid Catenary
                    cabStrokePaint.strokeWidth = 2.0f
                    cabStrokePaint.color = if (headlightsOn) Color.argb(115, 58, 72, 88) else Color.argb(65, 22, 28, 36)
                    canvas.drawLine(cxExit - boreHalfW, yExit - boreH * 0.56f, 0f, h * 0.20f, cabStrokePaint)
                    canvas.drawLine(cxExit + boreHalfW, yExit - boreH * 0.56f, w.toFloat(), h * 0.20f, cabStrokePaint)
                    canvas.drawLine(cxExit, yExit - boreH * 0.87f, w * 0.5f, 0f, cabStrokePaint)
                    // Tunnel overhead insulated rigid contact wire + adjacent track ceiling wire
                    wirePaint.strokeWidth = 2.2f
                    wirePaint.color = if (headlightsOn) Color.parseColor("#90A7BA") else Color.parseColor("#324252")
                    canvas.drawLine(cxExit, yExit - boreH * 0.80f, w * 0.50f, 0f, wirePaint)

                    // Bright Masonry Tunnel Exit Portal Frame when approaching daylight/outside
                    if (exitDz < 290f) {
                        val exitRingAlpha = (145 + (1f - exitDz / 290f) * 105f).toInt().coerceIn(80, 250)
                        cabStrokePaint.strokeWidth = max(2.5f, 11f * tExit)
                        cabStrokePaint.color = blendColors(Color.parseColor("#9FB5C9"), Color.parseColor("#2A3B4C"), nightFactor * 0.65f)
                        cabStrokePaint.alpha = exitRingAlpha
                        nosePath.reset()
                        nosePath.moveTo(cxExit - boreHalfW, yExit)
                        nosePath.lineTo(cxExit - boreHalfW, yExit - boreH * 0.56f)
                        nosePath.quadTo(cxExit, yExit - boreH * 1.18f, cxExit + boreHalfW, yExit - boreH * 0.56f)
                        nosePath.lineTo(cxExit + boreHalfW, yExit)
                        canvas.drawPath(nosePath, cabStrokePaint)
                        cabStrokePaint.alpha = 255
                    }

                    // Warm Locomotive Headlight Spill Illuminating Foreground Tunnel Side Walls
                    if (headlightsOn) {
                        weatherPaint.color = Color.argb(38, 255, 232, 160)
                        nosePath.reset()
                        nosePath.moveTo(w * 0.26f, h * 0.72f)
                        nosePath.lineTo(0f, h * 0.56f)
                        nosePath.lineTo(0f, h * 0.30f)
                        nosePath.lineTo(cxExit - boreHalfW, yExit - boreH * 0.32f)
                        nosePath.lineTo(cxExit - boreHalfW, yExit)
                        nosePath.close()
                        canvas.drawPath(nosePath, weatherPaint)

                        nosePath.reset()
                        nosePath.moveTo(w * 0.74f, h * 0.72f)
                        nosePath.lineTo(w.toFloat(), h * 0.56f)
                        nosePath.lineTo(w.toFloat(), h * 0.30f)
                        nosePath.lineTo(cxExit + boreHalfW, yExit - boreH * 0.32f)
                        nosePath.lineTo(cxExit + boreHalfW, yExit)
                        nosePath.close()
                        canvas.drawPath(nosePath, weatherPaint)
                    }

                    // Rushing Ribbed Concrete Vault Arches (every 12m), OHE Hangers & Amber Safety Wall Lamps
                    val ribStep = 12f
                    val firstRib = floor((worldPos / ribStep).toDouble()).toFloat() * ribStep
                    var rm = min(s.endMeters - 3f, firstRib + ribStep * 16f)
                    while (rm > worldPos + 1.5f) {
                        val rDz = rm - worldPos
                        val rt = getCabPerspectiveT(rDz)
                        val ry = getCabPerspectiveY(rt, horizonY, h)
                        val rCx = getCabTrackCenterX(rm, worldPos, rt, w)
                        val rHalf = max(boreHalfW, (w * 0.36f) * rt + 18f * rt)
                        val rH = max(boreH, (h * 0.48f) * rt + 16f * rt)

                        // Warm safety glow wash along rib near alternating wall lamps
                        val ribIdx = abs((rm / ribStep).roundToInt())
                        val isLampRib = (ribIdx % 2 == 0)
                        cabStrokePaint.strokeWidth = max(1.6f, 9.5f * rt)
                        cabStrokePaint.color = when {
                            headlightsOn && isLampRib -> Color.argb((150 + rt * 90f).toInt().coerceAtMost(245), 96, 98, 102)
                            headlightsOn -> Color.argb((125 + rt * 95f).toInt().coerceAtMost(235), 72, 84, 98)
                            isLampRib -> Color.argb((95 + rt * 70f).toInt(), 62, 54, 44)
                            else -> Color.argb((75 + rt * 55f).toInt(), 28, 34, 42)
                        }
                        nosePath.reset()
                        nosePath.moveTo(rCx - rHalf, ry)
                        nosePath.lineTo(rCx - rHalf, ry - rH * 0.56f)
                        nosePath.quadTo(rCx, ry - rH * 1.18f, rCx + rHalf, ry - rH * 0.56f)
                        nosePath.lineTo(rCx + rHalf, ry)
                        canvas.drawPath(nosePath, cabStrokePaint)

                        // Overhead OHE Drop Insulator Clip on Vault Crown
                        if (rt > 0.14f) {
                            mastPaint.strokeWidth = max(1f, 3f * rt)
                            mastPaint.color = if (headlightsOn) Color.parseColor("#64788B") else Color.parseColor("#2A3642")
                            canvas.drawLine(rCx, ry - rH * 0.87f, rCx, ry - rH * 0.80f, mastPaint)
                        }

                        // Periodic glowing amber bulkhead wall lamp every ~24m illuminating adjacent liner wall
                        if (isLampRib) {
                            val sideSign = if ((ribIdx / 2) % 2 == 0) -1f else 1f
                            val lx = rCx + sideSign * (rHalf * 0.90f)
                            val ly = ry - rH * 0.54f
                            drawRadialGlow(canvas, lampGlowShader, lx, ly, max(10f, 38f * rt))
                            darkPaint.color = Color.parseColor("#222B35")
                            canvas.drawRoundRect(
                                lx - 3.2f * rt, ly - 4.2f * rt,
                                lx + 3.2f * rt, ly + 4.2f * rt, 2f * rt, 2f * rt, darkPaint
                            )
                            signalPaint.color = Color.parseColor("#FFCA66")
                            canvas.drawCircle(lx, ly, max(1.8f, 4.8f * rt), signalPaint)
                        }
                        rm -= ribStep
                    }
                } else {
                    val dz = s.startMeters - worldPos
                    if (dz in 1.5f..310f) {
                        val t = getCabPerspectiveT(dz)
                        val yBase = getCabPerspectiveY(t, horizonY, h)
                        val cx = getCabTrackCenterX(s.startMeters, worldPos, t, w)
                        val archW = (w * 0.36f) * t + 16f * t
                        val archH = (h * 0.48f) * t

                        // Stratified Mountain Hillside Slope Framing Both Sides & Above Portal Mouth
                        val hillOutW = archW * 2.7f
                        val hillTopH = archH * 1.58f
                        embankmentPath.reset()
                        embankmentPath.fillType = Path.FillType.EVEN_ODD
                        embankmentPath.moveTo(cx - hillOutW, yBase)
                        embankmentPath.lineTo(cx - hillOutW * 0.72f, yBase - hillTopH * 0.78f)
                        embankmentPath.quadTo(cx, yBase - hillTopH, cx + hillOutW * 0.72f, yBase - hillTopH * 0.78f)
                        embankmentPath.lineTo(cx + hillOutW, yBase)
                        embankmentPath.close()
                        // Subtract inner dark bore mouth so main + parallel tracks enter cleanly into dark cavity
                        embankmentPath.moveTo(cx - archW, yBase)
                        embankmentPath.lineTo(cx - archW, yBase - archH * 0.56f)
                        embankmentPath.quadTo(cx, yBase - archH * 1.16f, cx + archW, yBase - archH * 0.56f)
                        embankmentPath.lineTo(cx + archW, yBase)
                        embankmentPath.close()
                        hillPaintNear.color = blendColors(Color.parseColor("#384739"), Color.parseColor("#0F1510"), nightFactor * 0.80f)
                        canvas.drawPath(embankmentPath, hillPaintNear)
                        embankmentPath.fillType = Path.FillType.WINDING

                        // Concrete Retaining Headwall & Cut-Stone Arch Coping Ring Around Tunnel Mouth
                        boardPaint.color = blendColors(Color.parseColor("#6A747E"), Color.parseColor("#1D242B"), nightFactor * 0.75f)
                        canvas.drawRect(cx - archW * 1.24f, yBase - archH * 0.62f, cx - archW * 0.96f, yBase, boardPaint)
                        canvas.drawRect(cx + archW * 0.96f, yBase - archH * 0.62f, cx + archW * 1.24f, yBase, boardPaint)
                        cabStrokePaint.strokeWidth = max(2.5f, 12f * t)
                        cabStrokePaint.color = blendColors(Color.parseColor("#87929C"), Color.parseColor("#252D35"), nightFactor * 0.75f)
                        nosePath.reset()
                        nosePath.moveTo(cx - archW, yBase)
                        nosePath.lineTo(cx - archW, yBase - archH * 0.56f)
                        nosePath.quadTo(cx, yBase - archH * 1.16f, cx + archW, yBase - archH * 0.56f)
                        nosePath.lineTo(cx + archW, yBase)
                        canvas.drawPath(nosePath, cabStrokePaint)

                        // Overhead Yellow 'W/T' Tunnel Whistle Board Just Right of Portal Entrance
                        if (t > 0.16f) {
                            val signX = cx + archW * 1.38f
                            val signY = yBase - archH * 0.36f
                            darkPaint.color = Color.parseColor("#1E2832")
                            canvas.drawRect(signX - 1.5f * t, signY, signX + 1.5f * t, yBase, darkPaint)
                            boardPaint.color = Color.parseColor("#F5C400")
                            canvas.drawRoundRect(signX - 10f * t, signY - 14f * t, signX + 10f * t, signY + 4f * t, 2f * t, 2f * t, boardPaint)
                            textPaint.color = Color.BLACK
                            textPaint.textAlign = Paint.Align.CENTER
                            textPaint.textSize = max(7f, 11f * t)
                            textPaint.isFakeBoldText = true
                            canvas.drawText("W/T", signX, signY - 2f * t, textPaint)
                        }

                        // Dark Interior Tunnel Bore Cavity behind Portal Arch
                        nosePath.reset()
                        nosePath.moveTo(cx - archW, yBase)
                        nosePath.lineTo(cx - archW, yBase - archH * 0.55f)
                        nosePath.quadTo(cx, yBase - archH * 1.15f, cx + archW, yBase - archH * 0.55f)
                        nosePath.lineTo(cx + archW, yBase)
                        nosePath.close()
                        darkPaint.color = Color.parseColor("#0A0E14")
                        canvas.drawPath(nosePath, darkPaint)

                        // Concrete Masonry Horseshoe Portal Ring
                        cabStrokePaint.strokeWidth = max(2f, 11f * t)
                        cabStrokePaint.color = blendColors(Color.parseColor("#7E8A96"), Color.parseColor("#242B33"), nightFactor * 0.75f)
                        canvas.drawPath(nosePath, cabStrokePaint)

                        // Faint disappearing steel rails entering inside the tunnel mouth
                        val rM = w * 0.165f * t + 1.5f
                        railPaint.color = Color.parseColor("#42505C")
                        railPaint.strokeWidth = max(1f, 3f * t)
                        canvas.drawLine(cx - rM, yBase, cx - rM * 0.55f, yBase - archH * 0.14f, railPaint)
                        canvas.drawLine(cx + rM, yBase, cx + rM * 0.55f, yBase - archH * 0.14f, railPaint)
                    }
                }
            }
        }

        drawPassingTrainsCab(canvas, w, h, horizonY, worldPos, nightFactor)

        // Genuine darkness (andhera) in night or tunnel when headlights are OFF
        if (!headlightsOn && (nightFactor > 0.25f || insideTunnel)) {
            val darkAlpha = min(178, ((nightFactor * 115f).toInt()) + (if (insideTunnel) 115 else 0))
            darkPaint.color = Color.argb(darkAlpha, 3, 7, 15)
            canvas.drawRect(0f, 0f, w.toFloat(), h * 0.72f, darkPaint)
        }

        // Volumetric twin headlight cone ONLY when headlights are ON
        if (headlightsOn) {
            val coneX = getCabTrackCenterX(worldPos + 95f, worldPos, 0.16f, w)
            lightPath.reset()
            lightPath.moveTo(w * 0.5f - 58f, h.toFloat())
            lightPath.lineTo(coneX - 68f, horizonY + 4f)
            lightPath.lineTo(coneX + 68f, horizonY + 4f)
            lightPath.lineTo(w * 0.5f + 58f, h.toFloat())
            lightPath.close()
            lightConePaint.shader = cabHeadlightShader
            canvas.drawPath(lightPath, lightConePaint)
            lightConePaint.shader = null

            // Intense inner twin rail illumination beam
            lightPath.reset()
            lightPath.moveTo(w * 0.5f - 28f, h.toFloat())
            lightPath.lineTo(coneX - 24f, horizonY + 10f)
            lightPath.lineTo(coneX + 24f, horizonY + 10f)
            lightPath.lineTo(w * 0.5f + 28f, h.toFloat())
            lightPath.close()
            accentPaint.color = Color.argb(56, 255, 250, 210)
            canvas.drawPath(lightPath, accentPaint)
        }

        drawWeatherOverlay(canvas, w, h, nightFactor, insideTunnel, cfg)

        // 55m yellow hectometer posts along right embankment for velocity cues (OHE portals handled before passing trains)
        val postStep = 55f
        val pStart = floor((worldPos / postStep).toDouble()).toFloat() * postStep
        var pm = pStart + postStep * 5f
        while (pm > worldPos + 2f) {
            val dz = pm - worldPos
            val inTun = track.structures.any {
                it.type == SceneryStructure.Type.TUNNEL && pm in (it.startMeters - 8f)..(it.endMeters + 8f)
            }
            if (!inTun && dz in 2f..240f) {
                val t = getCabPerspectiveT(dz)
                val yBase = getCabPerspectiveY(t, horizonY, h)
                val cx = getCabTrackCenterX(pm, worldPos, t, w)
                val px = cx + (w * 0.23f) * t + 6f * t
                darkPaint.color = Color.parseColor("#D8E2EB")
                canvas.drawRect(px - 2f * t, yBase - 36f * t, px + 2f * t, yBase, darkPaint)
                boardPaint.color = Color.parseColor("#FFD166")
                canvas.drawRect(px - 5f * t, yBase - 42f * t, px + 5f * t, yBase - 30f * t, boardPaint)
            }
            pm -= postStep
        }

        // Dynamic radial speed streaks starting from 12 km/h so acceleration is immediately visible
        if (speedKmh > 12f) {
            val streakStrength = min(1f, (speedKmh - 12f) / 138f)
            val streakAlpha = (42 + streakStrength * 125f).toInt()
            cabStrokePaint.strokeWidth = 1.6f + streakStrength * 2.0f
            cabStrokePaint.color = Color.argb(streakAlpha, 215, 242, 255)
            val cycle = (worldPos * 0.14f) % 1.0f
            val streakCount = if (graphicsQuality == 0) 6 else 10
            for (sIdx in 0 until streakCount) {
                val frac = (cycle + sIdx / streakCount.toFloat()) % 1.0f
                val side = if (sIdx % 2 == 0) -1f else 1f
                val y0 = horizonY + frac * (h * 0.34f)
                val x0 = w * 0.50f + side * (w * 0.13f + frac * w * 0.27f)
                val len = (14f + streakStrength * 66f) * (0.35f + frac)
                canvas.drawLine(x0, y0, x0 + side * len * 0.90f, y0 + len * 0.36f, cabStrokePaint)
            }
        }

        // Exterior Locomotive Nose / Boiler seen over dashboard lip (compact so track rushes close)
        if (activeTrain.isSteam) {
            smokePaint.color = Color.argb(100, 36, 40, 46)
            canvas.drawCircle(w * 0.22f, h * 0.22f, 40f, smokePaint)
            canvas.drawCircle(w * 0.15f, h * 0.16f, 52f, smokePaint)
            trainPaint.shader = cabSteamBoilerShader
            nosePath.reset()
            nosePath.moveTo(w * 0.08f, h * 0.74f)
            nosePath.lineTo(w * 0.08f, h * 0.56f)
            nosePath.quadTo(w * 0.24f, h * 0.60f, w * 0.29f, h * 0.70f)
            nosePath.lineTo(w * 0.29f, h * 0.74f)
            nosePath.close()
            canvas.drawPath(nosePath, trainPaint)
            trainPaint.shader = null
            accentPaint.color = Color.parseColor("#D4A024")
            canvas.drawCircle(w * 0.18f, h * 0.58f, 9f, accentPaint)
            darkPaint.color = Color.parseColor("#1C2025")
            canvas.drawRect(w * 0.21f, h * 0.46f, w * 0.245f, h * 0.61f, darkPaint)
        } else {
            // Class-matched painted front cab nose cowl visible at base of panoramic windshield
            trainPaint.shader = cabHoodShader
            nosePath.reset()
            if (activeTrain.id == "wdm3a_diesel" || activeTrain.id == "wds6_shunter") {
                // Narrow protruding diesel hood visible forward over the cab window sill
                nosePath.moveTo(w * 0.24f, h * 0.68f + vibY * 0.3f)
                nosePath.lineTo(w * 0.38f, h * 0.585f + vibY * 0.3f)
                nosePath.lineTo(w * 0.62f, h * 0.585f + vibY * 0.3f)
                nosePath.lineTo(w * 0.76f, h * 0.68f + vibY * 0.3f)
            } else {
                nosePath.moveTo(w * 0.12f, h * 0.685f + vibY * 0.3f)
                nosePath.lineTo(w * 0.24f, h * 0.632f + vibY * 0.3f)
                nosePath.lineTo(w * 0.76f, h * 0.632f + vibY * 0.3f)
                nosePath.lineTo(w * 0.88f, h * 0.685f + vibY * 0.3f)
            }
            nosePath.close()
            canvas.drawPath(nosePath, trainPaint)
            trainPaint.shader = null
            accentPaint.color = activeTrain.getLiveryStripe(trainLiveryIndex)
            canvas.drawRect(w * 0.26f, h * 0.634f + vibY * 0.3f, w * 0.74f, h * 0.642f + vibY * 0.3f, accentPaint)
        }

        // Apply subtle cab interior suspension shake around windshield/dash
        canvas.save()
        canvas.translate(vibX, vibY * 0.45f)

        // Realistic Heavy Twin Cab Wiper Arms (parked cleanly in dry weather, active in rain/storm)
        darkPaint.color = Color.parseColor("#11171E")
        val pivY = h * 0.645f
        if (cfg.weather == WeatherType.RAIN || cfg.weather == WeatherType.STORM) {
            darkPaint.strokeWidth = 5.0f
            val wAng = Math.toRadians((-90f + wiperAngle * 42f).toDouble()).toFloat()
            canvas.drawLine(w * 0.31f, pivY, w * 0.31f + cos(wAng) * (h * 0.38f), pivY + sin(wAng) * (h * 0.38f), darkPaint)
            canvas.drawLine(w * 0.69f, pivY, w * 0.69f + cos(wAng) * (h * 0.38f), pivY + sin(wAng) * (h * 0.38f), darkPaint)
        } else {
            // Parked neatly along bottom rubber cowl so view stays wide open
            darkPaint.strokeWidth = 4.2f
            canvas.drawLine(w * 0.24f, pivY, w * 0.44f, pivY - 7f, darkPaint)
            canvas.drawLine(w * 0.56f, pivY, w * 0.76f, pivY - 7f, darkPaint)
        }

        // Crisp subtle crystal windshield corner specular gleam (never clouds view)
        cabStrokePaint.strokeWidth = 2.0f
        cabStrokePaint.color = Color.argb(if (nightFactor > 0.5f) 18 else 32, 220, 245, 255)
        canvas.drawLine(w * 0.14f, h * 0.15f, w * 0.21f, h * 0.26f, cabStrokePaint)
        canvas.drawLine(w * 0.17f, h * 0.14f, w * 0.26f, h * 0.28f, cabStrokePaint)
        canvas.drawLine(w * 0.79f, h * 0.14f, w * 0.85f, h * 0.24f, cabStrokePaint)

        if (realLifeVisuals && !insideTunnel && cfg.weather != WeatherType.STORM) {
            val glareX = w * (0.28f + 0.48f * (1f - nightFactor))
            val glareY = h * (0.14f + 0.16f * nightFactor)
            val glareAlpha = (45 * (1f - nightFactor * 0.65f)).toInt()
            if (glareAlpha > 8) {
                drawRadialGlow(canvas, cabSunGlareShader, glareX, glareY, min(w, h) * 0.22f)
            }
        }

        // True See-Through Left & Right Side Cab Glass Tint + Highlight (before bulkhead cut-out)
        windowPaint.color = Color.argb(if (nightFactor > 0.45f) 42 else 28, 165, 218, 245)
        canvas.drawPath(cabLeftSideWinPath, windowPaint)
        canvas.drawPath(cabRightSideWinPath, windowPaint)

        // Molded Cab Bulkhead with True Carved Side Windows
        cabPaint.style = Paint.Style.FILL
        cabPaint.shader = cabFrameShader
        canvas.drawPath(cabFramePath, cabPaint)
        cabPaint.shader = null

        // Curved Rubber Gasket + Satin Aluminum Trim along Wide Panoramic Windshield Frame
        cabStrokePaint.strokeWidth = 5.5f
        cabStrokePaint.color = Color.parseColor("#0D141C")
        nosePath.reset()
        nosePath.moveTo(w * 0.07f, h * 0.678f)
        nosePath.lineTo(w * 0.09f, h * 0.115f)
        nosePath.quadTo(w * 0.50f, h * 0.040f, w * 0.91f, h * 0.115f)
        nosePath.lineTo(w * 0.93f, h * 0.678f)
        canvas.drawPath(nosePath, cabStrokePaint)

        cabStrokePaint.strokeWidth = 2.0f
        cabStrokePaint.color = Color.parseColor("#546E85")
        canvas.drawPath(nosePath, cabStrokePaint)

        // Slender Central Rubber-Gasket Split Mullion + Transparent Side Window Rim Seals
        cabPaint.color = Color.parseColor("#111820")
        canvas.drawRect(w * 0.497f, h * 0.076f, w * 0.503f, h * 0.642f, cabPaint)
        cabStrokePaint.strokeWidth = 2.8f
        cabStrokePaint.color = Color.parseColor("#2A3947")
        canvas.drawPath(cabLeftSideWinPath, cabStrokePaint)
        canvas.drawPath(cabRightSideWinPath, cabStrokePaint)

        // Layered 3D Driver Control Desk & Dashboard Stand
        cabPaint.shader = cabDashShader
        canvas.drawPath(cabDashPath, cabPaint)
        cabPaint.shader = null

        // Subtle metallic highlight lip along upper dashboard edge
        cabStrokePaint.strokeWidth = 2.5f
        cabStrokePaint.color = Color.parseColor("#6A839C")
        nosePath.reset()
        nosePath.moveTo(0f, h * 0.72f)
        nosePath.lineTo(w * 0.07f, h * 0.675f)
        nosePath.lineTo(w * 0.32f, h * 0.642f)
        nosePath.lineTo(w * 0.68f, h * 0.642f)
        nosePath.lineTo(w * 0.93f, h * 0.675f)
        nosePath.lineTo(w.toFloat(), h * 0.72f)
        canvas.drawPath(nosePath, cabStrokePaint)

        // Soft drop shadow beneath upper dashboard shelf
        cabPaint.shader = cabDashShadowShader
        canvas.drawRect(w * 0.14f, h * 0.71f, w * 0.86f, h * 0.80f, cabPaint)
        cabPaint.shader = null

        drawCabInteriorInstrumentsAndHands(canvas, w, h, phys, missionManager)
    }

    private fun wf34(w: Int): Float = w * 0.34f

    private fun drawCabInteriorInstrumentsAndHands(
        canvas: Canvas,
        w: Int,
        h: Int,
        phys: TrainPhysics,
        mission: MissionManager?
    ) {
        val dashCenterY = h * 0.712f
        val dialR = min(w, h) * 0.058f

        // Compact digital speedometer HUD pod tucked gently above center dash cowl
        val hudW = max(134f, w * 0.165f)
        val hudLeft = w * 0.50f - hudW * 0.5f
        val hudTop = h * 0.562f
        val hudBot = h * 0.635f

        // Station Arrival Approach Badge right above windshield speed pod
        val nextSt = mission?.getNextStation()
        if (nextSt != null) {
            val distToStop = nextSt.stopTargetMeters - phys.getPositionMeters()
            if (distToStop in -15f..250f) {
                tempRect.set(hudLeft, hudTop - 24f, hudLeft + hudW, hudTop - 4f)
                cabPaint.color = Color.argb(220, 14, 30, 46)
                canvas.drawRoundRect(tempRect, 8f, 8f, cabPaint)
                cabStrokePaint.strokeWidth = 1.2f
                cabStrokePaint.color = if (distToStop in -10f..18f) Color.parseColor("#2EE68A") else Color.parseColor("#FFD54F")
                canvas.drawRoundRect(tempRect, 8f, 8f, cabStrokePaint)
                cabTextPaint.textSize = max(9f, (hudBot - hudTop) * 0.24f)
                cabTextPaint.color = cabStrokePaint.color
                val stLabel = if (distToStop in -10f..12f) "ON TARGET · ${nextSt.code}" else "STOP ${distToStop.roundToInt()}m · ${nextSt.code}"
                canvas.drawText(stLabel, tempRect.centerX(), tempRect.centerY() + 3.5f, cabTextPaint)
            }
        }

        tempRect.set(hudLeft, hudTop, hudLeft + hudW, hudBot)
        cabPaint.color = Color.argb(215, 7, 17, 28)
        canvas.drawRoundRect(tempRect, 10f, 10f, cabPaint)
        cabStrokePaint.strokeWidth = 1.6f
        cabStrokePaint.color = Color.parseColor("#5488BCE0")
        canvas.drawRoundRect(tempRect, 10f, 10f, cabStrokePaint)

        val liveKmh = phys.getSpeedKmh()
        val spdLimit = mission?.getCurrentSpeedLimitKmh() ?: 120f
        val accelMs2 = phys.getAccelerationMs2()
        val speedCol = when {
            liveKmh > spdLimit + 2f -> Color.parseColor("#FF5252")
            accelMs2 > 0.12f -> Color.parseColor("#2EE68A")
            accelMs2 < -0.15f -> Color.parseColor("#FF9F1C")
            else -> Color.parseColor("#F4F7FA")
        }
        cabTextPaint.textSize = max(15f, (hudBot - hudTop) * 0.44f)
        cabTextPaint.color = speedCol
        val cueArrow = when {
            accelMs2 > 0.12f -> " ▲"
            accelMs2 < -0.15f -> " ▼"
            else -> ""
        }
        canvas.drawText(
            "${liveKmh.roundToInt()} KM/H$cueArrow",
            tempRect.centerX(),
            hudTop + (hudBot - hudTop) * 0.56f,
            cabTextPaint
        )
        // Live speed fill bar inside windshield HUD pod
        val barL = hudLeft + 10f
        val barR = hudLeft + hudW - 10f
        cabPaint.color = Color.parseColor("#142433")
        canvas.drawRect(barL, hudBot - 10f, barR, hudBot - 4f, cabPaint)
        val spdFill = min(1f, liveKmh / max(60f, phys.getTrain().baseMaxSpeedKmh))
        cabPaint.color = speedCol
        canvas.drawRect(barL, hudBot - 10f, barL + (barR - barL) * spdFill, hudBot - 4f, cabPaint)

        // Left-Center MFD Telemetry Screen (Loco Code + Doors/Headlight/Effort Bar)
        val mfdLeft = w * 0.255f
        val mfdRight = w * 0.335f
        val mfdTop = h * 0.665f
        val mfdBot = mfdTop + dialR * 1.48f
        tempRect.set(mfdLeft, mfdTop, mfdRight, mfdBot)
        cabPaint.color = Color.parseColor("#08111A")
        canvas.drawRoundRect(tempRect, 6f, 6f, cabPaint)
        cabStrokePaint.strokeWidth = 1.6f
        cabStrokePaint.color = Color.parseColor("#3E6280")
        canvas.drawRoundRect(tempRect, 6f, 6f, cabStrokePaint)

        val activeLoco = train
        if (activeLoco != null) {
            cabTextPaint.textSize = max(9f, dialR * 0.34f)
            cabTextPaint.color = Color.parseColor("#7FC8FF")
            canvas.drawText(activeLoco.locoCode, tempRect.centerX(), mfdTop + dialR * 0.48f, cabTextPaint)
        }
        // Door & Headlight mini LED indicators on MFD
        val ledY = mfdTop + dialR * 0.88f
        cabPaint.color = if (phys.isDoorsOpen()) Color.parseColor("#FF9F1C") else Color.parseColor("#2EE68A")
        canvas.drawCircle(mfdLeft + (mfdRight - mfdLeft) * 0.28f, ledY, 4.2f, cabPaint)
        cabPaint.color = if (headlightsOn) Color.parseColor("#FFF29C") else Color.parseColor("#2A3B4A")
        canvas.drawCircle(mfdLeft + (mfdRight - mfdLeft) * 0.72f, ledY, 4.2f, cabPaint)
        // Tractive Effort / Brake micro bar at bottom of MFD
        val mfdBarW = (mfdRight - mfdLeft) - 12f
        cabPaint.color = Color.parseColor("#182938")
        canvas.drawRect(mfdLeft + 6f, mfdBot - 10f, mfdRight - 6f, mfdBot - 5f, cabPaint)
        val effortFrac = if (phys.getBrakeAmount() > 0.05f || phys.isEmergencyBrake()) {
            -phys.getBrakeAmount().coerceAtLeast(if (phys.isEmergencyBrake()) 1f else 0f)
        } else {
            phys.getThrottleNotch() / TrainPhysics.MAX_THROTTLE_NOTCH.toFloat()
        }
        cabPaint.color = if (effortFrac >= 0f) Color.parseColor("#2EE68A") else Color.parseColor("#FF5252")
        canvas.drawRect(
            mfdLeft + 6f,
            mfdBot - 10f,
            mfdLeft + 6f + mfdBarW * kotlin.math.abs(effortFrac),
            mfdBot - 5f,
            cabPaint
        )

        // Embedded Analog Speedometer on Dashboard (left-center) with tick marks
        val spdCx = w * 0.398f
        cabPaint.color = Color.parseColor("#0B1117")
        canvas.drawCircle(spdCx, dashCenterY, dialR + 3f, cabPaint)
        cabStrokePaint.strokeWidth = 2f
        cabStrokePaint.color = Color.parseColor("#6A859E")
        canvas.drawCircle(spdCx, dashCenterY, dialR + 3f, cabStrokePaint)
        cabStrokePaint.strokeWidth = 1.4f
        for (t in 0..8) {
            val tickAng = Math.toRadians((135f + (t / 8f) * 270f).toDouble())
            cabStrokePaint.color = if (t >= 7) Color.parseColor("#FF5252") else Color.parseColor("#8EB4D4")
            canvas.drawLine(
                spdCx + cos(tickAng).toFloat() * dialR * 0.72f,
                dashCenterY + sin(tickAng).toFloat() * dialR * 0.72f,
                spdCx + cos(tickAng).toFloat() * dialR * 0.94f,
                dashCenterY + sin(tickAng).toFloat() * dialR * 0.94f,
                cabStrokePaint
            )
        }
        val spdFrac = min(1f, phys.getSpeedKmh() / 160f)
        val spdAng = Math.toRadians((135f + spdFrac * 270f).toDouble())
        cabStrokePaint.strokeWidth = 2.4f
        cabStrokePaint.color = Color.parseColor("#FF5252")
        canvas.drawLine(
            spdCx, dashCenterY,
            spdCx + cos(spdAng).toFloat() * dialR * 0.84f,
            dashCenterY + sin(spdAng).toFloat() * dialR * 0.84f,
            cabStrokePaint
        )
        cabPaint.color = Color.parseColor("#D8E4F0")
        canvas.drawCircle(spdCx, dashCenterY, 3.2f, cabPaint)

        // Embedded Brake Pipe Pressure Gauge on Dashboard (right of speedo) with tick marks
        val bpCx = w * 0.472f
        cabPaint.color = Color.parseColor("#0B1117")
        canvas.drawCircle(bpCx, dashCenterY, dialR * 0.82f + 2f, cabPaint)
        cabStrokePaint.strokeWidth = 1.8f
        cabStrokePaint.color = Color.parseColor("#6A859E")
        canvas.drawCircle(bpCx, dashCenterY, dialR * 0.82f + 2f, cabStrokePaint)
        cabStrokePaint.strokeWidth = 1.2f
        for (t in 0..6) {
            val tickAng = Math.toRadians((135f + (t / 6f) * 270f).toDouble())
            cabStrokePaint.color = if (t <= 1) Color.parseColor("#FF5252") else Color.parseColor("#72D6A8")
            canvas.drawLine(
                bpCx + cos(tickAng).toFloat() * dialR * 0.58f,
                dashCenterY + sin(tickAng).toFloat() * dialR * 0.58f,
                bpCx + cos(tickAng).toFloat() * dialR * 0.76f,
                dashCenterY + sin(tickAng).toFloat() * dialR * 0.76f,
                cabStrokePaint
            )
        }
        val bpFrac = min(1f, phys.getBrakePipeBar() / 6f)
        val bpAng = Math.toRadians((135f + bpFrac * 270f).toDouble())
        cabStrokePaint.strokeWidth = 2.1f
        cabStrokePaint.color = Color.parseColor("#2EE68A")
        canvas.drawLine(
            bpCx, dashCenterY,
            bpCx + cos(bpAng).toFloat() * dialR * 0.66f,
            dashCenterY + sin(bpAng).toFloat() * dialR * 0.66f,
            cabStrokePaint
        )
        cabPaint.color = Color.parseColor("#D8E4F0")
        canvas.drawCircle(bpCx, dashCenterY, 2.8f, cabPaint)

        // Center Notch LED Bar + Signal Repeater Indicator
        val podLeft = w * 0.515f
        val podTop = h * 0.665f
        tempRect.set(podLeft, podTop, w * 0.645f, podTop + dialR * 1.45f)
        cabPaint.color = Color.parseColor("#0A1016")
        canvas.drawRoundRect(tempRect, 6f, 6f, cabPaint)
        cabStrokePaint.strokeWidth = 1.4f
        cabStrokePaint.color = Color.parseColor("#3D5368")
        canvas.drawRoundRect(tempRect, 6f, 6f, cabStrokePaint)

        val nextSig = mission?.getNextSignal(phys.getPositionMeters())
        val sigColor = when (nextSig?.aspect) {
            SignalAspect.RED -> Color.parseColor("#FF3B3B")
            SignalAspect.YELLOW, SignalAspect.DOUBLE_YELLOW -> Color.parseColor("#FF9F1C")
            else -> Color.parseColor("#2EE68A")
        }
        cabPaint.color = sigColor
        canvas.drawCircle(podLeft + 16f, tempRect.centerY(), 6f, cabPaint)

        val notch = phys.getThrottleNotch()
        val ledStartX = podLeft + 30f
        val ledW = ((tempRect.right - 8f) - ledStartX) / 8f
        for (n in 1..8) {
            cabPaint.color = when {
                n <= notch && n >= 7 -> Color.parseColor("#FF9F1C")
                n <= notch -> Color.parseColor("#2EE68A")
                else -> Color.parseColor("#1B2834")
            }
            canvas.drawRect(
                ledStartX + (n - 1) * ledW + 1.5f,
                tempRect.top + 8f,
                ledStartX + n * ledW - 1.5f,
                tempRect.bottom - 8f,
                cabPaint
            )
        }

        // Top glass glare strip on center notch pod + illuminated Right AUX / KAVACH Annunciator Panel
        cabPaint.color = Color.argb(38, 129, 212, 250)
        canvas.drawRoundRect(tempRect.left + 4f, tempRect.top + 2f, tempRect.right - 4f, tempRect.top + 5f, 2f, 2f, cabPaint)

        val minDim = min(w, h).toFloat()
        val auxLeft = w * 0.656f
        val auxRight = w * 0.844f
        val auxTop = h * 0.665f
        val auxBot = auxTop + max(34f, minDim * 0.056f)
        cabPaint.color = Color.parseColor("#06101B")
        tempRect.set(auxLeft, auxTop, auxRight, auxBot)
        canvas.drawRoundRect(tempRect, 8f, 8f, cabPaint)
        cabStrokePaint.strokeWidth = 1.6f
        cabStrokePaint.color = Color.parseColor("#6638BDF8")
        canvas.drawRoundRect(tempRect, 8f, 8f, cabStrokePaint)

        val auxW = (auxRight - auxLeft - 14f) / 4f
        cabTextPaint.textSize = min(auxW * 0.28f, max(9f, minDim * 0.015f))
        cabTextPaint.textAlign = Paint.Align.CENTER
        val auxMidY = (auxTop + auxBot) * 0.5f + cabTextPaint.textSize * 0.35f
        val tr = phys.getTrain()
        for (idx in 0..3) {
            val tx0 = auxLeft + 7f + idx * auxW
            val tx1 = tx0 + auxW - 4f
            val isOn: Boolean
            val onCol: Int
            val label: String
            when (idx) {
                0 -> {
                    isOn = true
                    onCol = if (tr.isElectric) Color.parseColor("#38BDF8") else Color.parseColor("#F59E0B")
                    label = if (tr.isElectric) "OHE" else if (tr.isSteam) "STM" else "DSL"
                }
                1 -> {
                    isOn = headlightsOn
                    onCol = Color.parseColor("#FFD54F")
                    label = "HL"
                }
                2 -> {
                    isOn = phys.isDoorsOpen()
                    onCol = Color.parseColor("#FF9F1C")
                    label = if (isOn) "OPN" else "DOR"
                }
                else -> {
                    isOn = phys.isEmergencyBrake() || phys.isWheelSlipping() || phys.getBrakeAmount() > 0.05f
                    onCol = if (phys.isEmergencyBrake() || phys.isWheelSlipping()) Color.parseColor("#FF5252") else Color.parseColor("#FF9800")
                    label = if (phys.isWheelSlipping()) "SLP" else if (phys.isEmergencyBrake()) "EB" else "BRK"
                }
            }
            cabPaint.color = if (isOn) Color.argb(56, Color.red(onCol), Color.green(onCol), Color.blue(onCol)) else Color.parseColor("#0B1622")
            canvas.drawRoundRect(tx0, auxTop + 6f, tx1, auxBot - 6f, 4f, 4f, cabPaint)
            cabStrokePaint.strokeWidth = 1f
            cabStrokePaint.color = if (isOn) onCol else Color.parseColor("#24384D")
            canvas.drawRoundRect(tx0, auxTop + 6f, tx1, auxBot - 6f, 4f, 4f, cabStrokePaint)
            cabTextPaint.color = if (isOn) onCol else Color.parseColor("#546B82")
            canvas.drawText(label, (tx0 + tx1) * 0.5f, auxMidY, cabTextPaint)
        }

        // Left Shoulder Gradient & Limit Glass Annunciator Pod
        val leftPodL = w * 0.122f
        val leftPodR = w * 0.258f
        cabPaint.color = Color.parseColor("#06101B")
        tempRect.set(leftPodL, auxTop, leftPodR, auxBot)
        canvas.drawRoundRect(tempRect, 8f, 8f, cabPaint)
        cabStrokePaint.strokeWidth = 1.6f
        cabStrokePaint.color = Color.parseColor("#6638BDF8")
        canvas.drawRoundRect(tempRect, 8f, 8f, cabStrokePaint)

        val cabGradPct = phys.getLastGradientPercent()
        val cabSpdLimit = this.missionManager?.getCurrentSpeedLimitKmh()?.toInt() ?: 110
        cabTextPaint.textSize = min((leftPodR - leftPodL) * 0.15f, max(9f, minDim * 0.015f))
        cabTextPaint.color = if (phys.getSpeedKmh() > cabSpdLimit + 4f) Color.parseColor("#FF5252") else Color.parseColor("#38BDF8")
        canvas.drawText("LIM $cabSpdLimit", (leftPodL + leftPodR) * 0.5f, auxTop + (auxBot - auxTop) * 0.42f, cabTextPaint)
        cabTextPaint.color = when {
            cabGradPct > 0.15f -> Color.parseColor("#FFB74D")
            cabGradPct < -0.15f -> Color.parseColor("#2EE68A")
            else -> Color.parseColor("#8CA8C0")
        }
        canvas.drawText(String.format(Locale.US, "GRD %+.1f%%", cabGradPct), (leftPodL + leftPodR) * 0.5f, auxTop + (auxBot - auxTop) * 0.78f, cabTextPaint)

        // Physical Left Air-Brake Control Stand + Machined Quadrant + Animated Left Driver Hand
        val brkCx = w * 0.19f
        val brkBaseY = h * 0.775f
        cabPaint.shader = cabConsoleStandShader
        tempRect.set(brkCx - 30f, brkBaseY - 14f, brkCx + 30f, brkBaseY + 26f)
        canvas.drawRoundRect(tempRect, 7f, 7f, cabPaint)
        cabPaint.shader = null
        cabStrokePaint.strokeWidth = 1.4f
        cabStrokePaint.color = Color.parseColor("#4D7DD3FC")
        canvas.drawRoundRect(tempRect, 7f, 7f, cabStrokePaint)

        val brkFrac = if (phys.isEmergencyBrake()) 1f else phys.getBrakeAmount()
        val brkAngleDeg = -128f + brkFrac * 76f
        val brkRad = Math.toRadians(brkAngleDeg.toDouble())
        val brkKnobX = brkCx + cos(brkRad).toFloat() * 34f
        val brkKnobY = brkBaseY + sin(brkRad).toFloat() * 28f
        // Calibrated Quadrant Detent Arc Pips
        for (dStep in 0..4) {
            val dAng = Math.toRadians((-128f + dStep * 19f).toDouble())
            val dx = brkCx + cos(dAng).toFloat() * 23f
            val dy = brkBaseY + sin(dAng).toFloat() * 20f
            cabPaint.color = if (dStep / 4f <= brkFrac + 0.05f && brkFrac > 0.02f) Color.parseColor("#FF5252") else Color.parseColor("#35495E")
            canvas.drawCircle(dx, dy, 2.2f, cabPaint)
        }
        cabStrokePaint.strokeWidth = 5.5f
        cabStrokePaint.color = Color.parseColor("#A5B6C6")
        canvas.drawLine(brkCx, brkBaseY, brkKnobX, brkKnobY, cabStrokePaint)
        cabPaint.color = if (phys.isEmergencyBrake()) Color.parseColor("#FF3B30") else Color.parseColor("#D32F2F")
        canvas.drawCircle(brkKnobX, brkKnobY, 9f, cabPaint)

        drawCabGlovedHand(canvas, w * 0.15f, h.toFloat(), brkKnobX, brkKnobY, true)

        // Physical Right Master Throttle Quadrant Stand + Machined Detents + Animated Right Driver Hand
        val thrCx = w * 0.74f
        val thrBaseY = h * 0.775f
        cabPaint.shader = cabConsoleStandShader
        tempRect.set(thrCx - 32f, thrBaseY - 14f, thrCx + 32f, thrBaseY + 26f)
        canvas.drawRoundRect(tempRect, 7f, 7f, cabPaint)
        cabPaint.shader = null
        cabStrokePaint.strokeWidth = 1.4f
        cabStrokePaint.color = Color.parseColor("#4D7DD3FC")
        canvas.drawRoundRect(tempRect, 7f, 7f, cabStrokePaint)

        val thrFrac = phys.getThrottleNotch() / TrainPhysics.MAX_THROTTLE_NOTCH.toFloat()
        val thrAngleDeg = -52f - thrFrac * 76f
        val thrRad = Math.toRadians(thrAngleDeg.toDouble())
        val thrKnobX = thrCx + cos(thrRad).toFloat() * 36f
        val thrKnobY = thrBaseY + sin(thrRad).toFloat() * 30f
        for (dStep in 0..4) {
            val dAng = Math.toRadians((-52f - dStep * 19f).toDouble())
            val dx = thrCx + cos(dAng).toFloat() * 24f
            val dy = thrBaseY + sin(dAng).toFloat() * 20f
            cabPaint.color = if (dStep / 4f <= thrFrac + 0.05f && phys.getThrottleNotch() > 0) Color.parseColor("#2EE68A") else Color.parseColor("#35495E")
            canvas.drawCircle(dx, dy, 2.2f, cabPaint)
        }
        cabStrokePaint.strokeWidth = 5.5f
        cabStrokePaint.color = Color.parseColor("#B6C6D4")
        canvas.drawLine(thrCx, thrBaseY, thrKnobX, thrKnobY, cabStrokePaint)
        cabPaint.color = if (phys.getThrottleNotch() >= 7) Color.parseColor("#FF9F1C") else Color.parseColor("#FFB300")
        canvas.drawRoundRect(thrKnobX - 11.5f, thrKnobY - 6f, thrKnobX + 11.5f, thrKnobY + 6f, 4f, 4f, cabPaint)

        drawCabGlovedHand(canvas, w * 0.79f, h.toFloat(), thrKnobX, thrKnobY, false)
    }

    private fun drawCabGlovedHand(
        canvas: Canvas,
        shoulderX: Float,
        bottomY: Float,
        gripX: Float,
        gripY: Float,
        isLeftHand: Boolean
    ) {
        // Tailored loco pilot sleeve forearm with crisp navy-blue cuff + silver rank stripe
        cabStrokePaint.strokeWidth = 17f
        cabStrokePaint.strokeCap = Paint.Cap.ROUND
        cabStrokePaint.color = Color.parseColor("#132E4A")
        canvas.drawLine(shoulderX, bottomY, gripX + (if (isLeftHand) -14f else 14f), gripY + 18f, cabStrokePaint)

        // Cuff trim & subtle silver piped edge
        cabStrokePaint.strokeWidth = 14f
        cabStrokePaint.color = Color.parseColor("#21476B")
        canvas.drawLine(
            gripX + (if (isLeftHand) -16f else 16f), gripY + 20f,
            gripX + (if (isLeftHand) -6f else 6f), gripY + 8f, cabStrokePaint
        )
        cabStrokePaint.strokeWidth = 2.2f
        cabStrokePaint.color = Color.parseColor("#64A8D8")
        canvas.drawLine(
            gripX + (if (isLeftHand) -15f else 15f), gripY + 14f,
            gripX + (if (isLeftHand) -7f else 7f), gripY + 10f, cabStrokePaint
        )
        cabStrokePaint.strokeCap = Paint.Cap.BUTT

        // Contoured dark driver glove palm & knuckle highlight gripping lever knob
        cabPaint.color = Color.parseColor("#1D242C")
        canvas.drawCircle(gripX, gripY + 2f, 11f, cabPaint)
        cabPaint.color = Color.parseColor("#35404E")
        canvas.drawCircle(gripX + (if (isLeftHand) 2f else -2f), gripY - 1f, 7f, cabPaint)
        cabPaint.color = Color.parseColor("#546476")
        canvas.drawCircle(gripX, gripY - 3f, 3.2f, cabPaint)
    }

    private fun drawSkyAndCelestial(
        canvas: Canvas,
        w: Int,
        h: Int,
        nightFactor: Float,
        phys: TrainPhysics,
        cfg: LevelConfig
    ) {
        skyPaint.shader = skyShader
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), skyPaint)
        skyPaint.shader = null

        if (nightFactor > 0.35f && graphicsQuality >= 1) {
            weatherPaint.color = Color.WHITE
            weatherPaint.alpha = (220 * min(1f, (nightFactor - 0.35f) / 0.5f)).toInt()
            for (st in stars) {
                canvas.drawCircle(st[0] * w, st[1] * h, st[2], weatherPaint)
            }
            weatherPaint.alpha = 255
        }

        if (realLifeVisuals && cfg.weather != WeatherType.STORM) {
            val sunX = w * 0.80f
            val sunY = h * (0.18f + nightFactor * 0.08f)
            val coreColor = if (nightFactor > 0.55f) Color.parseColor("#E8F2FF") else Color.parseColor("#FFF8DC")
            drawRadialGlow(canvas, if (nightFactor > 0.55f) moonGlowShader else sunGlowShader, sunX, sunY, 95f)
            weatherPaint.color = coreColor
            canvas.drawCircle(sunX, sunY, if (nightFactor > 0.55f) 22f else 28f, weatherPaint)
        }

        if (realLifeVisuals && graphicsQuality >= 1) {
            var cloudCol = blendColors(Color.argb(175, 255, 255, 255), Color.argb(90, 45, 65, 90), nightFactor)
            if (cfg.weather == WeatherType.RAIN || cfg.weather == WeatherType.STORM) {
                cloudCol = Color.argb(170, 95, 110, 125)
            }
            weatherPaint.color = cloudCol
            for (c in clouds) {
                var cx = ((c[0] * w) - (phys.getPositionMeters() * c[3] * 0.9f)) % (w + 260f)
                if (cx < -160f) cx += (w + 260f)
                val cy = c[1] * h
                val r = c[2]
                canvas.drawCircle(cx, cy, r * 0.52f, weatherPaint)
                canvas.drawCircle(cx + r * 0.42f, cy - r * 0.12f, r * 0.42f, weatherPaint)
                canvas.drawCircle(cx - r * 0.40f, cy + r * 0.06f, r * 0.36f, weatherPaint)
            }
        }
    }

    private fun drawParallaxLandscape(
        canvas: Canvas,
        w: Int,
        h: Int,
        baseTrackY: Float,
        worldPos: Float,
        nightFactor: Float,
        leftPx: Float,
        rightPx: Float,
        cfg: LevelConfig
    ) {
        val isSnow = cfg.theme == SceneryTheme.SNOW_HIMALAYA
        val isForest = cfg.theme == SceneryTheme.FOREST_GHAT
        val farPeak = blendColors(
            if (isSnow) Color.parseColor("#E3EEF5") else Color.parseColor("#9DBFD4"),
            Color.parseColor("#112133"), nightFactor * 0.82f
        )
        val midPeak = blendColors(
            if (isSnow) Color.parseColor("#B5CAD8") else if (isForest) Color.parseColor("#4B7365") else Color.parseColor("#769CB3"),
            Color.parseColor("#0B1826"), nightFactor * 0.84f
        )
        val nearHill = blendColors(
            when {
                cfg.theme == SceneryTheme.DESERT -> Color.parseColor("#C2A16B")
                isSnow -> Color.parseColor("#D5E4EE")
                isForest -> Color.parseColor("#355E3A")
                else -> Color.parseColor("#547849")
            },
            Color.parseColor("#0D1C12"), nightFactor * 0.82f
        )

        drawSmoothRidge(canvas, leftPx, rightPx, baseTrackY + 28f, worldPos * 0.8f, h * 0.36f, 0.0045f, farPeak, hillPaintFar)
        drawSmoothRidge(canvas, leftPx, rightPx, baseTrackY + 28f, worldPos * 1.9f, h * 0.23f, 0.0075f, midPeak, hillPaintNear)
        if (realLifeVisuals) {
            drawSmoothRidge(canvas, leftPx, rightPx, baseTrackY + 28f, worldPos * 3.4f, h * 0.12f, 0.011f, nearHill, accentPaint)
        }

        if (isForest && realLifeVisuals) {
            val wfSpan = (rightPx - leftPx) + 300f
            var wfX = leftPx + ((w * 0.34f - (worldPos * 2.1f)) % wfSpan)
            if (wfX < leftPx - 80f) wfX += wfSpan
            val wfH = h * 0.21f
            shaderMatrix.reset()
            shaderMatrix.setScale(1f, wfH)
            shaderMatrix.postTranslate(0f, baseTrackY - wfH)
            waterfallShader.setLocalMatrix(shaderMatrix)
            accentPaint.shader = waterfallShader
            canvas.drawRect(wfX, baseTrackY - wfH, wfX + 22f, baseTrackY, accentPaint)
            accentPaint.shader = null
        }

        if (realLifeVisuals && graphicsQuality >= 1) {
            val pylonStep = 440f
            var pShift = (worldPos * PIXELS_PER_METER * 0.35f) % pylonStep
            if (pShift < 0f) pShift += pylonStep
            val firstPylon = floor((leftPx / pylonStep).toDouble()).toFloat() * pylonStep - pShift
            darkPaint.color = blendColors(Color.parseColor("#6D8091"), Color.parseColor("#1C2733"), nightFactor * 0.75f)
            darkPaint.strokeWidth = 2f
            var x = firstPylon
            while (x < rightPx + pylonStep) {
                val py = baseTrackY - 12f
                if (cfg.theme == SceneryTheme.URBAN) {
                    canvas.drawRect(x, py - 115f, x + 55f, py, darkPaint)
                    canvas.drawRect(x + 68f, py - 145f, x + 132f, py, darkPaint)
                } else {
                    canvas.drawLine(x - 10f, py, x - 3f, py - 95f, darkPaint)
                    canvas.drawLine(x + 10f, py, x + 3f, py - 95f, darkPaint)
                    canvas.drawLine(x - 18f, py - 72f, x + 18f, py - 72f, darkPaint)
                    canvas.drawLine(x - 14f, py - 52f, x + 14f, py - 52f, darkPaint)
                }
                x += pylonStep
            }
        }

        if (graphicsQuality >= 1) {
            val treeStep = 240f
            var treeShift = (worldPos * PIXELS_PER_METER * 0.55f) % treeStep
            if (treeShift < 0f) treeShift += treeStep
            val firstTree = floor((leftPx / treeStep).toDouble()).toFloat() * treeStep - treeShift

            val canopyDark = blendColors(Color.parseColor("#244A27"), Color.parseColor("#0A1A0C"), nightFactor * 0.80f)
            val canopyMid = blendColors(Color.parseColor("#3B6E38"), Color.parseColor("#112815"), nightFactor * 0.80f)
            val canopyLit = blendColors(
                if (cfg.theme == SceneryTheme.DESERT) Color.parseColor("#8CA14A")
                else if (isSnow) Color.parseColor("#DCEBF4") else Color.parseColor("#619442"),
                Color.parseColor("#163018"), nightFactor * 0.80f
            )
            val trunkCol = blendColors(Color.parseColor("#543A28"), Color.parseColor("#1A120C"), nightFactor * 0.75f)

            var tx = firstTree
            while (tx < rightPx + treeStep) {
                val treeBaseY = baseTrackY - 4f

                if (cfg.theme == SceneryTheme.COASTAL) {
                    darkPaint.color = trunkCol
                    darkPaint.strokeWidth = 7f
                    canvas.drawLine(tx, treeBaseY + 12f, tx + 14f, treeBaseY - 105f, darkPaint)
                    accentPaint.color = canopyMid
                    accentPaint.strokeWidth = 5f
                    var a = -60
                    while (a <= 60) {
                        val rad = Math.toRadians((a - 90).toDouble())
                        canvas.drawLine(
                            tx + 14f, treeBaseY - 105f,
                            tx + 14f + sin(rad).toFloat() * 44f,
                            treeBaseY - 105f + cos(rad).toFloat() * 24f + 16f, accentPaint
                        )
                        a += 30
                    }
                } else {
                    darkPaint.color = trunkCol
                    canvas.drawRect(tx - 5f, treeBaseY - 72f, tx + 5f, treeBaseY + 18f, darkPaint)
                    for (layer in 0 until 4) {
                        val ly = treeBaseY - 46f - layer * 34f
                        val halfW = 46f - layer * 8f
                        pinePath.reset()
                        pinePath.moveTo(tx, ly - 48f)
                        pinePath.lineTo(tx - halfW, ly)
                        pinePath.lineTo(tx + halfW, ly)
                        pinePath.close()
                        accentPaint.color = if (layer % 2 == 0) canopyDark else canopyMid
                        canvas.drawPath(pinePath, accentPaint)
                    }
                }

                val rx = tx + 118f
                darkPaint.color = trunkCol
                canvas.drawRect(rx - 6f, treeBaseY - 64f, rx + 6f, treeBaseY + 18f, darkPaint)
                accentPaint.color = canopyDark
                canvas.drawCircle(rx + 6f, treeBaseY - 76f, 46f, accentPaint)
                accentPaint.color = canopyMid
                canvas.drawCircle(rx - 10f, treeBaseY - 88f, 38f, accentPaint)
                canvas.drawCircle(rx + 22f, treeBaseY - 84f, 34f, accentPaint)
                accentPaint.color = canopyLit
                canvas.drawCircle(rx - 14f, treeBaseY - 98f, 26f, accentPaint)

                tx += treeStep
            }
        }
    }

    private fun drawSmoothRidge(
        canvas: Canvas,
        leftPx: Float,
        rightPx: Float,
        baseY: Float,
        scroll: Float,
        maxH: Float,
        freq: Float,
        color: Int,
        p: Paint
    ) {
        p.color = color
        mountainPath.reset()
        mountainPath.moveTo(leftPx, baseY)
        var x = leftPx
        while (x <= rightPx + 32f) {
            val wx = x + scroll
            val yOff = (sin((wx * freq).toDouble()) * 0.55 +
                cos((wx * freq * 2.13).toDouble()) * 0.30 +
                sin((wx * freq * 0.47).toDouble()) * 0.15).toFloat()
            val py = baseY - (maxH * (0.52f + 0.42f * yOff))
            mountainPath.lineTo(x, py)
            x += 32f
        }
        mountainPath.lineTo(rightPx + 32f, baseY)
        mountainPath.close()
        canvas.drawPath(mountainPath, p)
    }

    private fun drawSlopedTrackAndCatenary(
        canvas: Canvas,
        h: Int,
        camLeft: Float,
        leftPx: Float,
        rightPx: Float,
        bottomPx: Float,
        nightFactor: Float,
        cfg: LevelConfig,
        activeTrain: Train
    ) {
        val grassEdge = blendColors(
            if (cfg.theme == SceneryTheme.SNOW_HIMALAYA) Color.parseColor("#EEF5FA") else Color.parseColor("#4F7337"),
            Color.parseColor("#0F1B0B"), nightFactor * 0.80f
        )

        embankmentPath.reset()
        embankmentPath.moveTo(leftPx, bottomPx)
        var sx = leftPx
        while (sx <= rightPx + 40f) {
            val m = camLeft + (sx / PIXELS_PER_METER)
            embankmentPath.lineTo(sx, getTrackScreenY(m, h) + 8f)
            sx += 40f
        }
        embankmentPath.lineTo(rightPx + 40f, bottomPx)
        embankmentPath.close()
        groundPaint.shader = embankmentShader
        canvas.drawPath(embankmentPath, groundPaint)
        groundPaint.shader = null

        sleeperPaint.color = blendColors(Color.parseColor("#6D7175"), Color.parseColor("#1D2024"), nightFactor * 0.78f)
        ballastPaint.color = blendColors(Color.parseColor("#4C4F52"), Color.parseColor("#14171A"), nightFactor * 0.78f)
        ballastPaint.strokeWidth = 18f

        var prevX = leftPx
        var prevY = getTrackScreenY(camLeft + leftPx / PIXELS_PER_METER, h)
        sx = leftPx + 32f
        while (sx <= rightPx + 32f) {
            val ty = getTrackScreenY(camLeft + (sx / PIXELS_PER_METER), h)
            canvas.drawLine(prevX, prevY + 9f, sx, ty + 9f, ballastPaint)
            accentPaint.color = grassEdge
            accentPaint.strokeWidth = 4f
            canvas.drawLine(prevX, prevY + 18f, sx, ty + 18f, accentPaint)
            prevX = sx
            prevY = ty
            sx += 32f
        }

        val sleeperSpacing = 15.5f
        var shiftPx = (camLeft * PIXELS_PER_METER) % sleeperSpacing
        if (shiftPx < 0f) shiftPx += sleeperSpacing
        val firstSleeper = floor((leftPx / sleeperSpacing).toDouble()).toFloat() * sleeperSpacing - shiftPx
        val clipCol = blendColors(Color.parseColor("#24292E"), Color.parseColor("#0B0D10"), nightFactor * 0.75f)
        var slX = firstSleeper
        while (slX < rightPx + sleeperSpacing) {
            val ty = getTrackScreenY(camLeft + (slX / PIXELS_PER_METER), h)
            canvas.drawRect(slX, ty + 2f, slX + 8.5f, ty + 11f, sleeperPaint)
            darkPaint.color = clipCol
            canvas.drawRect(slX + 2f, ty + 1f, slX + 6.5f, ty + 4f, darkPaint)
            slX += sleeperSpacing
        }

        railPaint.color = blendColors(Color.parseColor("#444C54"), Color.parseColor("#181D22"), nightFactor * 0.7f)
        railPaint.strokeWidth = 6f
        prevX = leftPx
        prevY = getTrackScreenY(camLeft + leftPx / PIXELS_PER_METER, h)
        sx = leftPx + 32f
        while (sx <= rightPx + 32f) {
            val ty = getTrackScreenY(camLeft + (sx / PIXELS_PER_METER), h)
            canvas.drawLine(prevX, prevY + 1f, sx, ty + 1f, railPaint)
            prevX = sx
            prevY = ty
            sx += 32f
        }

        railPaint.color = if (highContrast) Color.WHITE else blendColors(
            Color.parseColor("#DDE6EE"), Color.parseColor("#6E7E8C"), nightFactor * 0.65f
        )
        railPaint.strokeWidth = 2.6f
        prevX = leftPx
        prevY = getTrackScreenY(camLeft + leftPx / PIXELS_PER_METER, h)
        sx = leftPx + 32f
        while (sx <= rightPx + 32f) {
            val ty = getTrackScreenY(camLeft + (sx / PIXELS_PER_METER), h)
            canvas.drawLine(prevX, prevY - 1f, sx, ty - 1f, railPaint)
            prevX = sx
            prevY = ty
            sx += 32f
        }

        // Parallel background track for oncoming train crossings (always visible)
        railPaint.color = blendColors(Color.parseColor("#6B7785"), Color.parseColor("#242C34"), nightFactor * 0.72f)
        railPaint.strokeWidth = 2.4f
        prevX = leftPx
        prevY = getTrackScreenY(camLeft + leftPx / PIXELS_PER_METER, h) - 16f
        sx = leftPx + 40f
        while (sx <= rightPx + 40f) {
            val ty = getTrackScreenY(camLeft + (sx / PIXELS_PER_METER), h) - 16f
            canvas.drawLine(prevX, prevY, sx, ty, railPaint)
            canvas.drawLine(prevX, prevY - 4f, sx, ty - 4f, railPaint)
            prevX = sx
            prevY = ty
            sx += 40f
        }

        if (activeTrain.isElectric) {
            mastPaint.color = blendColors(Color.parseColor("#556675"), Color.parseColor("#1B242D"), nightFactor * 0.65f)
            mastPaint.strokeWidth = 4.5f
            wirePaint.color = blendColors(Color.parseColor("#8FA3B5"), Color.parseColor("#354554"), nightFactor * 0.6f)

            prevX = leftPx
            prevY = getTrackScreenY(camLeft + leftPx / PIXELS_PER_METER, h)
            sx = leftPx + 32f
            while (sx <= rightPx + 32f) {
                val ty = getTrackScreenY(camLeft + sx / PIXELS_PER_METER, h)
                wirePaint.strokeWidth = 1.9f
                canvas.drawLine(prevX, prevY - 122f, sx, ty - 122f, wirePaint)
                wirePaint.strokeWidth = 1.3f
                canvas.drawLine(prevX, prevY - 140f, sx, ty - 140f, wirePaint)
                prevX = sx
                prevY = ty
                sx += 32f
            }

            val mastStepPx = 310f
            var mastShift = (camLeft * PIXELS_PER_METER) % mastStepPx
            if (mastShift < 0f) mastShift += mastStepPx
            val firstMast = floor((leftPx / mastStepPx).toDouble()).toFloat() * mastStepPx - mastShift

            var mx = firstMast
            while (mx < rightPx + mastStepPx) {
                val ty = getTrackScreenY(camLeft + mx / PIXELS_PER_METER, h)
                val contactY = ty - 122f
                val messengerY = ty - 140f
                canvas.drawLine(mx, ty + 4f, mx, messengerY - 14f, mastPaint)
                canvas.drawLine(mx, messengerY - 10f, mx + 26f, contactY, mastPaint)
                canvas.drawLine(mx, contactY - 4f, mx + 26f, contactY, mastPaint)
                if (realLifeVisuals) {
                    wirePaint.strokeWidth = 1.2f
                    var dx = 62f
                    while (dx < mastStepPx) {
                        val dty = getTrackScreenY(camLeft + (mx + dx) / PIXELS_PER_METER, h)
                        canvas.drawLine(mx + dx, dty - 140f, mx + dx, dty - 122f, wirePaint)
                        dx += 62f
                    }
                }
                mx += mastStepPx
            }
        }

        if (realLifeVisuals && graphicsQuality >= 1) {
            val fgStep = 175f
            val worldTrackPx = camLeft * PIXELS_PER_METER
            var fgShift = (worldTrackPx * 1.18f) % fgStep
            if (fgShift < 0f) fgShift += fgStep
            val firstPost = floor((leftPx / fgStep).toDouble()).toFloat() * fgStep - fgShift
            darkPaint.color = blendColors(Color.parseColor("#3E4A56"), Color.parseColor("#11161B"), nightFactor * 0.8f)
            var fx = firstPost
            while (fx < rightPx + fgStep) {
                val ty = getTrackScreenY(camLeft + fx / PIXELS_PER_METER, h)
                canvas.drawRect(fx - 2f, ty + 24f, fx + 2f, ty + 44f, darkPaint)
                fx += fgStep
            }
        }
    }

    private fun drawKmPosts(canvas: Canvas, camLeft: Float, h: Int, leftPx: Float, rightPx: Float, nightFactor: Float) {
        if (!realLifeVisuals) return
        val firstKm = floor(((camLeft + leftPx / PIXELS_PER_METER) / 250f).toDouble()).toFloat() * 250f
        val endM = camLeft + (rightPx / PIXELS_PER_METER) + 50f
        var m = firstKm
        while (m < endM) {
            if (m >= 50f) {
                val sx = (m - camLeft) * PIXELS_PER_METER
                if (sx >= leftPx - 40f && sx <= rightPx + 40f) {
                    val ty = getTrackScreenY(m, h)
                    boardPaint.color = blendColors(Color.parseColor("#F5C400"), Color.parseColor("#6E5908"), nightFactor * 0.65f)
                    canvas.drawRect(sx - 10f, ty - 28f, sx + 10f, ty + 4f, boardPaint)
                    textPaint.color = Color.BLACK
                    textPaint.textAlign = Paint.Align.CENTER
                    textPaint.textSize = 10f
                    textPaint.isFakeBoldText = true
                    canvas.drawText(String.format(Locale.US, "%.1f", m / 1000f), sx, ty - 10f, textPaint)
                }
            }
            m += 250f
        }
    }

    private fun drawBridge(
        canvas: Canvas,
        bridge: SceneryStructure,
        camLeft: Float,
        h: Int,
        leftPx: Float,
        rightPx: Float,
        bottomPx: Float,
        nightFactor: Float
    ) {
        val x1 = (bridge.startMeters - camLeft) * PIXELS_PER_METER
        val x2 = (bridge.endMeters - camLeft) * PIXELS_PER_METER
        if (x2 < leftPx - 100f || x1 > rightPx + 100f) return

        val midTrackY = getTrackScreenY((bridge.startMeters + bridge.endMeters) * 0.5f, h)
        darkPaint.color = blendColors(Color.parseColor("#13567D"), Color.parseColor("#061824"), nightFactor * 0.8f)
        canvas.drawRect(x1, midTrackY + 28f, x2, bottomPx, darkPaint)

        boardPaint.color = blendColors(Color.parseColor("#757D85"), Color.parseColor("#23282E"), nightFactor * 0.7f)
        darkPaint.color = blendColors(Color.parseColor("#3E4A56"), Color.parseColor("#161C22"), nightFactor * 0.7f)
        darkPaint.strokeWidth = 5.5f

        var px = x1
        while (px < x2) {
            val segEnd = min(x2, px + 72f)
            val ty1 = getTrackScreenY(camLeft + px / PIXELS_PER_METER, h)
            val ty2 = getTrackScreenY(camLeft + segEnd / PIXELS_PER_METER, h)
            val tyMid = (ty1 + ty2) * 0.5f

            canvas.drawRect(px - 8f, ty1 + 14f, px + 8f, bottomPx, boardPaint)
            canvas.drawLine(px, ty1 + 12f, segEnd, ty2 + 12f, boardPaint)
            canvas.drawLine(px, ty1 - 64f, segEnd, ty2 - 64f, darkPaint)
            canvas.drawLine(px, ty1 + 6f, (px + segEnd) * 0.5f, tyMid - 64f, darkPaint)
            canvas.drawLine((px + segEnd) * 0.5f, tyMid - 64f, segEnd, ty2 + 6f, darkPaint)
            canvas.drawLine((px + segEnd) * 0.5f, tyMid - 64f, (px + segEnd) * 0.5f, tyMid + 6f, darkPaint)
            px += 72f
        }
    }

    private fun drawTunnelBack(canvas: Canvas, tunnel: SceneryStructure, camLeft: Float, h: Int, leftPx: Float, rightPx: Float) {
        val x1 = (tunnel.startMeters - camLeft) * PIXELS_PER_METER
        val x2 = (tunnel.endMeters - camLeft) * PIXELS_PER_METER
        if (x2 < leftPx - 100f || x1 > rightPx + 100f) return
        val ty1 = getTrackScreenY(tunnel.startMeters, h)
        val ty2 = getTrackScreenY(tunnel.endMeters, h)
        val topY = min(ty1, ty2) - 134f
        val botY = max(ty1, ty2) + 12f
        darkPaint.color = Color.parseColor("#0A1016")
        canvas.drawRect(x1, topY, x2, botY, darkPaint)

        // Vaulted concrete ribs & warm orange bulkhead wall lamps visible in interior bore
        val ribStepPx = 120f
        var rx = max(x1 + 60f, leftPx - ribStepPx)
        val endRx = min(x2 - 40f, rightPx + ribStepPx)
        darkPaint.color = Color.parseColor("#17212C")
        while (rx <= endRx) {
            canvas.drawRect(rx - 5f, topY + 6f, rx + 5f, botY - 8f, darkPaint)
            drawRadialGlow(canvas, lampGlowShader, rx, topY + 34f, 38f)
            signalPaint.color = Color.parseColor("#FFBE55")
            canvas.drawCircle(rx, topY + 34f, 3.2f, signalPaint)
            rx += ribStepPx
        }
    }

    private fun drawTunnelFront(
        canvas: Canvas,
        tunnel: SceneryStructure,
        camLeft: Float,
        h: Int,
        leftPx: Float,
        rightPx: Float,
        nightFactor: Float
    ) {
        val x1 = (tunnel.startMeters - camLeft) * PIXELS_PER_METER
        val x2 = (tunnel.endMeters - camLeft) * PIXELS_PER_METER
        if (x2 < leftPx - 100f || x1 > rightPx + 100f) return
        val ty1 = getTrackScreenY(tunnel.startMeters, h)
        val ty2 = getTrackScreenY(tunnel.endMeters, h)

        // Arched green/rocky hillside mountain silhouette covering the tunnel vault
        hillPaintNear.color = blendColors(Color.parseColor("#354438"), Color.parseColor("#101712"), nightFactor * 0.78f)
        embankmentPath.reset()
        embankmentPath.moveTo(x1 - 36f, ty1 - 115f)
        embankmentPath.quadTo((x1 + x2) * 0.5f, min(ty1, ty2) - 245f, x2 + 36f, ty2 - 115f)
        embankmentPath.lineTo(x2 + 24f, ty2 - 108f)
        embankmentPath.lineTo(x1 - 24f, ty1 - 108f)
        embankmentPath.close()
        canvas.drawPath(embankmentPath, hillPaintNear)

        // Stone Masonry Portal Coping Columns + Arched Keystones at Both Mouths
        boardPaint.color = blendColors(Color.parseColor("#6A747E"), Color.parseColor("#1E242B"), nightFactor * 0.75f)
        canvas.drawRoundRect(x1 - 16f, ty1 - 142f, x1 + 14f, ty1 + 10f, 5f, 5f, boardPaint)
        canvas.drawRoundRect(x2 - 14f, ty2 - 142f, x2 + 16f, ty2 + 10f, 5f, 5f, boardPaint)
        accentPaint.color = blendColors(Color.parseColor("#8D99A4"), Color.parseColor("#2A323B"), nightFactor * 0.75f)
        canvas.drawRect(x1 - 18f, ty1 - 144f, x1 + 16f, ty1 - 130f, accentPaint)
        canvas.drawRect(x2 - 16f, ty2 - 144f, x2 + 18f, ty2 - 130f, accentPaint)
    }

    private fun drawStation(
        canvas: Canvas,
        st: StationFeature,
        camLeft: Float,
        trackY: Float,
        leftPx: Float,
        rightPx: Float,
        nightFactor: Float
    ) {
        val xStart = (st.startMeters - camLeft) * PIXELS_PER_METER
        val xStop = (st.stopTargetMeters - camLeft) * PIXELS_PER_METER
        val xEnd = xStart + (st.lengthMeters * PIXELS_PER_METER)
        if (xEnd < leftPx - 150f || xStart > rightPx + 150f) return

        val platColor = blendColors(Color.parseColor("#9DA4AB"), Color.parseColor("#2A323B"), nightFactor * 0.70f)
        boardPaint.color = platColor
        canvas.drawRect(xStart, trackY - 26f, xEnd, trackY + 2f, boardPaint)
        accentPaint.color = Color.parseColor("#F5B700")
        canvas.drawRect(xStart, trackY - 26f, xEnd, trackY - 21f, accentPaint)

        darkPaint.color = blendColors(Color.parseColor("#233E57"), Color.parseColor("#101D29"), nightFactor * 0.7f)
        val shedCenter = (xStart + xEnd) * 0.5f
        canvas.drawRect(shedCenter - 280f, trackY - 132f, shedCenter + 280f, trackY - 114f, darkPaint)
        var px = shedCenter - 245f
        while (px <= shedCenter + 245f) {
            canvas.drawRect(px - 4.5f, trackY - 114f, px + 4.5f, trackY - 26f, darkPaint)
            if (nightFactor > 0.30f) {
                drawRadialGlow(canvas, lampGlowShader, px, trackY - 110f, 62f)
            }
            px += 122f
        }

        if (realLifeVisuals) {
            darkPaint.color = blendColors(Color.parseColor("#2E4052"), Color.parseColor("#0D151D"), nightFactor * 0.7f)
            var wx = shedCenter - 190f
            while (wx <= shedCenter + 190f) {
                canvas.drawCircle(wx, trackY - 56f, 4.5f, darkPaint)
                canvas.drawRect(wx - 4f, trackY - 51f, wx + 4f, trackY - 26f, darkPaint)
                wx += 58f
            }
        }

        boardPaint.color = Color.parseColor("#F5C400")
        tempRect.set(shedCenter - 135f, trackY - 106f, shedCenter + 135f, trackY - 64f)
        canvas.drawRoundRect(tempRect, 5f, 5f, boardPaint)
        darkPaint.style = Paint.Style.STROKE
        darkPaint.strokeWidth = 3f
        darkPaint.color = Color.BLACK
        canvas.drawRoundRect(tempRect, 5f, 5f, darkPaint)
        darkPaint.style = Paint.Style.FILL

        textPaint.color = Color.BLACK
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 21f
        textPaint.isFakeBoldText = true
        canvas.drawText("${st.name.uppercase(Locale.US)} (${st.code})", shedCenter, trackY - 78f, textPaint)

        signalPaint.color = if (st.visited) Color.parseColor("#27966A") else Color.parseColor("#FF9F1C")
        canvas.drawRect(xStop - 4f, trackY - 78f, xStop + 4f, trackY - 26f, signalPaint)
        tempRect.set(xStop - 30f, trackY - 102f, xStop + 30f, trackY - 74f)
        canvas.drawRoundRect(tempRect, 5f, 5f, signalPaint)
        textPaint.color = Color.parseColor("#081827")
        textPaint.textSize = 15f
        canvas.drawText(if (st.visited) "OK" else "STOP", xStop, trackY - 82f, textPaint)
    }

    private fun drawCrossing(
        canvas: Canvas,
        crossing: SceneryStructure,
        camLeft: Float,
        trackY: Float,
        leftPx: Float,
        rightPx: Float,
        worldPos: Float,
        nightFactor: Float
    ) {
        val x = (crossing.startMeters - camLeft) * PIXELS_PER_METER
        if (x < leftPx - 210f || x > rightPx + 210f) return

        // Wide asphalt road apron spanning both foreground & parallel tracks + dashes
        darkPaint.color = blendColors(Color.parseColor("#353A40"), Color.parseColor("#131619"), nightFactor * 0.72f)
        canvas.drawRect(x - 68f, trackY - 24f, x + 68f, trackY + 128f, darkPaint)
        boardPaint.color = blendColors(Color.parseColor("#E6ECF2"), Color.parseColor("#546270"), nightFactor * 0.70f)
        canvas.drawRect(x - 3f, trackY + 14f, x + 3f, trackY + 42f, boardPaint)
        canvas.drawRect(x - 3f, trackY + 58f, x + 3f, trackY + 90f, boardPaint)
        // Yellow/White stop lines before tracks
        signalPaint.color = blendColors(Color.parseColor("#FFD166"), Color.parseColor("#6E581A"), nightFactor * 0.70f)
        canvas.drawRect(x - 68f, trackY + 4f, x - 63f, trackY + 120f, signalPaint)
        canvas.drawRect(x + 63f, trackY + 4f, x + 68f, trackY + 120f, signalPaint)

        // Cream Gatekeeper "PHATAK" Cabin beside crossing
        accentPaint.color = blendColors(Color.parseColor("#DCC8A4"), Color.parseColor("#2A241C"), nightFactor * 0.75f)
        canvas.drawRect(x + 76f, trackY - 62f, x + 130f, trackY - 16f, accentPaint)
        signalPaint.color = blendColors(Color.parseColor("#B84A39"), Color.parseColor("#3B1812"), nightFactor * 0.72f)
        canvas.drawRect(x + 72f, trackY - 70f, x + 134f, trackY - 60f, signalPaint)
        windowPaint.color = if (nightFactor > 0.3f) Color.parseColor("#FFE082") else Color.parseColor("#8AC4E8")
        canvas.drawRect(x + 86f, trackY - 50f, x + 108f, trackY - 32f, windowPaint)

        val trainNear = abs(crossing.startMeters - worldPos) < 250f
        boardPaint.color = Color.parseColor("#F4F7FA")
        canvas.drawRect(x - 76f, trackY - 72f, x - 69f, trackY, boardPaint)
        canvas.drawRect(x + 64f, trackY - 72f, x + 71f, trackY, boardPaint)

        // Crossbuck "X" Railway Warning Board
        signalPaint.color = Color.parseColor("#FFD166")
        signalPaint.strokeWidth = 3.5f
        canvas.drawLine(x - 82f, trackY - 66f, x - 63f, trackY - 50f, signalPaint)
        canvas.drawLine(x - 82f, trackY - 50f, x - 63f, trackY - 66f, signalPaint)

        // Yellow-and-Red striped crossing barrier arms + waiting traffic on both sides
        if (trainNear) {
            signalPaint.color = Color.parseColor("#FFD166")
            signalPaint.strokeWidth = 6f
            canvas.drawLine(x - 72f, trackY - 34f, x + 65f, trackY - 34f, signalPaint)
            signalPaint.color = Color.parseColor("#E34D4D")
            canvas.drawLine(x - 52f, trackY - 34f, x - 20f, trackY - 34f, signalPaint)
            canvas.drawLine(x + 12f, trackY - 34f, x + 44f, trackY - 34f, signalPaint)

            val blink = ((signalBlinkTimer * 5.2f).toInt() and 1) == 0
            val flashX = if (blink) x - 72f else x + 67f
            drawRadialGlow(canvas, sigRedGlowShader, flashX, trackY - 76f, 24f)
            signalPaint.color = Color.parseColor("#FF3B3B")
            canvas.drawCircle(flashX, trackY - 76f, 7f, signalPaint)

            // Waiting Car + Auto-Rickshaw on LEFT road lane
            accentPaint.color = blendColors(Color.parseColor("#F59E0B"), Color.parseColor("#543A08"), nightFactor * 0.72f)
            tempRect.set(x - 134f, trackY + 12f, x - 80f, trackY + 38f)
            canvas.drawRoundRect(tempRect, 6f, 6f, accentPaint)
            windowPaint.color = Color.parseColor("#9AD4F5")
            canvas.drawRoundRect(x - 120f, trackY + 16f, x - 92f, trackY + 28f, 3f, 3f, windowPaint)

            darkPaint.color = blendColors(Color.parseColor("#182026"), Color.parseColor("#0A0D10"), nightFactor * 0.70f)
            tempRect.set(x - 178f, trackY + 15f, x - 142f, trackY + 38f)
            canvas.drawRoundRect(tempRect, 5f, 5f, darkPaint)
            signalPaint.color = blendColors(Color.parseColor("#FACC15"), Color.parseColor("#6B5808"), nightFactor * 0.70f)
            canvas.drawRect(x - 174f, trackY + 26f, x - 146f, trackY + 35f, signalPaint)

            // Waiting Blue Indian Truck on RIGHT road lane
            accentPaint.color = blendColors(Color.parseColor("#2563EB"), Color.parseColor("#102960"), nightFactor * 0.72f)
            tempRect.set(x + 82f, trackY + 14f, x + 152f, trackY + 46f)
            canvas.drawRoundRect(tempRect, 5f, 5f, accentPaint)
            windowPaint.color = Color.parseColor("#BFDBFE")
            canvas.drawRect(x + 86f, trackY + 18f, x + 104f, trackY + 30f, windowPaint)

            if (nightFactor > 0.30f) {
                boardPaint.color = Color.parseColor("#FFF8B0")
                canvas.drawCircle(x - 80f, trackY + 26f, 4f, boardPaint)
                canvas.drawCircle(x + 82f, trackY + 30f, 4.5f, boardPaint)
            }
        } else {
            signalPaint.color = Color.parseColor("#E34D4D")
            signalPaint.strokeWidth = 6f
            canvas.drawLine(x - 72f, trackY - 34f, x - 34f, trackY - 94f, signalPaint)
            canvas.drawLine(x + 67f, trackY - 34f, x + 32f, trackY - 94f, signalPaint)
        }
    }

    private fun drawSignalsAndSpeedBoards(
        canvas: Canvas,
        camLeft: Float,
        h: Int,
        leftPx: Float,
        rightPx: Float,
        track: WorldTrack
    ) {
        for (zone in track.speedZones) {
            val sx = (zone.startMeters - camLeft) * PIXELS_PER_METER
            if (sx < leftPx - 60f || sx > rightPx + 60f) continue
            val trackY = getTrackScreenY(zone.startMeters, h)

            darkPaint.color = Color.parseColor("#A9BAC8")
            canvas.drawRect(sx - 2.5f, trackY - 64f, sx + 2.5f, trackY, darkPaint)
            boardPaint.color = Color.parseColor("#FFD166")
            canvas.drawCircle(sx, trackY - 76f, 17f, boardPaint)
            darkPaint.style = Paint.Style.STROKE
            darkPaint.strokeWidth = 2.5f
            darkPaint.color = Color.BLACK
            canvas.drawCircle(sx, trackY - 76f, 17f, darkPaint)
            darkPaint.style = Paint.Style.FILL
            textPaint.color = Color.BLACK
            textPaint.textSize = 14f
            textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(zone.limitKmh.toString(), sx, trackY - 71f, textPaint)
        }

        for (sig in track.signals) {
            val sx = (sig.positionMeters - camLeft) * PIXELS_PER_METER
            if (sx < leftPx - 80f || sx > rightPx + 80f) continue
            val trackY = getTrackScreenY(sig.positionMeters, h)

            darkPaint.color = Color.parseColor("#434E59")
            canvas.drawRect(sx - 4f, trackY - 110f, sx + 4f, trackY, darkPaint)
            boardPaint.color = Color.parseColor("#E0E6EB")
            var sy = trackY - 95f
            while (sy < trackY - 12f) {
                canvas.drawRect(sx - 4f, sy, sx + 4f, sy + 10f, boardPaint)
                sy += 24f
            }

            darkPaint.color = Color.parseColor("#111921")
            tempRect.set(sx - 13f, trackY - 158f, sx + 13f, trackY - 96f)
            canvas.drawRoundRect(tempRect, 8f, 8f, darkPaint)

            val redCol = if (sig.aspect == SignalAspect.RED) Color.parseColor("#FF3B3B") else Color.parseColor("#3B1414")
            val yelCol = if (sig.aspect == SignalAspect.YELLOW || sig.aspect == SignalAspect.DOUBLE_YELLOW) Color.parseColor("#FF9F1C") else Color.parseColor("#3B2B10")
            val grnCol = if (sig.aspect == SignalAspect.GREEN) Color.parseColor("#2EE68A") else Color.parseColor("#113B26")

            signalPaint.color = redCol
            canvas.drawCircle(sx, trackY - 143f, 6.5f, signalPaint)
            signalPaint.color = yelCol
            canvas.drawCircle(sx, trackY - 127f, 6.5f, signalPaint)
            signalPaint.color = grnCol
            canvas.drawCircle(sx, trackY - 111f, 6.5f, signalPaint)

            if (realLifeVisuals) {
                val activeY = when (sig.aspect) {
                    SignalAspect.RED -> trackY - 143f
                    SignalAspect.GREEN -> trackY - 111f
                    else -> trackY - 127f
                }
                val sg = when (sig.aspect) {
                    SignalAspect.RED -> sigRedGlowShader
                    SignalAspect.GREEN -> sigGreenGlowShader
                    else -> sigAmberGlowShader
                }
                drawRadialGlow(canvas, sg, sx, activeY, 26f)
            }
        }
    }

    private fun drawSoftShadow(canvas: Canvas, cx: Float, cy: Float, halfW: Float, halfH: Float) {
        shaderMatrix.reset()
        shaderMatrix.setScale(halfW, halfH)
        shaderMatrix.postTranslate(cx, cy)
        softShadowShader.setLocalMatrix(shaderMatrix)
        shadowPaint.shader = softShadowShader
        tempRect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        canvas.drawOval(tempRect, shadowPaint)
        shadowPaint.shader = null
    }

    private fun drawTrainConsist(
        canvas: Canvas,
        locoFrontX: Float,
        camLeft: Float,
        h: Int,
        nightFactor: Float,
        insideTunnel: Boolean,
        worldLeftPx: Float,
        phys: TrainPhysics,
        activeTrain: Train
    ) {
        val locoWidth = 285f
        val locoHeight = 78f
        val locoLeft = locoFrontX - locoWidth
        val wheelRadius = 14f
        val bodyBottom = -wheelRadius * 1.45f
        val bodyTop = bodyBottom - locoHeight
        val speedFrac = min(1f, phys.getSpeedKmh() / 110f)
        val stripe = activeTrain.getLiveryStripe(trainLiveryIndex)

        val tenderOffset = if (activeTrain.isSteam) 138f else 0f
        val coachWidth = 232f
        val coachGap = 13f
        for (i in 1..activeTrain.coachCount) {
            val cRight = locoLeft - tenderOffset - coachGap - ((i - 1) * (coachWidth + coachGap))
            val cLeft = cRight - coachWidth
            if (cRight < worldLeftPx - 80f) break

            val rearBogieX = cLeft + 50f
            val frontBogieX = cRight - 50f
            val yRear = getTrackScreenY(camLeft + (rearBogieX / PIXELS_PER_METER), h)
            val yFront = getTrackScreenY(camLeft + (frontBogieX / PIXELS_PER_METER), h)
            val carMidX = (cLeft + cRight) * 0.5f
            val carTrackY = (yRear + yFront) * 0.5f
            val carSlopeDeg = max(
                -MAX_TRACK_SLOPE_DEG,
                min(MAX_TRACK_SLOPE_DEG, Math.toDegrees(atan2((yFront - yRear).toDouble(), (frontBogieX - rearBogieX).toDouble())).toFloat())
            )

            val vibY = if (realLifeVisuals && phys.getSpeedKmh() > 10f) sin(dynamicCycleTime * 26f + i * 0.9f) * (1.15f * speedFrac) else 0f
            val swayDeg = if (realLifeVisuals && phys.getSpeedKmh() > 15f) cos(dynamicCycleTime * 8.2f + i * 1.1f) * (0.24f * speedFrac) else 0f

            val lLeft = cLeft - carMidX
            val lRight = cRight - carMidX

            canvas.save()
            canvas.translate(carMidX, carTrackY)
            canvas.rotate(carSlopeDeg)

            drawSoftShadow(canvas, 0f, 2f, coachWidth * 0.50f, 6.5f)
            drawBogieAssembly(canvas, lLeft + 26f, lLeft + 74f, -wheelRadius, wheelRadius, phys)
            drawBogieAssembly(canvas, lRight - 74f, lRight - 26f, -wheelRadius, wheelRadius, phys)

            canvas.translate(0f, vibY)
            canvas.rotate(swayDeg)

            darkPaint.color = Color.parseColor("#1B2127")
            canvas.drawRect(lRight - 3f, bodyTop + 14f, lRight + coachGap + 3f, bodyBottom - 8f, darkPaint)
            canvas.drawRect(lRight - 1f, bodyBottom - 16f, lRight + coachGap + 1f, bodyBottom - 9f, darkPaint)

            if (activeTrain.isCargo) {
                drawFreightWagon(canvas, lLeft, lRight, bodyTop, bodyBottom, i)
            } else {
                drawPassengerCoach(canvas, lLeft, lRight, bodyTop, bodyBottom, nightFactor, insideTunnel, i == activeTrain.coachCount, phys, activeTrain)
            }
            canvas.restore()
        }

        if (activeTrain.isSteam) {
            drawSteamLocomotive(canvas, locoFrontX, locoLeft, camLeft, h, bodyTop, bodyBottom, speedFrac, nightFactor, insideTunnel, phys, activeTrain)
            return
        }

        val locoRearBogieX = locoLeft + 58f
        val locoFrontBogieX = locoFrontX - 68f
        val yLocoRear = getTrackScreenY(camLeft + (locoRearBogieX / PIXELS_PER_METER), h)
        val yLocoFront = getTrackScreenY(camLeft + (locoFrontBogieX / PIXELS_PER_METER), h)
        val locoMidX = (locoRearBogieX + locoFrontBogieX) * 0.5f
        val locoTrackY = (yLocoRear + yLocoFront) * 0.5f
        val locoSlopeDeg = max(
            -MAX_TRACK_SLOPE_DEG,
            min(MAX_TRACK_SLOPE_DEG, Math.toDegrees(atan2((yLocoFront - yLocoRear).toDouble(), (locoFrontBogieX - locoRearBogieX).toDouble())).toFloat())
        )

        val locoVibY = if (realLifeVisuals && phys.getSpeedKmh() > 10f) sin(dynamicCycleTime * 28f) * (1.25f * speedFrac) else 0f
        val locoSwayDeg = if (realLifeVisuals && phys.getSpeedKmh() > 15f) cos(dynamicCycleTime * 9.0f) * (0.25f * speedFrac) else 0f

        val lLeft = locoLeft - locoMidX
        val lFront = locoFrontX - locoMidX

        canvas.save()
        canvas.translate(locoMidX, locoTrackY)
        canvas.rotate(locoSlopeDeg)

        drawSoftShadow(canvas, (lLeft + lFront) * 0.5f, 2f, locoWidth * 0.53f, 7.5f)

        val wy = -wheelRadius
        val isShunter = activeTrain.id == "wds6_shunter"
        drawBogieAssembly(canvas, lLeft + 24f, lLeft + 92f, wy, wheelRadius, phys)
        if (!isShunter) drawSingleWheel(canvas, lLeft + 58f, wy, wheelRadius, phys)
        drawBogieAssembly(canvas, lFront - 102f, lFront - 34f, wy, wheelRadius, phys)
        if (!isShunter) drawSingleWheel(canvas, lFront - 68f, wy, wheelRadius, phys)

        canvas.translate(0f, locoVibY)
        canvas.rotate(locoSwayDeg)

        darkPaint.color = Color.parseColor("#181D22")
        canvas.drawRect(lLeft - 4f, bodyBottom - 5f, lFront + 4f, bodyBottom + 7f, darkPaint)
        canvas.drawRect(lLeft + 104f, bodyBottom + 2f, lFront - 112f, bodyBottom + 13f, darkPaint)

        // Heavy red / yellow chevron cowcatcher rail guard
        nosePath.reset()
        nosePath.moveTo(lFront - 2f, bodyBottom + 2f)
        nosePath.lineTo(lFront + 14f, -3f - locoVibY)
        nosePath.lineTo(lFront - 6f, -3f - locoVibY)
        nosePath.close()
        accentPaint.color = if (activeTrain.id == "wds6_shunter") Color.parseColor("#FACC15") else Color.parseColor("#DC2626")
        canvas.drawPath(nosePath, accentPaint)

        val secCol = activeTrain.secondaryColor
        val isWap7 = activeTrain.id == "wap7_electric" || activeTrain.id == "rajdhani_lhb"
        val isAeroNose = activeTrain.id in setOf("shatabdi_superfast", "tejas_express", "amrit_bharat")
        val isSingleArmPanto = isWap7 || isAeroNose || activeTrain.id == "vande_premium"

        trainPaint.shader = locoBodyShader
        when (activeTrain.id) {
            "vande_premium" -> {
                tempRect.set(lLeft, bodyTop + 4f, lFront - 46f, bodyBottom)
                canvas.drawRoundRect(tempRect, 8f, 8f, trainPaint)
                nosePath.reset()
                nosePath.moveTo(lFront - 52f, bodyTop + 4f)
                nosePath.quadTo(lFront - 6f, bodyTop + 13f, lFront + 18f, bodyBottom - 3f)
                nosePath.lineTo(lFront - 52f, bodyBottom)
                nosePath.close()
                canvas.drawPath(nosePath, trainPaint)
            }
            "wds6_shunter" -> {
                // Tall inset shunter cab + long low ventilated engine bonnet
                tempRect.set(lLeft + 10f, bodyTop - 4f, lLeft + 94f, bodyBottom)
                canvas.drawRoundRect(tempRect, 5f, 5f, trainPaint)
                tempRect.set(lLeft + 88f, bodyTop + 26f, lFront - 4f, bodyBottom)
                canvas.drawRoundRect(tempRect, 4f, 4f, trainPaint)
            }
            "wdm3a_diesel" -> {
                // ALCO WDM-3A: long rear radiator hood + tall raised cab + short front nose
                tempRect.set(lLeft, bodyTop + 12f, lFront - 92f, bodyBottom)
                canvas.drawRoundRect(tempRect, 5f, 5f, trainPaint)
                tempRect.set(lFront - 96f, bodyTop - 6f, lFront - 40f, bodyBottom)
                canvas.drawRoundRect(tempRect, 5f, 5f, trainPaint)
                tempRect.set(lFront - 46f, bodyTop + 18f, lFront, bodyBottom)
                canvas.drawRoundRect(tempRect, 5f, 5f, trainPaint)
            }
            "wdg4g_ge" -> {
                // GE WDG-4G Evolution: wide sloped front cab + stepped long hood
                tempRect.set(lLeft, bodyTop + 14f, lFront - 76f, bodyBottom)
                canvas.drawRoundRect(tempRect, 4f, 4f, trainPaint)
                tempRect.set(lFront - 80f, bodyTop - 2f, lFront - 18f, bodyBottom)
                canvas.drawRoundRect(tempRect, 6f, 6f, trainPaint)
                nosePath.reset()
                nosePath.moveTo(lFront - 22f, bodyTop - 2f)
                nosePath.lineTo(lFront + 4f, bodyTop + 26f)
                nosePath.lineTo(lFront + 4f, bodyBottom)
                nosePath.lineTo(lFront - 22f, bodyBottom)
                nosePath.close()
                canvas.drawPath(nosePath, trainPaint)
            }
            "emu_suburban" -> {
                // Flat-faced Mumbai Local Motorman Coach flush with coaches
                tempRect.set(lLeft, bodyTop + 3f, lFront + 2f, bodyBottom)
                canvas.drawRoundRect(tempRect, 5f, 5f, trainPaint)
            }
            else -> {
                if (isAeroNose) {
                    // Tapered symmetric WAP-5 / Tejas / Amrit Bharat aerodynamic nose
                    tempRect.set(lLeft + 14f, bodyTop + 2f, lFront - 18f, bodyBottom)
                    canvas.drawRoundRect(tempRect, 8f, 8f, trainPaint)
                    nosePath.reset()
                    nosePath.moveTo(lFront - 24f, bodyTop + 2f)
                    nosePath.lineTo(lFront + 8f, bodyTop + 32f)
                    nosePath.lineTo(lFront + 8f, bodyBottom)
                    nosePath.lineTo(lFront - 24f, bodyBottom)
                    nosePath.close()
                    canvas.drawPath(nosePath, trainPaint)
                    nosePath.reset()
                    nosePath.moveTo(lLeft + 18f, bodyTop + 2f)
                    nosePath.lineTo(lLeft - 4f, bodyTop + 32f)
                    nosePath.lineTo(lLeft - 4f, bodyBottom)
                    nosePath.lineTo(lLeft + 18f, bodyBottom)
                    nosePath.close()
                    canvas.drawPath(nosePath, trainPaint)
                } else {
                    tempRect.set(lLeft, bodyTop, lFront - 10f, bodyBottom)
                    canvas.drawRoundRect(tempRect, 7f, 7f, trainPaint)
                    nosePath.reset()
                    nosePath.moveTo(lFront - 16f, bodyTop)
                    nosePath.lineTo(lFront + 2f, bodyTop + 24f)
                    nosePath.lineTo(lFront + 3f, bodyBottom)
                    nosePath.lineTo(lFront - 16f, bodyBottom)
                    nosePath.close()
                    canvas.drawPath(nosePath, trainPaint)
                }
            }
        }
        trainPaint.shader = null

        shaderMatrix.reset()
        shaderMatrix.setTranslate(0f, bodyTop)
        roofHighlightShader.setLocalMatrix(shaderMatrix)
        accentPaint.shader = roofHighlightShader
        canvas.drawRect(lLeft + 12f, bodyTop + 2f, lFront - 32f, bodyTop + 9f, accentPaint)
        accentPaint.shader = null

        // Class-authentic liveries, grilles, vents, skirts & windows
        when (activeTrain.id) {
            "vande_premium" -> {
                // Full-length aerodynamic lower skirt covering bogies + Vande saffron/navy swept flash
                darkPaint.color = Color.parseColor("#0F233A")
                canvas.drawRect(lLeft + 4f, bodyBottom - 9f, lFront - 6f, bodyBottom + 6f, darkPaint)
                nosePath.reset()
                nosePath.moveTo(lLeft + 4f, bodyBottom - 16f)
                nosePath.lineTo(lFront - 18f, bodyBottom - 16f)
                nosePath.lineTo(lFront + 12f, bodyBottom - 6f)
                nosePath.lineTo(lLeft + 4f, bodyBottom - 9f)
                nosePath.close()
                accentPaint.color = secCol
                canvas.drawPath(nosePath, accentPaint)

                // Wraparound black cockpit visor + continuous panoramic passenger glass strip
                nosePath.reset()
                nosePath.moveTo(lFront - 58f, bodyTop + 12f)
                nosePath.lineTo(lFront - 20f, bodyTop + 12f)
                nosePath.lineTo(lFront + 4f, bodyTop + 42f)
                nosePath.lineTo(lFront - 58f, bodyTop + 42f)
                nosePath.close()
                darkPaint.color = Color.parseColor("#0E1A26")
                canvas.drawPath(nosePath, darkPaint)
                darkPaint.color = Color.parseColor("#182838")
                canvas.drawRect(lLeft + 8f, bodyTop + 13f, lFront - 66f, bodyTop + 40f, darkPaint)
                windowPaint.color = if (nightFactor > 0.4f || insideTunnel) Color.parseColor("#FFE082") else Color.parseColor("#88D4F7")
                canvas.drawRect(lLeft + 12f, bodyTop + 16f, lFront - 68f, bodyTop + 35f, windowPaint)
            }

            "wds6_shunter" -> {
                darkPaint.color = Color.parseColor("#1E2832")
                canvas.drawRoundRect(lLeft + 4f, bodyTop - 8f, lLeft + 100f, bodyTop - 1f, 3f, 3f, darkPaint)
                // Side louvered doors on engine bonnet + black/yellow hazard zebra apron
                darkPaint.color = Color.argb(135, 10, 15, 22)
                var sx = lLeft + 102f
                while (sx < lFront - 20f) {
                    canvas.drawRect(sx, bodyTop + 32f, sx + 9f, bodyBottom - 14f, darkPaint)
                    sx += 18f
                }
                accentPaint.color = Color.parseColor("#FACC15")
                canvas.drawRect(lLeft + 6f, bodyBottom - 10f, lFront, bodyBottom - 2f, accentPaint)
                darkPaint.color = Color.parseColor("#14191F")
                var zx = lLeft + 14f
                while (zx < lFront - 12f) {
                    canvas.drawRect(zx, bodyBottom - 10f, zx + 12f, bodyBottom - 2f, darkPaint)
                    zx += 28f
                }
                windowPaint.color = if (nightFactor > 0.4f || insideTunnel) Color.parseColor("#FFE082") else Color.parseColor("#8AC4E8")
                canvas.drawRoundRect(lLeft + 24f, bodyTop + 4f, lLeft + 76f, bodyTop + 24f, 2f, 2f, windowPaint)
            }

            "wdm3a_diesel" -> {
                // Cream V-belt + dark exhaust stack + rear honeycomb radiator + deck rail
                accentPaint.color = secCol
                canvas.drawRect(lLeft + 2f, bodyTop + 32f, lFront - 2f, bodyTop + 44f, accentPaint)
                accentPaint.color = stripe
                canvas.drawRect(lLeft + 2f, bodyBottom - 12f, lFront - 2f, bodyBottom - 4f, accentPaint)
                darkPaint.color = Color.parseColor("#1D232A")
                canvas.drawRect(lFront - 134f, bodyTop + 2f, lFront - 116f, bodyTop + 14f, darkPaint)
                canvas.drawRect(lLeft + 12f, bodyTop + 18f, lLeft + 52f, bodyTop + 31f, darkPaint)
                windowPaint.color = if (nightFactor > 0.45f || insideTunnel) Color.parseColor("#FFE082") else Color.parseColor("#7EBEE8")
                canvas.drawRoundRect(lFront - 86f, bodyTop + 3f, lFront - 50f, bodyTop + 24f, 2.5f, 2.5f, windowPaint)
            }

            "wdg4g_ge" -> {
                // Iconic GE flared rear dynamic-brake wings overhang & dark louver grille bay
                darkPaint.color = secCol
                canvas.drawRoundRect(lLeft - 3f, bodyTop + 6f, lLeft + 84f, bodyTop + 20f, 3f, 3f, darkPaint)
                canvas.drawRect(lLeft + 16f, bodyTop + 26f, lFront - 92f, bodyBottom - 15f, darkPaint)
                accentPaint.color = stripe
                canvas.drawRect(lLeft + 2f, bodyBottom - 12f, lFront + 2f, bodyBottom - 4f, accentPaint)
                windowPaint.color = if (nightFactor > 0.45f || insideTunnel) Color.parseColor("#FFE082") else Color.parseColor("#7EBEE8")
                canvas.drawRoundRect(lFront - 66f, bodyTop + 6f, lFront - 28f, bodyTop + 26f, 2.5f, 2.5f, windowPaint)
            }

            "emu_suburban" -> {
                // Mumbai suburban purple/saffron bands + amber LED route board + wide sliding commuter doors
                accentPaint.color = secCol
                canvas.drawRect(lLeft + 2f, bodyTop + 38f, lFront, bodyTop + 56f, accentPaint)
                accentPaint.color = stripe
                canvas.drawRect(lLeft + 2f, bodyTop + 32f, lFront, bodyTop + 38f, accentPaint)
                boardPaint.color = Color.parseColor("#FFB300")
                canvas.drawRect(lFront - 32f, bodyTop + 6f, lFront - 4f, bodyTop + 12f, boardPaint)
                darkPaint.color = Color.parseColor("#18222D")
                canvas.drawRect(lFront - 34f, bodyTop + 14f, lFront - 6f, bodyTop + 32f, darkPaint)
                canvas.drawRect(lLeft + 46f, bodyTop + 16f, lLeft + 74f, bodyBottom - 3f, darkPaint)
                canvas.drawRect(lLeft + 142f, bodyTop + 16f, lLeft + 170f, bodyBottom - 3f, darkPaint)
                windowPaint.color = if (nightFactor > 0.4f || insideTunnel) Color.parseColor("#FFE082") else Color.parseColor("#8AC4E8")
                canvas.drawRect(lLeft + 14f, bodyTop + 16f, lLeft + 40f, bodyTop + 31f, windowPaint)
                canvas.drawRect(lLeft + 84f, bodyTop + 16f, lLeft + 132f, bodyTop + 31f, windowPaint)
            }

            else -> {
                if (isWap7) {
                    // Authentic WAP-7 / Rajdhani crimson red cab ends on white body + central crest
                    accentPaint.color = secCol
                    canvas.drawRect(lLeft + 2f, bodyTop + 2f, lLeft + 48f, bodyBottom - 9f, accentPaint)
                    canvas.drawRect(lFront - 52f, bodyTop + 2f, lFront - 6f, bodyBottom - 9f, accentPaint)
                    accentPaint.color = stripe
                    canvas.drawRect(lLeft + 2f, bodyBottom - 16f, lFront, bodyBottom - 9f, accentPaint)
                } else {
                    accentPaint.color = secCol
                    canvas.drawRect(lLeft + 4f, bodyTop + 44f, lFront - 4f, bodyTop + 58f, accentPaint)
                    accentPaint.color = stripe
                    canvas.drawRect(lLeft + 4f, bodyBottom - 14f, lFront, bodyBottom - 7f, accentPaint)
                }

                darkPaint.color = Color.parseColor("#24292F")
                canvas.drawRect(lLeft + 14f, bodyTop - 5f, lFront - 72f, bodyTop + 3f, darkPaint)

                darkPaint.color = Color.argb(115, 12, 18, 26)
                var lx = lLeft + 56f
                while (lx < lFront - 86f) {
                    canvas.drawRect(lx, bodyTop + 14f, lx + 11f, bodyTop + 34f, darkPaint)
                    lx += 18f
                }

                val winL = lFront - 74f
                val winR = lFront - 32f
                val winT = bodyTop + 6f
                val winB = bodyTop + 28f
                darkPaint.color = Color.parseColor("#111922")
                canvas.drawRoundRect(winL - 1.5f, winT - 1.5f, winR + 1.5f, winB + 1.5f, 3.5f, 3.5f, darkPaint)
                windowPaint.color = if (nightFactor > 0.45f || insideTunnel) Color.parseColor("#6BA6CC") else Color.parseColor("#2C4558")
                canvas.drawRoundRect(winL, winT, winR, winB, 2.5f, 2.5f, windowPaint)
                darkPaint.color = Color.parseColor("#0D131A")
                canvas.drawCircle(lFront - 49f, bodyTop + 17f, 4.2f, darkPaint)
                canvas.drawRect(lFront - 54f, bodyTop + 21f, lFront - 44f, bodyTop + 28f, darkPaint)
            }
        }

        railPaint.color = Color.parseColor("#CBD5E0")
        railPaint.strokeWidth = 2.0f
        canvas.drawLine(lLeft + 6f, bodyBottom - 26f, lFront - 8f, bodyBottom - 26f, railPaint)

        textPaint.color = Color.WHITE
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 12f
        textPaint.isFakeBoldText = true
        canvas.drawText(activeTrain.locoCode, lFront - 140f, bodyBottom - 28f, textPaint)

        if (activeTrain.isElectric) {
            darkPaint.color = Color.parseColor("#D5E0EB")
            darkPaint.strokeWidth = 3f
            val pBaseX = lFront - 116f
            val wireY = -122f - locoVibY
            val midY = (bodyTop + wireY) * 0.5f
            if (isSingleArmPanto) {
                canvas.drawLine(pBaseX - 18f, bodyTop, pBaseX + 16f, midY, darkPaint)
                canvas.drawLine(pBaseX + 16f, midY, pBaseX - 4f, wireY, darkPaint)
            } else {
                canvas.drawLine(pBaseX - 10f, bodyTop, pBaseX + 14f, midY, darkPaint)
                canvas.drawLine(pBaseX + 14f, midY, pBaseX - 6f, wireY, darkPaint)
                canvas.drawLine(pBaseX + 8f, bodyTop, pBaseX - 14f, midY, darkPaint)
                canvas.drawLine(pBaseX - 14f, midY, pBaseX + 4f, wireY, darkPaint)
            }
            canvas.drawLine(pBaseX - 20f, wireY, pBaseX + 10f, wireY, darkPaint)

            if (pantographSparkTimer > 0f) {
                drawRadialGlow(canvas, sparkGlowShader, pBaseX - 4f, wireY, 24f)
            }
        }

        if (nightFactor > 0.45f || insideTunnel) {
            accentPaint.color = if (headlightsOn) Color.parseColor("#FFF8B0") else Color.argb(135, 255, 200, 110)
            canvas.drawCircle(lFront + 2f, bodyBottom - 22f, if (headlightsOn) 6.5f else 3.5f, accentPaint)
        }
        if (headlightsOn) {
            accentPaint.color = Color.parseColor("#FFF8B0")
            canvas.drawCircle(lFront + 2f, bodyBottom - 22f, 6.5f, accentPaint)
            lightPath.reset()
            lightPath.moveTo(lFront + 4f, bodyBottom - 22f)
            lightPath.lineTo(lFront + 430f, bodyBottom - 115f)
            lightPath.lineTo(lFront + 430f, bodyBottom + 32f)
            lightPath.close()
            shaderMatrix.reset()
            shaderMatrix.setTranslate(lFront + 4f, 0f)
            locoHeadlightShader.setLocalMatrix(shaderMatrix)
            lightConePaint.shader = locoHeadlightShader
            canvas.drawPath(lightPath, lightConePaint)
            lightConePaint.shader = null
        }
        canvas.restore()
    }

    private fun drawSteamLocomotive(
        canvas: Canvas,
        locoFrontX: Float,
        locoLeft: Float,
        camLeft: Float,
        h: Int,
        bodyTop: Float,
        bodyBottom: Float,
        speedFrac: Float,
        nightFactor: Float,
        insideTunnel: Boolean,
        phys: TrainPhysics,
        activeTrain: Train
    ) {
        val tenderRight = locoLeft - 8f
        val tenderLeft = tenderRight - 124f
        val tRearBogieX = tenderLeft + 33f
        val tFrontBogieX = tenderRight - 33f
        val yTRear = getTrackScreenY(camLeft + tRearBogieX / PIXELS_PER_METER, h)
        val yTFront = getTrackScreenY(camLeft + tFrontBogieX / PIXELS_PER_METER, h)
        val tenderMidX = (tenderLeft + tenderRight) * 0.5f
        val tenderTrackY = (yTRear + yTFront) * 0.5f
        val tenderAngle = max(
            -MAX_TRACK_SLOPE_DEG,
            min(MAX_TRACK_SLOPE_DEG, Math.toDegrees(atan2((yTFront - yTRear).toDouble(), (tFrontBogieX - tRearBogieX).toDouble())).toFloat())
        )
        val tenderVibY = if (realLifeVisuals && phys.getSpeedKmh() > 10f) sin(dynamicCycleTime * 27f + 0.5f) * (1.1f * speedFrac) else 0f

        val tLeft = tenderLeft - tenderMidX
        val tRight = tenderRight - tenderMidX
        val tenderTop = bodyTop + 14f

        canvas.save()
        canvas.translate(tenderMidX, tenderTrackY)
        canvas.rotate(tenderAngle)
        drawSoftShadow(canvas, 0f, 2f, 64f, 6f)

        val smallR = 10f
        drawBogieAssembly(canvas, tLeft + 20f, tLeft + 46f, -smallR, smallR, phys)
        drawBogieAssembly(canvas, tRight - 46f, tRight - 20f, -smallR, smallR, phys)

        canvas.translate(0f, tenderVibY)
        darkPaint.color = Color.parseColor("#111316")
        canvas.drawArc(tLeft + 10f, tenderTop - 16f, tRight - 10f, tenderTop + 16f, 180f, 180f, true, darkPaint)
        trainPaint.shader = tenderBodyShader
        tempRect.set(tLeft, tenderTop, tRight, bodyBottom)
        canvas.drawRoundRect(tempRect, 4f, 4f, trainPaint)
        trainPaint.shader = null
        accentPaint.color = activeTrain.getLiveryStripe(trainLiveryIndex)
        canvas.drawRect(tLeft + 4f, tenderTop + 4f, tRight - 4f, tenderTop + 8f, accentPaint)
        darkPaint.color = Color.parseColor("#1D2228")
        canvas.drawRect(tRight - 2f, bodyBottom - 16f, tRight + 10f, bodyBottom - 8f, darkPaint)
        canvas.restore()

        val sRearBogieX = locoLeft + 84f
        val sFrontBogieX = locoFrontX - 50f
        val ySRear = getTrackScreenY(camLeft + sRearBogieX / PIXELS_PER_METER, h)
        val ySFront = getTrackScreenY(camLeft + sFrontBogieX / PIXELS_PER_METER, h)
        val sMidX = (sRearBogieX + sFrontBogieX) * 0.5f
        val sTrackY = (ySRear + ySFront) * 0.5f
        val sAngle = max(
            -MAX_TRACK_SLOPE_DEG,
            min(MAX_TRACK_SLOPE_DEG, Math.toDegrees(atan2((ySFront - ySRear).toDouble(), (sFrontBogieX - sRearBogieX).toDouble())).toFloat())
        )
        val sVibY = if (realLifeVisuals && phys.getSpeedKmh() > 10f) sin(dynamicCycleTime * 28f) * (1.2f * speedFrac) else 0f

        val lLeft = locoLeft - sMidX
        val lFront = locoFrontX - sMidX

        canvas.save()
        canvas.translate(sMidX, sTrackY)
        canvas.rotate(sAngle)
        drawSoftShadow(canvas, (lLeft + lFront) * 0.5f, 2f, 148f, 7.5f)

        drawSingleWheel(canvas, lFront - 66f, -smallR, smallR, phys)
        drawSingleWheel(canvas, lFront - 34f, -smallR, smallR, phys)

        val driveR = 19.5f
        val driveY = -driveR
        val driveXs = if (activeTrain.id == "steam_giant") {
            floatArrayOf(lLeft + 26f, lLeft + 68f, lLeft + 110f, lLeft + 152f)
        } else {
            floatArrayOf(lLeft + 34f, lLeft + 84f, lLeft + 134f)
        }
        for (dx in driveXs) {
            drawSpokedDriveWheel(canvas, dx, driveY, driveR, phys)
        }

        val boilerTop = bodyTop + 6f
        val boilerBot = bodyBottom - 16f
        val ang = phys.getWheelAngleRad()
        val crankOffX = cos(ang.toDouble()).toFloat() * (driveR * 0.48f)
        val crankOffY = sin(ang.toDouble()).toFloat() * (driveR * 0.48f)
        val firstPinX = driveXs[0] + crankOffX
        val lastPinX = driveXs[driveXs.size - 1] + crankOffX
        val pinY = driveY + crankOffY

        railPaint.color = Color.parseColor("#D5DFE8")
        railPaint.strokeWidth = 4.5f
        canvas.drawLine(firstPinX, pinY, lastPinX, pinY, railPaint)
        canvas.drawLine(lastPinX, pinY, lFront - 50f, boilerBot + 15f + sVibY, railPaint)
        accentPaint.color = Color.parseColor("#9BAAB8")
        for (dx in driveXs) {
            canvas.drawCircle(dx + crankOffX, pinY, 4f, accentPaint)
        }

        canvas.translate(0f, sVibY)

        val cabRight = lLeft + 66f
        trainPaint.shader = steamCabShader
        tempRect.set(lLeft, bodyTop - 8f, cabRight, bodyBottom)
        canvas.drawRoundRect(tempRect, 5f, 5f, trainPaint)
        trainPaint.shader = null

        darkPaint.color = Color.parseColor("#181B1F")
        canvas.drawRoundRect(lLeft - 6f, bodyTop - 13f, cabRight + 4f, bodyTop - 5f, 3f, 3f, darkPaint)
        windowPaint.color = if (nightFactor > 0.45f || insideTunnel) Color.parseColor("#FFE082") else Color.parseColor("#35556B")
        canvas.drawRoundRect(lLeft + 12f, bodyTop + 2f, lLeft + 34f, bodyTop + 22f, 2f, 2f, windowPaint)
        canvas.drawRoundRect(lLeft + 38f, bodyTop + 2f, lLeft + 58f, bodyTop + 22f, 2f, 2f, windowPaint)
        darkPaint.color = Color.parseColor("#0D131A")
        canvas.drawCircle(lLeft + 47f, bodyTop + 12f, 3.8f, darkPaint)
        canvas.drawRect(lLeft + 43f, bodyTop + 16f, lLeft + 51f, bodyTop + 22f, darkPaint)
        boardPaint.color = Color.parseColor("#F5C400")
        canvas.drawRoundRect(lLeft + 16f, bodyTop + 32f, lLeft + 52f, bodyTop + 46f, 3f, 3f, boardPaint)

        val smokeboxStart = lFront - 96f
        val boilerFront = lFront - 20f
        trainPaint.shader = steamBoilerShader
        tempRect.set(cabRight - 4f, boilerTop, smokeboxStart + 4f, boilerBot)
        canvas.drawRect(tempRect, trainPaint)
        trainPaint.shader = null

        shaderMatrix.reset()
        shaderMatrix.setTranslate(0f, boilerTop)
        roofHighlightShader.setLocalMatrix(shaderMatrix)
        accentPaint.shader = roofHighlightShader
        canvas.drawRect(cabRight, boilerTop, boilerFront - 2f, boilerTop + 5f, accentPaint)
        accentPaint.shader = null

        val sbColor = activeTrain.secondaryColor
        trainPaint.shader = steamSmokeboxShader
        tempRect.set(smokeboxStart, boilerTop, boilerFront, boilerBot)
        canvas.drawRoundRect(tempRect, 6f, 6f, trainPaint)
        trainPaint.shader = null
        if (activeTrain.id == "steam_heritage") {
            // Iconic Indian WP "Silver Star" pointed bullet smokebox cone
            nosePath.reset()
            nosePath.moveTo(boilerFront - 2f, boilerTop + 3f)
            nosePath.lineTo(boilerFront + 17f, (boilerTop + boilerBot) * 0.5f)
            nosePath.lineTo(boilerFront - 2f, boilerBot - 3f)
            nosePath.close()
            accentPaint.color = Color.parseColor("#E2E8F0")
            canvas.drawPath(nosePath, accentPaint)
            accentPaint.color = Color.parseColor("#DC2626")
            canvas.drawCircle(boilerFront + 6f, (boilerTop + boilerBot) * 0.5f, 4.5f, accentPaint)
        } else {
            accentPaint.color = blendColors(sbColor, Color.BLACK, 0.15f)
            canvas.drawCircle(boilerFront + 1f, (boilerTop + boilerBot) * 0.5f, 11f, accentPaint)
            accentPaint.color = sbColor
            canvas.drawCircle(boilerFront + 6f, (boilerTop + boilerBot) * 0.5f, 5f, accentPaint)
        }

        darkPaint.color = Color.parseColor("#1D2126")
        canvas.drawArc(cabRight + 16f, boilerTop - 16f, cabRight + 50f, boilerTop + 10f, 180f, 180f, true, darkPaint)
        canvas.drawArc(cabRight + 62f, boilerTop - 16f, cabRight + 96f, boilerTop + 10f, 180f, 180f, true, darkPaint)
        accentPaint.color = Color.parseColor("#E0B228")
        canvas.drawArc(cabRight + 22f, boilerTop - 16f, cabRight + 44f, boilerTop - 4f, 180f, 180f, true, accentPaint)
        canvas.drawCircle(smokeboxStart - 16f, boilerTop - 9f, 6.5f, accentPaint)

        boardPaint.color = if (activeTrain.id == "steam_heritage") Color.parseColor("#E2E7EC") else Color.parseColor("#24292E")
        canvas.drawRect(lFront - 74f, boilerTop - 34f, lFront - 58f, boilerTop + 2f, boardPaint)
        darkPaint.color = Color.parseColor("#1A1E22")
        canvas.drawRoundRect(lFront - 77f, boilerTop - 37f, lFront - 55f, boilerTop - 30f, 3f, 3f, darkPaint)

        darkPaint.color = Color.parseColor("#353B42")
        canvas.drawRoundRect(lFront - 44f, boilerTop - 24f, lFront - 24f, boilerTop + 1f, 4f, 4f, darkPaint)
        accentPaint.color = Color.parseColor("#FFF59D")
        canvas.drawCircle(lFront - 23f, boilerTop - 12f, 6.5f, accentPaint)

        railPaint.color = Color.parseColor("#C8D2DC")
        railPaint.strokeWidth = 2.6f
        canvas.drawLine(cabRight, boilerTop + 18f, smokeboxStart + 18f, boilerTop + 18f, railPaint)
        canvas.drawLine(cabRight, boilerTop + 30f, smokeboxStart + 8f, boilerTop + 30f, railPaint)
        darkPaint.color = Color.parseColor("#181C20")
        canvas.drawRect(cabRight - 4f, boilerBot - 2f, boilerFront + 4f, boilerBot + 6f, darkPaint)

        darkPaint.color = Color.parseColor("#1D2228")
        canvas.drawRoundRect(lFront - 88f, boilerBot + 4f, lFront - 44f, bodyBottom + 10f, 5f, 5f, darkPaint)
        boardPaint.color = Color.parseColor("#CFD8E3")
        canvas.drawCircle(lFront - 44f, boilerBot + 15f, 8f, boardPaint)

        val cowColor = if (activeTrain.id == "steam_heritage") Color.parseColor("#B71C1C") else Color.parseColor("#383E45")
        nosePath.reset()
        nosePath.moveTo(boilerFront - 6f, boilerBot + 4f)
        nosePath.lineTo(lFront + 20f, -3f - sVibY)
        nosePath.lineTo(boilerFront - 14f, -3f - sVibY)
        nosePath.close()
        accentPaint.color = cowColor
        canvas.drawPath(nosePath, accentPaint)
        darkPaint.color = Color.argb(120, 0, 0, 0)
        darkPaint.strokeWidth = 2.2f
        for (s in 0 until 4) {
            val bx = boilerFront - 4f + s * 6f
            canvas.drawLine(boilerFront - 6f, boilerBot + 6f, bx, -3f - sVibY, darkPaint)
        }

        if (nightFactor > 0.45f || insideTunnel) {
            accentPaint.color = if (headlightsOn) Color.parseColor("#FFF8B0") else Color.argb(135, 255, 200, 110)
            canvas.drawCircle(lFront - 20f, boilerTop - 12f, if (headlightsOn) 6f else 3.2f, accentPaint)
        }
        if (headlightsOn) {
            lightPath.reset()
            lightPath.moveTo(lFront - 20f, boilerTop - 12f)
            lightPath.lineTo(lFront + 430f, boilerTop - 95f)
            lightPath.lineTo(lFront + 430f, 16f)
            lightPath.close()
            shaderMatrix.reset()
            shaderMatrix.setTranslate(lFront - 20f, 0f)
            steamHeadlightShader.setLocalMatrix(shaderMatrix)
            lightConePaint.shader = steamHeadlightShader
            canvas.drawPath(lightPath, lightConePaint)
            lightConePaint.shader = null
        }
        canvas.restore()
    }

    private fun drawSpokedDriveWheel(canvas: Canvas, cx: Float, cy: Float, r: Float, phys: TrainPhysics) {
        wheelPaint.color = Color.parseColor("#181C20")
        canvas.drawCircle(cx, cy, r, wheelPaint)
        wheelPaint.color = Color.parseColor("#8C99A6")
        canvas.drawCircle(cx, cy, r * 0.78f, wheelPaint)
        wheelPaint.color = Color.parseColor("#14171A")
        canvas.drawCircle(cx, cy, r * 0.68f, wheelPaint)

        val ang = phys.getWheelAngleRad()
        wheelPaint.color = Color.parseColor("#9AA8B5")
        wheelPaint.strokeWidth = 2.0f
        for (s in 0 until 4) {
            val a = ang + s * (Math.PI / 4.0)
            val dx = cos(a).toFloat() * (r * 0.68f)
            val dy = sin(a).toFloat() * (r * 0.68f)
            canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, wheelPaint)
        }
        wheelPaint.color = Color.parseColor("#2D343B")
        canvas.drawCircle(cx, cy, r * 0.25f, wheelPaint)
        wheelPaint.color = Color.parseColor("#CFD8E3")
        canvas.drawCircle(cx, cy, r * 0.12f, wheelPaint)
    }

    private fun drawPassengerCoach(
        canvas: Canvas,
        cLeft: Float,
        cRight: Float,
        bodyTop: Float,
        bodyBottom: Float,
        nightFactor: Float,
        insideTunnel: Boolean,
        isLastCoach: Boolean,
        phys: TrainPhysics,
        activeTrain: Train
    ) {
        val isPanoramic = activeTrain.id == "vande_premium" || activeTrain.id == "tejas_express"
        val isEmu = activeTrain.id == "emu_suburban"
        val isLhb = activeTrain.id in setOf("rajdhani_lhb", "shatabdi_superfast", "amrit_bharat", "wap7_electric")

        trainPaint.shader = coachBodyShader
        tempRect.set(cLeft, bodyTop + 5f, cRight, bodyBottom)
        canvas.drawRoundRect(tempRect, 5f, 5f, trainPaint)
        trainPaint.shader = null

        darkPaint.color = Color.parseColor("#353D45")
        canvas.drawRect(cLeft + 4f, bodyTop + 2f, cRight - 4f, bodyTop + 8f, darkPaint)
        // Roof HVAC AC pods on modern LHB / Vande Bharat coaches
        if (isPanoramic || isLhb) {
            darkPaint.color = Color.parseColor("#2A3642")
            canvas.drawRoundRect(cLeft + 34f, bodyTop - 1f, cLeft + 84f, bodyTop + 5f, 2f, 2f, darkPaint)
            canvas.drawRoundRect(cRight - 84f, bodyTop - 1f, cRight - 34f, bodyTop + 5f, 2f, 2f, darkPaint)
        }
        shaderMatrix.reset()
        shaderMatrix.setTranslate(0f, bodyTop + 2f)
        roofHighlightShader.setLocalMatrix(shaderMatrix)
        accentPaint.shader = roofHighlightShader
        canvas.drawRect(cLeft + 6f, bodyTop + 2f, cRight - 6f, bodyTop + 6f, accentPaint)
        accentPaint.shader = null

        if (activeTrain.id == "vande_premium") {
            // Aerodynamic full lower skirt + swept Vande saffron/navy waist flash
            darkPaint.color = Color.parseColor("#0F233A")
            canvas.drawRect(cLeft + 4f, bodyBottom - 6f, cRight - 4f, bodyBottom + 7f, darkPaint)
            accentPaint.color = activeTrain.secondaryColor
            canvas.drawRect(cLeft + 2f, bodyBottom - 16f, cRight - 2f, bodyBottom - 10f, accentPaint)
        } else {
            darkPaint.color = Color.parseColor("#212830")
            canvas.drawRect(cLeft + 74f, bodyBottom, cRight - 74f, bodyBottom + 8f, darkPaint)
            accentPaint.color = activeTrain.getLiveryStripe(trainLiveryIndex)
            canvas.drawRect(cLeft + 2f, bodyBottom - 16f, cRight - 2f, bodyBottom - 11f, accentPaint)
            if (isLhb) {
                boardPaint.color = Color.parseColor("#CBD5E1")
                canvas.drawRect(cLeft + 4f, bodyTop + 10f, cRight - 4f, bodyTop + 13.5f, boardPaint)
            }
        }

        val winColor = if (nightFactor > 0.35f || insideTunnel) Color.parseColor("#FFE082") else Color.parseColor("#8AC8EC")
        if (isPanoramic) {
            // Continuous fused dark tinted AC glass band (Vande Bharat / Tejas signature)
            darkPaint.color = Color.parseColor("#111C28")
            canvas.drawRoundRect(cLeft + 22f, bodyTop + 14f, cRight - 22f, bodyTop + 37f, 4f, 4f, darkPaint)
            var wx = cLeft + 26f
            while (wx < cRight - 36f) {
                windowPaint.color = winColor
                canvas.drawRect(wx, bodyTop + 16.5f, wx + 22f, bodyTop + 34.5f, windowPaint)
                wx += 26f
            }
        } else {
            var wx = cLeft + 28f
            while (wx < cRight - 36f) {
                if (isEmu && wx in (cLeft + 94f)..(cLeft + 132f)) {
                    wx += 28f
                    continue
                }
                darkPaint.color = Color.parseColor("#161E26")
                canvas.drawRoundRect(wx - 1.5f, bodyTop + 16f, wx + 20.5f, bodyTop + 35f, 3f, 3f, darkPaint)
                windowPaint.color = winColor
                canvas.drawRoundRect(wx, bodyTop + 17.5f, wx + 19f, bodyTop + 33.5f, 2f, 2f, windowPaint)
                shaderMatrix.reset()
                shaderMatrix.setTranslate(wx + 9f, bodyTop + 25f)
                windowGlassShader.setLocalMatrix(shaderMatrix)
                windowPaint.shader = windowGlassShader
                canvas.drawRoundRect(wx, bodyTop + 17.5f, wx + 19f, bodyTop + 33.5f, 2f, 2f, windowPaint)
                windowPaint.shader = null
                wx += 28f
            }
        }

        // Doors (3 sliding doors on Mumbai EMU vs twin end doors on mainliners)
        accentPaint.color = if (phys.isDoorsOpen()) Color.parseColor("#27966A") else Color.parseColor("#1B2A38")
        canvas.drawRect(cLeft + 7f, bodyTop + 15f, cLeft + 20f, bodyBottom - 2f, accentPaint)
        canvas.drawRect(cRight - 20f, bodyTop + 15f, cRight - 7f, bodyBottom - 2f, accentPaint)
        if (isEmu) {
            val midX = (cLeft + cRight) * 0.5f
            canvas.drawRect(midX - 11f, bodyTop + 15f, midX + 11f, bodyBottom - 2f, accentPaint)
        }

        if (isLastCoach) {
            signalPaint.color = Color.parseColor("#FF3B3B")
            canvas.drawCircle(cLeft + 2f, bodyBottom - 22f, 3.5f, signalPaint)
        }
    }

    private fun drawFreightWagon(canvas: Canvas, cLeft: Float, cRight: Float, bodyTop: Float, bodyBottom: Float, idx: Int) {
        when (idx % 3) {
            0 -> {
                // CONCOR Double-Container Flatcar
                darkPaint.color = Color.parseColor("#2A3036")
                canvas.drawRect(cLeft, bodyBottom - 11f, cRight, bodyBottom, darkPaint)
                accentPaint.color = Color.parseColor("#FACC15")
                canvas.drawRect(cLeft + 4f, bodyBottom - 8f, cRight - 4f, bodyBottom - 5.5f, accentPaint)

                val mid = (cLeft + cRight) * 0.5f
                val col1 = if (idx % 2 == 0) Color.parseColor("#1565C0") else Color.parseColor("#C62828")
                val col2 = if (idx % 2 == 0) Color.parseColor("#E65100") else Color.parseColor("#0F766E")
                drawContainerBox(canvas, cLeft + 6f, mid - 4f, bodyTop + 12f, bodyBottom - 11f, col1)
                drawContainerBox(canvas, mid + 4f, cRight - 6f, bodyTop + 12f, bodyBottom - 11f, col2)
            }
            1 -> {
                // Cylindrical IOCL BTPN Fuel Tanker Wagon with top dome hatch & hazard band
                darkPaint.color = Color.parseColor("#252B32")
                canvas.drawRect(cLeft, bodyBottom - 10f, cRight, bodyBottom, darkPaint)
                canvas.drawRect(cLeft + 22f, bodyBottom - 18f, cLeft + 42f, bodyBottom - 9f, darkPaint)
                canvas.drawRect(cRight - 42f, bodyBottom - 18f, cRight - 22f, bodyBottom - 9f, darkPaint)
                trainPaint.color = Color.parseColor("#334155")
                tempRect.set(cLeft + 8f, bodyTop + 16f, cRight - 8f, bodyBottom - 14f)
                canvas.drawRoundRect(tempRect, 22f, 22f, trainPaint)
                accentPaint.color = Color.parseColor("#F97316")
                canvas.drawRect(cLeft + 18f, (bodyTop + 16f + bodyBottom - 14f) * 0.5f - 4f, cRight - 18f, (bodyTop + 16f + bodyBottom - 14f) * 0.5f + 4f, accentPaint)
                darkPaint.color = Color.parseColor("#1E242B")
                canvas.drawRect((cLeft + cRight) * 0.5f - 14f, bodyTop + 10f, (cLeft + cRight) * 0.5f + 14f, bodyTop + 17f, darkPaint)
            }
            else -> {
                // BOXN Steel Coal / Iron-Ore Open Hopper Gondola
                darkPaint.color = Color.parseColor("#1A1D20")
                canvas.drawArc(cLeft + 10f, bodyTop + 10f, cRight - 10f, bodyTop + 34f, 180f, 180f, true, darkPaint)
                trainPaint.color = Color.parseColor("#7D3A2D")
                tempRect.set(cLeft, bodyTop + 20f, cRight, bodyBottom)
                canvas.drawRoundRect(tempRect, 4f, 4f, trainPaint)
                darkPaint.color = Color.parseColor("#3B201A")
                darkPaint.strokeWidth = 2.4f
                var rx = cLeft + 20f
                while (rx < cRight - 14f) {
                    canvas.drawLine(rx, bodyTop + 22f, rx, bodyBottom - 3f, darkPaint)
                    rx += 24f
                }
            }
        }
    }

    private fun drawContainerBox(canvas: Canvas, x1: Float, x2: Float, y1: Float, y2: Float, color: Int) {
        trainPaint.color = color
        tempRect.set(x1, y1, x2, y2)
        canvas.drawRoundRect(tempRect, 3f, 3f, trainPaint)
        darkPaint.color = Color.argb(85, 0, 0, 0)
        darkPaint.strokeWidth = 1.5f
        var cx = x1 + 8f
        while (cx < x2 - 5f) {
            canvas.drawLine(cx, y1 + 3f, cx, y2 - 3f, darkPaint)
            cx += 9f
        }
    }

    private fun drawBogieAssembly(canvas: Canvas, x1: Float, x2: Float, wy: Float, r: Float, phys: TrainPhysics) {
        darkPaint.color = Color.parseColor("#1D2228")
        canvas.drawRect(x1 - r * 0.6f, wy - r * 0.55f, x2 + r * 0.6f, wy + r * 0.15f, darkPaint)
        drawSingleWheel(canvas, x1, wy, r, phys)
        drawSingleWheel(canvas, x2, wy, r, phys)
    }

    private fun drawSingleWheel(canvas: Canvas, cx: Float, cy: Float, r: Float, phys: TrainPhysics) {
        wheelPaint.color = Color.parseColor("#1E2328")
        canvas.drawCircle(cx, cy, r, wheelPaint)
        wheelPaint.color = Color.parseColor("#A5B4C2")
        canvas.drawCircle(cx, cy, r * 0.66f, wheelPaint)

        val ang = phys.getWheelAngleRad()
        wheelPaint.color = Color.parseColor("#1B222A")
        wheelPaint.strokeWidth = 2.3f
        val dx = cos(ang.toDouble()).toFloat() * (r * 0.66f)
        val dy = sin(ang.toDouble()).toFloat() * (r * 0.66f)
        canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, wheelPaint)
        canvas.drawLine(cx - dy, cy + dx, cx + dy, cy - dx, wheelPaint)

        wheelPaint.color = Color.parseColor("#546270")
        canvas.drawCircle(cx, cy, r * 0.24f, wheelPaint)
    }

    private fun updatePassingTrains(dt: Float, pos: Float, phys: TrainPhysics, cfg: LevelConfig) {
        val track = worldTrack
        val inTunnelZone = track?.structures?.any {
            it.type == SceneryStructure.Type.TUNNEL && pos + 320f >= it.startMeters && pos <= it.endMeters
        } ?: false

        if (!inTunnelZone && pos >= nextPassingSpawnMeters && passingTrains.size < 2 && pos + 420f < cfg.totalDistanceMeters - 180f) {
            passingTrainSeed++
            val style = passingTrainSeed % 5
            val pt = when (style) {
                0 -> PassingTrain( // Rajdhani / LHB + WAP-7
                    pos + 350f, 29f,
                    Color.parseColor("#F1F5F9"), Color.parseColor("#D32F2F"), Color.parseColor("#B71C1C"),
                    7, isFreight = false, isElectric = true, isAero = false
                )
                1 -> PassingTrain( // Vande Bharat High-Speed Aero
                    pos + 380f, 36f,
                    Color.parseColor("#EEF4FA"), Color.parseColor("#1D4ED8"), Color.parseColor("#E2E8F0"),
                    8, isFreight = false, isElectric = true, isAero = true
                )
                2 -> PassingTrain( // WDG-4G Heavy Container Freight
                    pos + 340f, 21f,
                    Color.parseColor("#2E5E4E"), Color.parseColor("#F59E0B"), Color.parseColor("#334155"),
                    9, isFreight = true, isElectric = false, isAero = false
                )
                3 -> PassingTrain( // Tejas / Gatimaan Superfast
                    pos + 360f, 32f,
                    Color.parseColor("#E65100"), Color.parseColor("#FACC15"), Color.parseColor("#D97706"),
                    6, isFreight = false, isElectric = true, isAero = false
                )
                else -> PassingTrain( // Humsafar / Duronto Royal Blue
                    pos + 350f, 28f,
                    Color.parseColor("#1E3A8A"), Color.parseColor("#FF9F1C"), Color.parseColor("#1D4ED8"),
                    7, isFreight = false, isElectric = true, isAero = false
                )
            }
            passingTrains.add(pt)
            nextPassingSpawnMeters = pos + 520f + ((passingTrainSeed * 127) % 240)
        }

        val it = passingTrains.iterator()
        while (it.hasNext()) {
            val pt = it.next()
            pt.positionMeters -= pt.speedMps * dt
            val dz = pt.positionMeters - pos
            if (!pt.hornPlayed && dz in 25f..185f) {
                pt.hornPlayed = true
                soundManager?.playPassingTrainHorn(pt.isFreight)
            }
            if (!pt.whooshPlayed && dz in -18f..24f) {
                pt.whooshPlayed = true
                soundManager?.playTrainPassWhoosh(pt.isFreight)
            }
            if (!pt.passedPlayer && dz < -12f) {
                pt.passedPlayer = true
                soundManager?.playWheelClack(max(phys.getSpeedKmh(), 90f))
            }
            if (dz < -240f) {
                it.remove()
            }
        }
    }

    private fun drawPassingTrainsCab(canvas: Canvas, w: Int, h: Int, horizonY: Float, worldPos: Float, nightFactor: Float) {
        for (pt in passingTrains) {
            // Draw back-to-front so leading locomotive & coupled coaches overlap seamlessly without z-fighting
            for (cIdx in pt.coachCount downTo 0) {
                val unitMeters = pt.positionMeters + cIdx * 17.5f
                val dz = unitMeters - worldPos
                val unitLenM = 16.4f
                val dzBack = dz + unitLenM
                if (dz > 395f || dzBack < 1.5f) continue

                val t = if (dz >= 19.5f) {
                    19.5f / dz
                } else {
                    (1.0f + (19.5f - dz) * 0.052f).coerceAtMost(2.85f)
                }
                val tCurve = min(1f, t)
                val yBase = getCabPerspectiveY(t, horizonY, h)
                val cxMain = getCabTrackCenterX(max(worldPos + 19.5f, unitMeters), worldPos, tCurve, w)
                val adjCx = cxMain - (w * 0.36f * t + 6f * t)
                val bodyW = getCabPassingCarWidth(t, w)
                val bodyH = getCabPassingCarHeight(t, w, h)
                val isLoco = (cIdx == 0)

                val rawBody = when {
                    isLoco -> pt.locoColor
                    pt.isFreight && cIdx % 3 == 1 -> Color.parseColor("#C2410C")
                    pt.isFreight && cIdx % 3 == 2 -> Color.parseColor("#0F766E")
                    else -> pt.coachColor
                }
                val bodyCol = blendColors(rawBody, Color.parseColor("#161D24"), nightFactor * 0.65f)
                val sideWallCol = blendColors(rawBody, Color.parseColor("#0D151D"), 0.22f + nightFactor * 0.45f)
                val roofCol = blendColors(Color.parseColor("#B8C7D6"), Color.parseColor("#1C252E"), nightFactor * 0.65f)
                val roofSideCol = blendColors(roofCol, Color.parseColor("#0F1720"), 0.20f)
                val stripeCol = blendColors(pt.stripeColor, Color.parseColor("#2A343E"), nightFactor * 0.55f)
                val frontTop = yBase - bodyH
                val frontBot = yBase - max(2f, 5.5f * t)
                val leftEdge = adjCx - bodyW * 0.5f
                val rightEdge = adjCx + bodyW * 0.5f

                // 3D 1-Point Perspective INNER RIGHT FLANK, Roof Crown Extrusion & Chassis facing viewer's cab
                if (dzBack < 405f) {
                    val tB = if (dzBack >= 19.5f) {
                        19.5f / dzBack
                    } else {
                        (1.0f + (19.5f - dzBack) * 0.052f).coerceAtMost(2.85f)
                    }
                    val tCurveB = min(1f, tB)
                    val yBaseB = getCabPerspectiveY(tB, horizonY, h)
                    val cxMainB = getCabTrackCenterX(max(worldPos + 19.5f, unitMeters + unitLenM), worldPos, tCurveB, w)
                    val adjCxB = cxMainB - (w * 0.36f * tB + 6f * tB)
                    val bodyWB = getCabPassingCarWidth(tB, w)
                    val bodyHB = getCabPassingCarHeight(tB, w, h)
                    val backRight = adjCxB + bodyWB * 0.5f
                    val backLeft = adjCxB - bodyWB * 0.5f
                    val backTop = yBaseB - bodyHB
                    val backBot = yBaseB - max(2f, 5.5f * tB)

                    // Ground shadow beneath unit body on adjacent ballasted trackbed
                    darkPaint.color = Color.argb((125 - 35 * nightFactor).toInt().coerceIn(40, 140), 5, 8, 12)
                    passingDepthPath.reset()
                    passingDepthPath.moveTo(leftEdge - 4f * t, yBase)
                    passingDepthPath.lineTo(rightEdge + 6f * t, yBase)
                    passingDepthPath.lineTo(backRight + 4f * tB, yBaseB)
                    passingDepthPath.lineTo(backLeft - 2f * tB, yBaseB)
                    passingDepthPath.close()
                    canvas.drawPath(passingDepthPath, darkPaint)

                    // Continuous 3D INNER SIDE WALL (rightEdge -> backRight), Roof Cantrail Crown & Underframe Bogies
                    if (backRight > rightEdge - 2f) {
                        // Dark chassis underframe + rotating wheels along side rail
                        darkPaint.color = Color.parseColor("#11171E")
                        passingDepthPath.reset()
                        passingDepthPath.moveTo(rightEdge - bodyW * 0.03f, frontBot)
                        passingDepthPath.lineTo(backRight - bodyWB * 0.03f, backBot)
                        passingDepthPath.lineTo(backRight - bodyWB * 0.05f, yBaseB)
                        passingDepthPath.lineTo(rightEdge - bodyW * 0.05f, yBase)
                        passingDepthPath.close()
                        canvas.drawPath(passingDepthPath, darkPaint)

                        // 3D Curved Top Roof Slope connecting front roof crown to rear roof crown
                        passingDepthPath.reset()
                        passingDepthPath.moveTo(adjCx + bodyW * 0.08f, frontTop - 6.5f * t)
                        passingDepthPath.lineTo(rightEdge - bodyW * 0.03f, frontTop + 4f * t)
                        passingDepthPath.lineTo(backRight - bodyWB * 0.03f, backTop + 4f * tB)
                        passingDepthPath.lineTo(adjCxB + bodyWB * 0.08f, backTop - 6.5f * tB)
                        passingDepthPath.close()
                        trainPaint.color = roofSideCol
                        canvas.drawPath(passingDepthPath, trainPaint)

                        // Main Inner Flank Wall
                        passingDepthPath.reset()
                        passingDepthPath.moveTo(rightEdge - bodyW * 0.03f, frontTop + 4f * t)
                        passingDepthPath.lineTo(backRight - bodyWB * 0.03f, backTop + 4f * tB)
                        passingDepthPath.lineTo(backRight, backBot)
                        passingDepthPath.lineTo(rightEdge, frontBot)
                        passingDepthPath.close()
                        trainPaint.color = sideWallCol
                        canvas.drawPath(passingDepthPath, trainPaint)

                        // Express Livery Waistband
                        passingDepthPath.reset()
                        passingDepthPath.moveTo(rightEdge, yBase - bodyH * 0.44f)
                        passingDepthPath.lineTo(backRight, yBaseB - bodyHB * 0.44f)
                        passingDepthPath.lineTo(backRight, yBaseB - bodyHB * 0.31f)
                        passingDepthPath.lineTo(rightEdge, yBase - bodyH * 0.31f)
                        passingDepthPath.close()
                        accentPaint.color = blendColors(stripeCol, Color.parseColor("#0D151D"), 0.16f)
                        canvas.drawPath(passingDepthPath, accentPaint)

                        if (!pt.isFreight && t > 0.08f) {
                            windowPaint.color = if (nightFactor > 0.35f) Color.parseColor("#FFE082") else Color.parseColor("#7EC4EB")
                            val winSlots = if (isLoco) 1 else 4
                            for (wStep in 0 until winSlots) {
                                val f0 = if (isLoco) 0.18f else 0.10f + wStep * 0.21f
                                val f1 = if (isLoco) 0.44f else f0 + 0.13f
                                val wx0 = rightEdge + (backRight - rightEdge) * f0
                                val wx1 = rightEdge + (backRight - rightEdge) * f1
                                val wt0 = frontTop + (backTop - frontTop) * f0 + (bodyH + (bodyHB - bodyH) * f0) * 0.22f
                                val wb0 = wt0 + (bodyH + (bodyHB - bodyH) * f0) * 0.23f
                                val wt1 = frontTop + (backTop - frontTop) * f1 + (bodyH + (bodyHB - bodyH) * f1) * 0.22f
                                val wb1 = wt1 + (bodyH + (bodyHB - bodyH) * f1) * 0.23f
                                passingDepthPath.reset()
                                passingDepthPath.moveTo(wx0, wt0)
                                passingDepthPath.lineTo(wx1, wt1)
                                passingDepthPath.lineTo(wx1, wb1)
                                passingDepthPath.lineTo(wx0, wb0)
                                passingDepthPath.close()
                                canvas.drawPath(passingDepthPath, windowPaint)
                            }
                        }

                        // Twin visible side bogie wheels riding right rail along flank
                        if (t > 0.12f) {
                            wheelPaint.color = Color.parseColor("#7E91A3")
                            for (wf in floatArrayOf(0.22f, 0.78f)) {
                                val uX = rightEdge + (backRight - rightEdge) * wf - bodyW * 0.06f
                                val uY = yBase + (yBaseB - yBase) * wf - max(1.5f, 3.5f * t * (1f - wf * 0.3f))
                                canvas.drawCircle(uX, uY, max(1.4f, 4.2f * t * (1f - wf * 0.3f)), wheelPaint)
                            }
                        }
                    }
                }

                // Coupled Trailing Coaches (`cIdx > 0`): render ONLY dark recessed inter-car vestibule shadow, never flat box front faces!
                if (!isLoco) {
                    if (dz >= 2.2f && rightEdge > 0f && t > 0.08f) {
                        darkPaint.color = Color.parseColor("#11171F")
                        canvas.drawRoundRect(
                            adjCx + bodyW * 0.18f, frontTop + 5f * t,
                            rightEdge, frontBot, 2f * t, 2f * t, darkPaint
                        )
                    }
                    continue
                }

                // Skip front-end face of Locomotive once the nose has passed behind the cab plane (`dz < 2.2f`)
                if (dz < 2.2f) continue

                // Underframe dark bogie truck + wheels resting dead-center on adjacent track rails (`adjCx ± adjRailHalf`)
                val adjRailHalf = w * 0.140f * t + 1.3f
                darkPaint.color = Color.parseColor("#11161C")
                canvas.drawRect(leftEdge + bodyW * 0.06f, frontBot - 5f * t, rightEdge - bodyW * 0.06f, yBase, darkPaint)
                wheelPaint.color = Color.parseColor("#93A7B8")
                canvas.drawCircle(adjCx - adjRailHalf, yBase - 2f * t, max(1.8f, 4.8f * t), wheelPaint)
                canvas.drawCircle(adjCx + adjRailHalf, yBase - 2f * t, max(1.8f, 4.8f * t), wheelPaint)
                if (t > 0.16f) {
                    darkPaint.color = Color.parseColor("#1E293B")
                    canvas.drawCircle(adjCx - adjRailHalf, yBase - 2f * t, 2.0f * t, darkPaint)
                    canvas.drawCircle(adjCx + adjRailHalf, yBase - 2f * t, 2.0f * t, darkPaint)
                }

                // Rounded Roof Crown + HVAC Pod / Dome Profile
                trainPaint.color = roofCol
                tempRect.set(leftEdge + bodyW * 0.08f, frontTop - 7f * t, rightEdge - bodyW * 0.08f, frontTop + 8f * t)
                canvas.drawRoundRect(tempRect, 10f * t, 7f * t, trainPaint)
                if (!pt.isFreight && t > 0.10f) {
                    darkPaint.color = Color.parseColor("#2A3642")
                    tempRect.set(adjCx - bodyW * 0.22f, frontTop - 10f * t, adjCx + bodyW * 0.22f, frontTop - 2f * t)
                    canvas.drawRoundRect(tempRect, 3f * t, 3f * t, darkPaint)
                }

                // Raised electric diamond / Z pantograph locked directly onto overhead OHE contact wire (`getCabOheWireY`)
                if (pt.isElectric && t > 0.055f) {
                    val pBaseY = frontTop - 6.5f * t
                    val pTopY = min(pBaseY - max(4f, 9f * t), getCabOheWireY(t, horizonY, w, h))
                    accentPaint.color = Color.parseColor("#D97706")
                    canvas.drawCircle(adjCx - bodyW * 0.16f, pBaseY, max(1.2f, 2.5f * t), accentPaint)
                    canvas.drawCircle(adjCx + bodyW * 0.16f, pBaseY, max(1.2f, 2.5f * t), accentPaint)
                    mastPaint.color = Color.parseColor("#9FB3C4")
                    mastPaint.strokeWidth = max(1.4f, min(5.5f, 2.8f * t))
                    val pMidY = (pBaseY + pTopY) * 0.52f
                    canvas.drawLine(adjCx - bodyW * 0.14f, pBaseY, adjCx - bodyW * 0.22f, pMidY, mastPaint)
                    canvas.drawLine(adjCx + bodyW * 0.14f, pBaseY, adjCx + bodyW * 0.22f, pMidY, mastPaint)
                    canvas.drawLine(adjCx - bodyW * 0.22f, pMidY, adjCx - bodyW * 0.08f, pTopY, mastPaint)
                    canvas.drawLine(adjCx + bodyW * 0.22f, pMidY, adjCx + bodyW * 0.08f, pTopY, mastPaint)
                    mastPaint.strokeWidth = max(1.8f, min(6.5f, 3.6f * t))
                    canvas.drawLine(adjCx - bodyW * 0.26f, pTopY, adjCx + bodyW * 0.26f, pTopY, mastPaint)
                }

                if (pt.isAero) {
                    // Sculpted Vande Bharat / Tejas Aerodynamic Tapered Bullet Nose Silhouette
                    passingBeamPath.reset()
                    passingBeamPath.moveTo(adjCx - bodyW * 0.42f, frontTop + 4f * t)
                    passingBeamPath.lineTo(adjCx + bodyW * 0.42f, frontTop + 4f * t)
                    passingBeamPath.lineTo(rightEdge, yBase - bodyH * 0.42f)
                    passingBeamPath.lineTo(rightEdge - bodyW * 0.04f, frontBot)
                    passingBeamPath.lineTo(leftEdge + bodyW * 0.04f, frontBot)
                    passingBeamPath.lineTo(leftEdge, yBase - bodyH * 0.42f)
                    passingBeamPath.close()
                    trainPaint.color = bodyCol
                    canvas.drawPath(passingBeamPath, trainPaint)

                    // Swept Aerodynamic V-Chevron Beltline
                    passingBeamPath.reset()
                    passingBeamPath.moveTo(leftEdge, yBase - bodyH * 0.42f)
                    passingBeamPath.lineTo(adjCx, yBase - bodyH * 0.29f)
                    passingBeamPath.lineTo(rightEdge, yBase - bodyH * 0.42f)
                    passingBeamPath.lineTo(rightEdge - bodyW * 0.01f, yBase - bodyH * 0.30f)
                    passingBeamPath.lineTo(adjCx, yBase - bodyH * 0.19f)
                    passingBeamPath.lineTo(leftEdge + bodyW * 0.01f, yBase - bodyH * 0.30f)
                    passingBeamPath.close()
                    accentPaint.color = stripeCol
                    canvas.drawPath(passingBeamPath, accentPaint)

                    // Full Wraparound Dark Smoked Aero Visor Glass + Specular V-Glints
                    passingBeamPath.reset()
                    passingBeamPath.moveTo(adjCx - bodyW * 0.37f, yBase - bodyH * 0.87f)
                    passingBeamPath.lineTo(adjCx + bodyW * 0.37f, yBase - bodyH * 0.87f)
                    passingBeamPath.lineTo(adjCx + bodyW * 0.44f, yBase - bodyH * 0.53f)
                    passingBeamPath.quadTo(adjCx, yBase - bodyH * 0.48f, adjCx - bodyW * 0.44f, yBase - bodyH * 0.53f)
                    passingBeamPath.close()
                    darkPaint.color = Color.parseColor("#0A1520")
                    canvas.drawPath(passingBeamPath, darkPaint)

                    windowPaint.color = Color.parseColor("#2B7FB8")
                    canvas.drawRoundRect(
                        adjCx - bodyW * 0.34f, yBase - bodyH * 0.82f,
                        adjCx + bodyW * 0.34f, yBase - bodyH * 0.57f,
                        6f * t, 6f * t, windowPaint
                    )
                    if (t > 0.10f) {
                        boardPaint.color = Color.argb(135, 220, 245, 255)
                        canvas.drawLine(adjCx - bodyW * 0.26f, yBase - bodyH * 0.59f, adjCx - bodyW * 0.10f, yBase - bodyH * 0.80f, boardPaint)
                        canvas.drawLine(adjCx + bodyW * 0.08f, yBase - bodyH * 0.59f, adjCx + bodyW * 0.22f, yBase - bodyH * 0.80f, boardPaint)
                        accentPaint.color = Color.parseColor("#FFA726")
                        canvas.drawRect(adjCx - bodyW * 0.16f, yBase - bodyH * 0.90f, adjCx + bodyW * 0.16f, yBase - bodyH * 0.85f, accentPaint)
                    }

                    // Nose emblem + Aero Lower Splitter Skirt
                    darkPaint.color = Color.parseColor("#18222D")
                    canvas.drawRoundRect(
                        leftEdge + bodyW * 0.05f, frontBot - 8f * t,
                        rightEdge - bodyW * 0.05f, frontBot + 2.5f * t, 4f * t, 4f * t, darkPaint
                    )
                    signalPaint.color = Color.parseColor("#FFD859")
                    canvas.drawCircle(adjCx, yBase - bodyH * 0.24f, max(1.8f, 4.5f * t), signalPaint)
                } else if (pt.isFreight) {
                    // WDG-4G / WAG Wide Cab + Stepped Diesel Hood Nose & Radiator Louver Front
                    tempRect.set(leftEdge, frontTop, rightEdge, frontBot)
                    trainPaint.color = bodyCol
                    canvas.drawRoundRect(tempRect, 4f * t, 4f * t, trainPaint)

                    darkPaint.color = Color.parseColor("#0D1722")
                    tempRect.set(adjCx - bodyW * 0.42f, yBase - bodyH * 0.89f, adjCx + bodyW * 0.42f, yBase - bodyH * 0.58f)
                    canvas.drawRoundRect(tempRect, 3f * t, 3f * t, darkPaint)
                    windowPaint.color = Color.parseColor("#4DA4D9")
                    canvas.drawRect(adjCx - bodyW * 0.36f, yBase - bodyH * 0.84f, adjCx - bodyW * 0.04f, yBase - bodyH * 0.62f, windowPaint)
                    canvas.drawRect(adjCx + bodyW * 0.04f, yBase - bodyH * 0.84f, adjCx + bodyW * 0.36f, yBase - bodyH * 0.62f, windowPaint)

                    val hoodCol = blendColors(bodyCol, Color.parseColor("#0D131A"), 0.22f)
                    trainPaint.color = hoodCol
                    tempRect.set(adjCx - bodyW * 0.33f, yBase - bodyH * 0.55f, adjCx + bodyW * 0.33f, frontBot - 9f * t)
                    canvas.drawRoundRect(tempRect, 3f * t, 3f * t, trainPaint)
                    if (t > 0.12f) {
                        darkPaint.color = Color.parseColor("#182028")
                        canvas.drawRect(adjCx - bodyW * 0.20f, yBase - bodyH * 0.46f, adjCx + bodyW * 0.20f, yBase - bodyH * 0.28f, darkPaint)
                    }

                    accentPaint.color = stripeCol
                    canvas.drawRect(leftEdge + 1f, yBase - bodyH * 0.55f, rightEdge - 1f, yBase - bodyH * 0.48f, accentPaint)
                    accentPaint.color = Color.parseColor("#F59E0B")
                    canvas.drawRect(leftEdge + bodyW * 0.03f, frontBot - 7f * t, rightEdge - bodyW * 0.03f, frontBot + 2f * t, accentPaint)
                    darkPaint.color = Color.parseColor("#111827")
                    for (hBar in -1..1) {
                        val hx = adjCx + hBar * bodyW * 0.24f
                        canvas.drawRect(hx - bodyW * 0.05f, frontBot - 7f * t, hx + bodyW * 0.05f, frontBot + 2f * t, darkPaint)
                    }
                    signalPaint.color = Color.parseColor("#FF9800")
                    canvas.drawCircle(adjCx, frontTop - 2.5f * t, max(1.8f, 4.2f * t), signalPaint)
                } else {
                    // Classic Indian WAP-7 / WAP-5 Chiseled Face Silhouette + Split Laminated Glass + Cattle-Guard
                    passingBeamPath.reset()
                    passingBeamPath.moveTo(leftEdge + bodyW * 0.07f, frontTop)
                    passingBeamPath.lineTo(rightEdge - bodyW * 0.07f, frontTop)
                    passingBeamPath.lineTo(rightEdge, frontTop + bodyH * 0.14f)
                    passingBeamPath.lineTo(rightEdge, frontBot)
                    passingBeamPath.lineTo(leftEdge, frontBot)
                    passingBeamPath.lineTo(leftEdge, frontTop + bodyH * 0.14f)
                    passingBeamPath.close()
                    trainPaint.color = bodyCol
                    canvas.drawPath(passingBeamPath, trainPaint)

                    darkPaint.color = Color.argb(54, 0, 0, 0)
                    canvas.drawRect(rightEdge - bodyW * 0.12f, frontTop + 5f * t, rightEdge - 1f, frontBot - 2f * t, darkPaint)

                    accentPaint.color = stripeCol
                    canvas.drawRect(leftEdge + 1f, yBase - bodyH * 0.45f, rightEdge - 1f, yBase - bodyH * 0.31f, accentPaint)
                    signalPaint.color = Color.parseColor("#FFD859")
                    canvas.drawCircle(adjCx, yBase - bodyH * 0.38f, max(1.8f, 4.6f * t), signalPaint)

                    darkPaint.color = Color.parseColor("#0D1722")
                    tempRect.set(adjCx - bodyW * 0.39f, yBase - bodyH * 0.87f, adjCx - bodyW * 0.03f, yBase - bodyH * 0.56f)
                    canvas.drawRoundRect(tempRect, 3.5f * t, 3.5f * t, darkPaint)
                    tempRect.set(adjCx + bodyW * 0.03f, yBase - bodyH * 0.87f, adjCx + bodyW * 0.39f, yBase - bodyH * 0.56f)
                    canvas.drawRoundRect(tempRect, 3.5f * t, 3.5f * t, darkPaint)

                    windowPaint.color = Color.parseColor("#42A1DA")
                    canvas.drawRect(adjCx - bodyW * 0.34f, yBase - bodyH * 0.83f, adjCx - bodyW * 0.06f, yBase - bodyH * 0.60f, windowPaint)
                    canvas.drawRect(adjCx + bodyW * 0.06f, yBase - bodyH * 0.83f, adjCx + bodyW * 0.34f, yBase - bodyH * 0.60f, windowPaint)
                    if (t > 0.12f) {
                        boardPaint.color = Color.argb(130, 220, 244, 255)
                        canvas.drawLine(adjCx - bodyW * 0.28f, yBase - bodyH * 0.61f, adjCx - bodyW * 0.16f, yBase - bodyH * 0.82f, boardPaint)
                        canvas.drawLine(adjCx + bodyW * 0.10f, yBase - bodyH * 0.61f, adjCx + bodyW * 0.22f, yBase - bodyH * 0.82f, boardPaint)
                        darkPaint.color = Color.parseColor("#111822")
                        canvas.drawLine(adjCx - bodyW * 0.20f, yBase - bodyH * 0.59f, adjCx - bodyW * 0.12f, yBase - bodyH * 0.77f, darkPaint)
                        canvas.drawLine(adjCx + bodyW * 0.20f, yBase - bodyH * 0.59f, adjCx + bodyW * 0.12f, yBase - bodyH * 0.77f, darkPaint)
                    }

                    darkPaint.color = Color.parseColor("#1A2633")
                    canvas.drawRoundRect(adjCx - bodyW * 0.14f, frontTop - 3f * t, adjCx + bodyW * 0.14f, frontTop + 4f * t, 2f * t, 2f * t, darkPaint)
                    signalPaint.color = Color.parseColor("#FFF8CC")
                    canvas.drawCircle(adjCx - bodyW * 0.05f, frontTop + 0.5f * t, max(1.3f, 2.8f * t), signalPaint)
                    canvas.drawCircle(adjCx + bodyW * 0.05f, frontTop + 0.5f * t, max(1.3f, 2.8f * t), signalPaint)

                    signalPaint.color = blendColors(Color.parseColor("#DC2626"), Color.parseColor("#541212"), nightFactor * 0.6f)
                    canvas.drawRect(leftEdge + bodyW * 0.06f, frontBot - 6f * t, rightEdge - bodyW * 0.06f, frontBot + 2f * t, signalPaint)
                }

                // Center Steel AAR Knuckle Coupler Pocket + Twin Red Marker Pips
                darkPaint.color = Color.parseColor("#17202A")
                canvas.drawRect(adjCx - bodyW * 0.11f, frontBot - 8f * t, adjCx + bodyW * 0.11f, frontBot + 3.5f * t, darkPaint)
                if (t > 0.08f) {
                    signalPaint.color = Color.parseColor("#EF4444")
                    canvas.drawCircle(adjCx - bodyW * 0.36f, yBase - bodyH * 0.21f, max(1.1f, 2.2f * t), signalPaint)
                    canvas.drawCircle(adjCx + bodyW * 0.36f, yBase - bodyH * 0.21f, max(1.1f, 2.2f * t), signalPaint)
                }

                // Crisp Projector Housings + Twin Radiant Lamps + Trackside Headlight Beam Cone
                val lampLX = adjCx - bodyW * 0.24f
                val lampRX = adjCx + bodyW * 0.24f
                val lampY = yBase - bodyH * 0.21f
                if (nightFactor > 0.08f || dz < 280f) {
                    weatherPaint.color = Color.argb((if (nightFactor > 0.35f) 72 else 36), 255, 242, 175)
                    passingBeamPath.reset()
                    passingBeamPath.moveTo(lampLX, lampY)
                    passingBeamPath.lineTo(adjCx - bodyW * 1.10f, yBase + 48f * t)
                    passingBeamPath.lineTo(adjCx + bodyW * 0.92f, yBase + 48f * t)
                    passingBeamPath.lineTo(lampRX, lampY)
                    passingBeamPath.close()
                    canvas.drawPath(passingBeamPath, weatherPaint)
                }
                val lampR = max(2.4f, min(14f, 6.2f * t))
                if (graphicsQuality >= 1) {
                    drawRadialGlow(canvas, lampGlowShader, lampLX, lampY, max(10f, min(110f, 44f * t)))
                    drawRadialGlow(canvas, lampGlowShader, lampRX, lampY, max(10f, min(110f, 44f * t)))
                }
                darkPaint.color = Color.parseColor("#18222C")
                canvas.drawCircle(lampLX, lampY, lampR * 1.32f, darkPaint)
                canvas.drawCircle(lampRX, lampY, lampR * 1.32f, darkPaint)
                signalPaint.color = Color.parseColor("#FFFBE0")
                canvas.drawCircle(lampLX, lampY, lampR, signalPaint)
                canvas.drawCircle(lampRX, lampY, lampR, signalPaint)
            }
        }
    }

    private fun drawPassingTrainsExterior(
        canvas: Canvas,
        camLeft: Float,
        h: Int,
        leftPx: Float,
        rightPx: Float,
        nightFactor: Float
    ) {
        val rotAng = -dynamicCycleTime * 11.5f
        for (pt in passingTrains) {
            val locoLeftX = (pt.positionMeters - camLeft) * PIXELS_PER_METER
            val trainTotalPx = (1 + pt.coachCount) * 188f
            if (locoLeftX + trainTotalPx < leftPx - 90f || locoLeftX > rightPx + 340f) continue

            val tyLoco = getTrackScreenY(pt.positionMeters, h) - 16f
            val bodyCol = blendColors(pt.locoColor, Color.parseColor("#161D24"), nightFactor * 0.65f)
            val darkTrim = blendColors(Color.parseColor("#141E2A"), Color.parseColor("#080D12"), nightFactor * 0.7f)
            val stripeCol = blendColors(pt.stripeColor, Color.parseColor("#2A343E"), nightFactor * 0.55f)
            val baseCoachCol = blendColors(pt.coachColor, Color.parseColor("#182028"), nightFactor * 0.65f)
            val roofCol = blendColors(Color.parseColor("#C2D0DC"), Color.parseColor("#1E2832"), nightFactor * 0.65f)

            // Trailing coaches/wagons behind loco (to the right since oncoming train moves right-to-left)
            for (c in 1..pt.coachCount) {
                val cx = locoLeftX + 166f + (c - 1) * 184f
                if (cx + 178f < leftPx || cx > rightPx) continue
                val cty = getTrackScreenY(camLeft + (cx + 86f) / PIXELS_PER_METER, h) - 16f

                // Flexible ribbed dark vestibule gangway connector linking cars seamlessly
                darkPaint.color = Color.parseColor("#1A222B")
                canvas.drawRect(cx - 12f, cty - 58f, cx + 2f, cty - 12f, darkPaint)

                // Soft trackbed shadow beneath coach
                drawRadialGlow(canvas, softShadowShader, cx + 87f, cty + 1f, 88f)

                if (pt.isFreight) {
                    val containerCol = when (c % 3) {
                        0 -> Color.parseColor("#1D4ED8")
                        1 -> Color.parseColor("#C2410C")
                        else -> Color.parseColor("#0F766E")
                    }
                    // Heavy flatcar steel chassis + yellow safety stripe + corrugated cargo container
                    darkPaint.color = Color.parseColor("#1E242B")
                    canvas.drawRect(cx, cty - 15f, cx + 174f, cty - 7f, darkPaint)
                    accentPaint.color = stripeCol
                    canvas.drawRect(cx + 4f, cty - 12f, cx + 170f, cty - 9.5f, accentPaint)
                    drawContainerBox(
                        canvas, cx + 5f, cx + 169f, cty - 64f, cty - 15f,
                        blendColors(containerCol, Color.parseColor("#151C24"), nightFactor * 0.65f)
                    )
                } else {
                    // Sculpted passenger LHB/ICF coach with AC roof pods, glass windows, doors & tanks
                    trainPaint.color = roofCol
                    tempRect.set(cx + 2f, cty - 70f, cx + 172f, cty - 58f)
                    canvas.drawRoundRect(tempRect, 7f, 5f, trainPaint)
                    darkPaint.color = Color.parseColor("#2A3642")
                    canvas.drawRoundRect(cx + 36f, cty - 73f, cx + 76f, cty - 67f, 2f, 2f, darkPaint)
                    canvas.drawRoundRect(cx + 102f, cty - 73f, cx + 142f, cty - 67f, 2f, 2f, darkPaint)

                    tempRect.set(cx, cty - 65f, cx + 174f, cty - 9f)
                    trainPaint.color = baseCoachCol
                    canvas.drawRoundRect(tempRect, 4f, 4f, trainPaint)
                    accentPaint.color = stripeCol
                    canvas.drawRect(cx + 1f, cty - 27f, cx + 173f, cty - 20f, accentPaint)
                    // Underbody battery & air brake tank box
                    darkPaint.color = darkTrim
                    canvas.drawRect(cx + 52f, cty - 9f, cx + 122f, cty - 3f, darkPaint)

                    // End passenger boarding doors + window frames + illuminated glass
                    darkPaint.color = Color.parseColor("#172029")
                    canvas.drawRect(cx + 6f, cty - 56f, cx + 17f, cty - 16f, darkPaint)
                    canvas.drawRect(cx + 157f, cty - 56f, cx + 168f, cty - 16f, darkPaint)
                    val winCol = if (nightFactor > 0.35f) Color.parseColor("#FFE082") else Color.parseColor("#8AC4E8")
                    for (wIdx in 0..4) {
                        val wx = cx + 24f + wIdx * 27f
                        darkPaint.color = Color.parseColor("#142230")
                        canvas.drawRoundRect(wx - 1.5f, cty - 53.5f, wx + 21.5f, cty - 33.5f, 2f, 2f, darkPaint)
                        windowPaint.color = winCol
                        canvas.drawRect(wx, cty - 52f, wx + 20f, cty - 35f, windowPaint)
                    }
                    // Tail end blinking red LV marker on final coach
                    if (c == pt.coachCount) {
                        signalPaint.color = Color.parseColor("#EF4444")
                        canvas.drawCircle(cx + 172f, cty - 24f, 3.5f, signalPaint)
                    }
                }

                // Detailed Twin-Axle Bogie Trucks & Rotating Steel Wheels
                drawPassingBogie(canvas, cx + 18f, cx + 42f, cty - 4f, 5.5f, rotAng)
                drawPassingBogie(canvas, cx + 132f, cx + 156f, cty - 4f, 5.5f, rotAng)
            }

            // Ground shadow beneath locomotive
            drawRadialGlow(canvas, softShadowShader, locoLeftX + 79f, tyLoco + 1f, 86f)

            // Raised Electric Diamond OHE Pantograph
            if (pt.isElectric) {
                mastPaint.color = Color.parseColor("#8CA1B3")
                mastPaint.strokeWidth = 2.6f
                canvas.drawLine(locoLeftX + 96f, tyLoco - 72f, locoLeftX + 114f, tyLoco - 93f, mastPaint)
                canvas.drawLine(locoLeftX + 132f, tyLoco - 72f, locoLeftX + 114f, tyLoco - 93f, mastPaint)
                canvas.drawLine(locoLeftX + 100f, tyLoco - 93f, locoLeftX + 128f, tyLoco - 93f, mastPaint)
                canvas.drawRect(locoLeftX + 94f, tyLoco - 74f, locoLeftX + 134f, tyLoco - 70f, darkPaint)
            }

            // Sculpted Locomotive Body Facing LEFT (Aero Bullet vs Freight Hood vs WAP Express)
            trainPaint.color = roofCol
            canvas.drawRoundRect(locoLeftX + 16f, tyLoco - 75f, locoLeftX + 152f, tyLoco - 64f, 6f, 6f, trainPaint)
            if (pt.isAero) {
                // Aerodynamic Vande Bharat sloped bullet nose facing LEFT
                passingDepthPath.reset()
                passingDepthPath.moveTo(locoLeftX - 18f, tyLoco - 12f)
                passingDepthPath.lineTo(locoLeftX + 18f, tyLoco - 68f)
                passingDepthPath.lineTo(locoLeftX + 158f, tyLoco - 70f)
                passingDepthPath.lineTo(locoLeftX + 158f, tyLoco - 9f)
                passingDepthPath.close()
                trainPaint.color = bodyCol
                canvas.drawPath(passingDepthPath, trainPaint)

                // Wraparound sloped bullet cockpit glass
                passingDepthPath.reset()
                passingDepthPath.moveTo(locoLeftX - 4f, tyLoco - 38f)
                passingDepthPath.lineTo(locoLeftX + 20f, tyLoco - 64f)
                passingDepthPath.lineTo(locoLeftX + 46f, tyLoco - 64f)
                passingDepthPath.lineTo(locoLeftX + 46f, tyLoco - 38f)
                passingDepthPath.close()
                darkPaint.color = Color.parseColor("#0F1B28")
                canvas.drawPath(passingDepthPath, darkPaint)
            } else if (pt.isFreight) {
                // Heavy WDG-4G Cab + Long Diesel Hood & Top Cooling Louvers
                trainPaint.color = bodyCol
                canvas.drawRoundRect(locoLeftX + 6f, tyLoco - 72f, locoLeftX + 54f, tyLoco - 9f, 6f, 6f, trainPaint)
                canvas.drawRoundRect(locoLeftX + 50f, tyLoco - 62f, locoLeftX + 158f, tyLoco - 9f, 4f, 4f, trainPaint)
                darkPaint.color = Color.parseColor("#1D262F")
                canvas.drawRect(locoLeftX + 76f, tyLoco - 65f, locoLeftX + 132f, tyLoco - 60f, darkPaint)
                canvas.drawRect(locoLeftX + 82f, tyLoco - 54f, locoLeftX + 140f, tyLoco - 38f, darkPaint)
            } else {
                // WAP-7 / Express sculpted cab body + side machine room louvers
                tempRect.set(locoLeftX, tyLoco - 71f, locoLeftX + 158f, tyLoco - 9f)
                trainPaint.color = bodyCol
                canvas.drawRoundRect(tempRect, 8f, 6f, trainPaint)
                darkPaint.color = Color.parseColor("#24303C")
                for (lv in 0..3) {
                    val lx = locoLeftX + 60f + lv * 18f
                    canvas.drawRect(lx, tyLoco - 56f, lx + 12f, tyLoco - 42f, darkPaint)
                }
            }

            // Express beltline stripe, cab windshield, crimson cowcatcher & dual bogies
            accentPaint.color = stripeCol
            canvas.drawRect(locoLeftX + 2f, tyLoco - 28f, locoLeftX + 156f, tyLoco - 20f, accentPaint)
            if (!pt.isAero) {
                darkPaint.color = Color.parseColor("#121C26")
                canvas.drawRoundRect(locoLeftX + 8f, tyLoco - 62f, locoLeftX + 38f, tyLoco - 40f, 3f, 3f, darkPaint)
                windowPaint.color = if (nightFactor > 0.35f) Color.parseColor("#FFE082") else Color.parseColor("#67B4E3")
                canvas.drawRect(locoLeftX + 11f, tyLoco - 59f, locoLeftX + 34f, tyLoco - 43f, windowPaint)
            }
            signalPaint.color = Color.parseColor("#DC2626")
            canvas.drawRect(locoLeftX - 4f, tyLoco - 15f, locoLeftX + 16f, tyLoco - 7f, signalPaint)

            // Projected left-facing headlight beam cone along parallel track + glowing LED lamp
            val headLampX = if (pt.isAero) locoLeftX - 10f else locoLeftX + 2f
            val headLampY = tyLoco - 22f
            if (nightFactor > 0.12f || graphicsQuality >= 1) {
                weatherPaint.shader = passingHeadlightLeftShader
                weatherPaint.color = Color.WHITE
                canvas.save()
                canvas.translate(headLampX, headLampY)
                passingBeamPath.reset()
                passingBeamPath.moveTo(0f, -6f)
                passingBeamPath.lineTo(-320f, -54f)
                passingBeamPath.lineTo(-320f, 38f)
                passingBeamPath.lineTo(0f, 6f)
                passingBeamPath.close()
                canvas.drawPath(passingBeamPath, weatherPaint)
                canvas.restore()
                weatherPaint.shader = null
            }
            if (graphicsQuality >= 1) {
                drawRadialGlow(canvas, lampGlowShader, headLampX - 4f, headLampY, 46f)
            }
            signalPaint.color = Color.parseColor("#FFF6BF")
            canvas.drawCircle(headLampX, headLampY, 5.5f, signalPaint)

            drawPassingBogie(canvas, locoLeftX + 22f, locoLeftX + 48f, tyLoco - 4f, 6.2f, rotAng)
            drawPassingBogie(canvas, locoLeftX + 110f, locoLeftX + 136f, tyLoco - 4f, 6.2f, rotAng)
        }
    }

    private fun drawPassingBogie(canvas: Canvas, x1: Float, x2: Float, wy: Float, r: Float, rotAng: Float) {
        darkPaint.color = Color.parseColor("#1D2228")
        canvas.drawRect(x1 - r * 0.7f, wy - r * 0.6f, x2 + r * 0.7f, wy + r * 0.15f, darkPaint)
        for (wx in floatArrayOf(x1, x2)) {
            wheelPaint.color = Color.parseColor("#1E2328")
            canvas.drawCircle(wx, wy, r, wheelPaint)
            wheelPaint.color = Color.parseColor("#A5B4C2")
            canvas.drawCircle(wx, wy, r * 0.65f, wheelPaint)
            wheelPaint.color = Color.parseColor("#1B222A")
            wheelPaint.strokeWidth = 1.8f
            val dx = cos(rotAng.toDouble()).toFloat() * (r * 0.65f)
            val dy = sin(rotAng.toDouble()).toFloat() * (r * 0.65f)
            canvas.drawLine(wx - dx, wy - dy, wx + dx, wy + dy, wheelPaint)
            canvas.drawCircle(wx, wy, r * 0.24f, darkPaint)
        }
    }

    private fun drawWeatherOverlay(canvas: Canvas, w: Int, h: Int, nightFactor: Float, insideTunnel: Boolean, cfg: LevelConfig) {
        if (insideTunnel) {
            val tunnelAlpha = if (headlightsOn) 78 else 168
            weatherPaint.color = Color.argb(tunnelAlpha, 4, 8, 16)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), weatherPaint)
        } else if (!headlightsOn && nightFactor > 0.45f && cameraMode != CameraMode.CAB_VIEW) {
            val nightDarkAlpha = ((nightFactor - 0.45f) * 145f).toInt().coerceIn(0, 100)
            weatherPaint.color = Color.argb(nightDarkAlpha, 3, 7, 14)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), weatherPaint)
        }
        when (cfg.weather) {
            WeatherType.FOG -> {
                weatherPaint.shader = fogShader
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), weatherPaint)
                weatherPaint.shader = null
            }
            WeatherType.SNOW -> {
                weatherPaint.color = Color.argb(210, 240, 248, 255)
                val count = if (graphicsQuality == 0) 45 else if (graphicsQuality == 1) 80 else rainDrops.size
                for (i in 0 until count) {
                    val f = rainDrops[i]
                    canvas.drawCircle(f[0] * w, f[1] * h, 2.2f + (f[2] % 2.5f), weatherPaint)
                }
            }
            WeatherType.RAIN, WeatherType.STORM -> {
                weatherPaint.color = Color.argb(165, 195, 222, 245)
                weatherPaint.strokeWidth = 2.1f
                val count = if (graphicsQuality == 0) 40 else if (graphicsQuality == 1) 75 else rainDrops.size
                for (i in 0 until count) {
                    val d = rainDrops[i]
                    val rx = d[0] * w
                    val ry = d[1] * h
                    canvas.drawLine(rx, ry, rx - 9f, ry + d[2], weatherPaint)
                }
                if (screenFlashAlpha > 0f) {
                    weatherPaint.color = Color.argb((screenFlashAlpha * 255).toInt(), 235, 244, 255)
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), weatherPaint)
                }
            }
            else -> {}
        }
    }

    private fun blendColors(from: Int, to: Int, ratio: Float): Int {
        val r = max(0f, min(1f, ratio))
        val ir = 1f - r
        val a = (Color.alpha(from) * ir + Color.alpha(to) * r).roundToInt()
        val red = (Color.red(from) * ir + Color.red(to) * r).roundToInt()
        val g = (Color.green(from) * ir + Color.green(to) * r).roundToInt()
        val b = (Color.blue(from) * ir + Color.blue(to) * r).roundToInt()
        return Color.argb(a, red, g, b)
    }

    companion object {
        private const val PIXELS_PER_METER = 18.5f
        private const val STATION_FLAT_BEFORE_M = 180f
        private const val STATION_FLAT_AFTER_M = 80f
        private const val STATION_BLEND_M = 95f
        private const val MAX_TRACK_SLOPE_DEG = 12f
    }
}

// Track parallax scrolling and delta-time frame rendering notes

// Aspect signal state transitions and caution speed enforcement notes

// Station platform approach distance and stopping accuracy zone notes
