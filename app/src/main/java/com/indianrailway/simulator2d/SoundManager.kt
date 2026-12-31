package com.indianrailway.simulator2d

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Build
import kotlin.math.max
import kotlin.math.min

/**
 * Manages SoundPool SFX (4 authentic Indian Railway horns, engine hum, wheel clack,
 * crossing bell, station chime, brake hiss) and MediaPlayer background music,
 * with async load-completion tracking, audio focus, and hold-to-loop horn control.
 */
class SoundManager(
    context: Context,
    private val saveManager: GameSaveManager
) {
    private val appContext: Context = context.applicationContext
    private val audioManager: AudioManager? =
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var soundPool: SoundPool? = null
    private var bgMusicPlayer: MediaPlayer? = null

    private var sfxHornExpress = 0
    private var sfxHornDiesel = 0
    private var sfxHornSteam = 0
    private var sfxHornVande = 0
    private var sfxHornExpressLoop = 0
    private var sfxHornDieselLoop = 0
    private var sfxHornSteamLoop = 0
    private var sfxHornVandeLoop = 0
    private var sfxEngine = 0
    private var sfxWheelClack = 0
    private var sfxCrossingBell = 0
    private var sfxStationChime = 0
    private var sfxBrakeHiss = 0
    private var sfxTrainPassWhoosh = 0

    @Volatile private var hornExpressLoaded = false
    @Volatile private var hornDieselLoaded = false
    @Volatile private var hornSteamLoaded = false
    @Volatile private var hornVandeLoaded = false
    @Volatile private var hornExpressLoopLoaded = false
    @Volatile private var hornDieselLoopLoaded = false
    @Volatile private var hornSteamLoopLoaded = false
    @Volatile private var hornVandeLoopLoaded = false
    @Volatile private var engineLoaded = false
    @Volatile private var clackLoaded = false
    @Volatile private var bellLoaded = false
    @Volatile private var chimeLoaded = false
    @Volatile private var hissLoaded = false
    @Volatile private var passWhooshLoaded = false
    @Volatile private var hornPendingHold = false
    private var lastBellTimeMs = 0L
    private var passingHornToggle = 0
    private val activeHornStreams = LinkedHashSet<Int>()

    private var activeTrain: Train? = null
    private var hornStreamId = 0
    private var engineStreamId = 0
    @Volatile private var released = false
    private var focusRequest: AudioFocusRequest? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS ||
            focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
        ) {
            pauseAll()
        }
    }

    init {
        initSoundPool()
    }

    /** Tracks the active train so "Auto (Match Locomotive)" picks the authentic horn. */
    fun setActiveTrainForHorn(train: Train?) {
        this.activeTrain = train
    }

    private fun resolveHornStyleIndex(): Int {
        val pref = saveManager.getHornStyle()
        if (pref in 1..4) return pref
        val t = activeTrain ?: return HORN_WAP_EXPRESS
        return when {
            t.isSteam -> HORN_STEAM_CHIME
            t.isCargo || !t.isElectric -> HORN_DIESEL_BASS
            t.id in setOf("vande_premium", "tejas_express", "shatabdi_superfast", "emu_suburban") -> HORN_VANDE_HIGH
            else -> HORN_WAP_EXPRESS
        }
    }

    private fun resolveHornSampleAndReady(): Pair<Int, Boolean> = when (resolveHornStyleIndex()) {
        HORN_DIESEL_BASS -> sfxHornDiesel to hornDieselLoaded
        HORN_STEAM_CHIME -> sfxHornSteam to hornSteamLoaded
        HORN_VANDE_HIGH -> sfxHornVande to hornVandeLoaded
        else -> sfxHornExpress to hornExpressLoaded
    }

    private fun resolveHornLoopSampleAndReady(): Pair<Int, Boolean> = when (resolveHornStyleIndex()) {
        HORN_DIESEL_BASS -> sfxHornDieselLoop to hornDieselLoopLoaded
        HORN_STEAM_CHIME -> sfxHornSteamLoop to hornSteamLoopLoaded
        HORN_VANDE_HIGH -> sfxHornVandeLoop to hornVandeLoopLoaded
        else -> sfxHornExpressLoop to hornExpressLoopLoaded
    }

    fun getHornBadgeText(): String = when (saveManager.getHornStyle()) {
        HORN_WAP_EXPRESS -> "WAP"
        HORN_DIESEL_BASS -> "DSL"
        HORN_STEAM_CHIME -> "STM"
        HORN_VANDE_HIGH -> "VND"
        else -> when (resolveHornStyleIndex()) {
            HORN_DIESEL_BASS -> "A·DSL"
            HORN_STEAM_CHIME -> "A·STM"
            HORN_VANDE_HIGH -> "A·VND"
            else -> "A·WAP"
        }
    }

    fun getHornAnnouncementTitle(): String = when (saveManager.getHornStyle()) {
        HORN_WAP_EXPRESS -> "Electric Dual-Tone (WAP)"
        HORN_DIESEL_BASS -> "Diesel / Heavy Bass"
        HORN_STEAM_CHIME -> "Steam Chime Whistle"
        HORN_VANDE_HIGH -> "Vande Bharat Hi-Speed"
        else -> when (resolveHornStyleIndex()) {
            HORN_DIESEL_BASS -> "Auto · Diesel / Heavy Bass"
            HORN_STEAM_CHIME -> "Auto · Steam Chime"
            HORN_VANDE_HIGH -> "Auto · Vande Chime"
            else -> "Auto · Electric Dual-Tone"
        }
    }

    private fun initSoundPool() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val pool = SoundPool.Builder()
            .setMaxStreams(10)
            .setAudioAttributes(attrs)
            .build()

        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status != 0 || released) return@setOnLoadCompleteListener
            when (sampleId) {
                sfxHornExpress -> hornExpressLoaded = true
                sfxHornDiesel -> hornDieselLoaded = true
                sfxHornSteam -> hornSteamLoaded = true
                sfxHornVande -> hornVandeLoaded = true
                sfxHornExpressLoop -> hornExpressLoopLoaded = true
                sfxHornDieselLoop -> hornDieselLoopLoaded = true
                sfxHornSteamLoop -> hornSteamLoopLoaded = true
                sfxHornVandeLoop -> hornVandeLoopLoaded = true
                sfxEngine -> engineLoaded = true
                sfxWheelClack -> clackLoaded = true
                sfxCrossingBell -> bellLoaded = true
                sfxStationChime -> chimeLoaded = true
                sfxBrakeHiss -> hissLoaded = true
                sfxTrainPassWhoosh -> passWhooshLoaded = true
            }
            val (targetSample, targetReady) = resolveHornLoopSampleAndReady()
            if (hornPendingHold && hornStreamId == 0 && sampleId == targetSample && targetReady) {
                startHornStream(loop = true)
            }
        }

        sfxHornExpress = pool.load(appContext, R.raw.horn_indian, 1)
        sfxHornDiesel = pool.load(appContext, R.raw.horn_cargo, 1)
        sfxHornSteam = pool.load(appContext, R.raw.horn_steam, 1)
        sfxHornVande = pool.load(appContext, R.raw.horn_vande, 1)
        sfxHornExpressLoop = pool.load(appContext, R.raw.horn_indian_loop, 1)
        sfxHornDieselLoop = pool.load(appContext, R.raw.horn_cargo_loop, 1)
        sfxHornSteamLoop = pool.load(appContext, R.raw.horn_steam_loop, 1)
        sfxHornVandeLoop = pool.load(appContext, R.raw.horn_vande_loop, 1)
        sfxEngine = pool.load(appContext, R.raw.engine_hum, 1)
        sfxWheelClack = pool.load(appContext, R.raw.wheel_clack, 1)
        sfxCrossingBell = pool.load(appContext, R.raw.crossing_bell, 1)
        sfxStationChime = pool.load(appContext, R.raw.station_chime, 1)
        sfxBrakeHiss = pool.load(appContext, R.raw.brake_hiss, 1)
        sfxTrainPassWhoosh = pool.load(appContext, R.raw.train_pass_whoosh, 1)
        soundPool = pool
    }

    private fun requestAudioFocus(): Boolean {
        val am = audioManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
                .also { focusRequest = it }
            am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(focusListener)
        }
    }

    fun startBackgroundMusic() {
        if (released) return
        val vol = saveManager.getMusicVolume()
        if (vol <= 0.01f) return
        requestAudioFocus()

        try {
            if (bgMusicPlayer == null) {
                bgMusicPlayer = MediaPlayer.create(appContext, R.raw.bg_music)?.apply {
                    isLooping = true
                    setVolume(vol * 0.24f, vol * 0.24f)
                    start()
                }
            } else if (bgMusicPlayer?.isPlaying == false) {
                bgMusicPlayer?.setVolume(vol * 0.24f, vol * 0.24f)
                bgMusicPlayer?.start()
            }
        } catch (_: IllegalStateException) {
        }
    }

    fun updateVolumes() {
        val mVol = saveManager.getMusicVolume()
        bgMusicPlayer?.let { player ->
            try {
                player.setVolume(mVol * 0.24f, mVol * 0.24f)
                if (mVol <= 0.01f && player.isPlaying) {
                    player.pause()
                } else if (mVol > 0.01f && !player.isPlaying) {
                    player.start()
                }
            } catch (_: IllegalStateException) {
            }
        }
    }

    /** Plays a single horn blast of the active horn style when loaded. */
    fun playHorn() {
        if (released || soundPool == null) return
        val v = saveManager.getSfxVolume()
        if (v <= 0.01f) return
        requestAudioFocus()
        val (sampleId, loaded) = resolveHornSampleAndReady()
        if (loaded && sampleId != 0) {
            soundPool?.play(sampleId, v, v, 2, 0, 1.0f)
        }
    }

    /** Starts continuous looping horn while the player holds down the horn control. */
    @Synchronized
    fun startHornLoop() {
        if (released || soundPool == null) return
        val v = saveManager.getSfxVolume()
        if (v <= 0.01f) return
        requestAudioFocus()
        hornPendingHold = true
        val (_, loaded) = resolveHornLoopSampleAndReady()
        if (loaded) {
            startHornStream(loop = true)
        } else {
            val (_, fallbackLoaded) = resolveHornSampleAndReady()
            if (fallbackLoaded) startHornStream(loop = true)
        }
    }

    @Synchronized
    private fun startHornStream(loop: Boolean) {
        val pool = soundPool ?: return
        if (loop && !hornPendingHold) return
        val v = saveManager.getSfxVolume()
        val (loopSample, loopReady) = if (loop) resolveHornLoopSampleAndReady() else resolveHornSampleAndReady()
        val (sampleId, loaded) = if (loopReady) loopSample to true else resolveHornSampleAndReady()
        if (v <= 0.01f || sampleId == 0 || !loaded) return
        stopAllHornStreamsLocked(pool)
        val sid = pool.play(sampleId, v, v, 3, if (loop) -1 else 0, 1.0f)
        hornStreamId = sid
        if (sid != 0 && loop) {
            activeHornStreams.add(sid)
        }
    }

    private fun stopAllHornStreamsLocked(pool: SoundPool) {
        if (hornStreamId != 0) {
            activeHornStreams.add(hornStreamId)
            hornStreamId = 0
        }
        for (sid in activeHornStreams) {
            try {
                pool.setLoop(sid, 0)
                pool.setVolume(sid, 0f, 0f)
                pool.stop(sid)
            } catch (_: Exception) {
            }
        }
        activeHornStreams.clear()
    }

    /** Stops every active hold-to-horn stream immediately on release, pause, or destroy. */
    @Synchronized
    fun stopHornLoop(@Suppress("UNUSED_PARAMETER") immediate: Boolean = true) {
        hornPendingHold = false
        val pool = soundPool ?: return
        stopAllHornStreamsLocked(pool)
    }

    fun playWheelClack(speedKmh: Float) {
        if (released || !clackLoaded) return
        val pool = soundPool ?: return
        val v = saveManager.getSfxVolume() * min(1f, 0.88f + (speedKmh / 140f))
        val rate = max(0.80f, min(1.55f, 0.85f + (speedKmh / 180f)))
        if (v > 0.01f) pool.play(sfxWheelClack, v, v, 1, 0, rate)
    }

    /** Plays a passing oncoming train horn on the adjacent track. */
    fun playPassingTrainHorn(isFreight: Boolean) {
        if (released) return
        val pool = soundPool ?: return
        val v = saveManager.getSfxVolume() * 0.78f
        if (v <= 0.01f) return
        passingHornToggle++
        val (sampleId, rate) = when {
            isFreight && hornDieselLoaded -> sfxHornDiesel to 0.92f
            !isFreight && (passingHornToggle % 2 == 0) && hornVandeLoaded -> sfxHornVande to 1.04f
            hornExpressLoaded -> sfxHornExpress to 1.05f
            else -> return
        }
        pool.play(sampleId, v, v * 0.85f, 2, 0, rate)
    }

    /** Plays aerodynamic rail-rush sound when an oncoming train passes close to the cab. */
    fun playTrainPassWhoosh(isFreight: Boolean) {
        if (released || !passWhooshLoaded) return
        val pool = soundPool ?: return
        val v = saveManager.getSfxVolume() * if (isFreight) 0.88f else 0.80f
        if (v <= 0.01f) return
        pool.play(sfxTrainPassWhoosh, v, v, 2, 0, if (isFreight) 0.90f else 1.10f)
    }

    fun playCrossingBell() {
        if (released || !bellLoaded) return
        val now = System.currentTimeMillis()
        if (now - lastBellTimeMs < 950L) return
        lastBellTimeMs = now
        val pool = soundPool ?: return
        val v = saveManager.getSfxVolume() * 0.88f
        if (v > 0.01f) pool.play(sfxCrossingBell, v, v, 2, 1, 1.0f)
    }

    fun playStationChime() {
        if (released || !chimeLoaded) return
        val pool = soundPool ?: return
        val v = saveManager.getSfxVolume()
        if (v > 0.01f) pool.play(sfxStationChime, v, v, 2, 0, 1.0f)
    }

    fun playBrakeHiss() {
        if (released || !hissLoaded) return
        val pool = soundPool ?: return
        val v = saveManager.getSfxVolume()
        if (v > 0.01f) pool.play(sfxBrakeHiss, v, v, 1, 0, 1.0f)
    }

    fun updateEngineSound(speedKmh: Float, throttleNotch: Int) {
        if (released || !engineLoaded) return
        val pool = soundPool ?: return
        val sfx = saveManager.getSfxVolume()
        if (sfx <= 0.01f) {
            if (engineStreamId != 0) {
                pool.stop(engineStreamId)
                engineStreamId = 0
            }
            return
        }
        val vol = sfx * min(1.0f, 0.72f + (throttleNotch * 0.032f) + (speedKmh / 260f))
        val pitch = max(0.88f, min(1.34f, 0.88f + (throttleNotch * 0.032f) + (speedKmh / 360f)))
        if (engineStreamId == 0) {
            engineStreamId = pool.play(sfxEngine, vol, vol, 0, -1, pitch)
        } else {
            pool.setVolume(engineStreamId, vol, vol)
            pool.setRate(engineStreamId, pitch)
        }
    }

    fun pauseAll() {
        stopHornLoop(immediate = true)
        try {
            if (bgMusicPlayer?.isPlaying == true) {
                bgMusicPlayer?.pause()
            }
        } catch (_: IllegalStateException) {
        }
        soundPool?.autoPause()
    }

    fun resumeAll() {
        if (released) return
        soundPool?.autoResume()
        startBackgroundMusic()
    }

    fun release() {
        released = true
        stopHornLoop(immediate = true)
        abandonAudioFocus()
        bgMusicPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
                player.release()
            } catch (_: Exception) {
            }
        }
        bgMusicPlayer = null
        soundPool?.release()
        soundPool = null
    }

    companion object {
        const val HORN_AUTO = 0
        const val HORN_WAP_EXPRESS = 1
        const val HORN_DIESEL_BASS = 2
        const val HORN_STEAM_CHIME = 3
        const val HORN_VANDE_HIGH = 4
    }
}
