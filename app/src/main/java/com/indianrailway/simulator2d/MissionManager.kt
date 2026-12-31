package com.indianrailway.simulator2d

import com.indianrailway.simulator2d.LevelManager.GameMode
import com.indianrailway.simulator2d.LevelManager.LevelConfig
import com.indianrailway.simulator2d.LevelManager.SignalAspect
import com.indianrailway.simulator2d.LevelManager.SignalFeature
import com.indianrailway.simulator2d.LevelManager.StationFeature
import com.indianrailway.simulator2d.LevelManager.WorldTrack
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Evaluates live mission progression, signal compliance, speed restrictions,
 * scheduled station stops, boarding timers, 3-star ratings, and daily challenges.
 */
class MissionManager(
    private val config: LevelConfig,
    private val activeMode: GameMode,
    private val track: WorldTrack,
    private val listener: MissionListener?
) {

    interface MissionListener {
        fun onAnnouncement(message: String, isAlert: Boolean)
        fun onStationChime()
        fun onMissionCompleted(result: MissionResult)
        fun onMissionFailed(reason: String)
    }

    data class MissionResult(
        @JvmField val success: Boolean,
        @JvmField val stars: Int,
        @JvmField val coinsEarned: Int,
        @JvmField val elapsedSeconds: Float,
        @JvmField val distanceMeters: Float,
        @JvmField val maxSpeedKmh: Float,
        @JvmField val smoothnessPercent: Float,
        @JvmField val summary: String
    )

    data class DailyMission(
        @JvmField val id: String,
        @JvmField val title: String,
        @JvmField val description: String,
        @JvmField val rewardCoins: Int,
        @JvmField val target: Int,
        @JvmField val progress: Int,
        @JvmField val claimed: Boolean
    )

    data class Achievement(
        @JvmField val id: String,
        @JvmField val title: String,
        @JvmField val description: String,
        @JvmField val rewardCoins: Int,
        @JvmField val unlocked: Boolean
    )

    private var elapsedSeconds = 0f
    private var boardingTimer = 0f
    private var currentlyBoarding = false
    private var boardingStation: StationFeature? = null

    private var overspeedViolations = 0
    private var signalViolations = 0
    private var overspeedCooldown = 0f
    private var currentSpeedLimitKmh: Float = config.baseSpeedLimitKmh.toFloat()

    private var ended = false
    private var nextStationIndex = 1
    private var endlessDistanceMeters = 0f
    private var endlessNextCheckpoint = 1500f

    fun update(dt: Float, physics: TrainPhysics) {
        if (ended) return

        elapsedSeconds += dt
        if (overspeedCooldown > 0f) overspeedCooldown -= dt

        val pos = physics.getPositionMeters()
        val speedKmh = physics.getSpeedKmh()

        for (sig in track.signals) {
            if (sig.aspect == SignalAspect.RED) {
                sig.cycleTimer += dt
                if (sig.cycleTimer >= 7.5f) {
                    sig.aspect = SignalAspect.YELLOW
                    sig.cycleTimer = 0f
                }
            } else if (sig.aspect == SignalAspect.YELLOW) {
                sig.cycleTimer += dt
                if (sig.cycleTimer >= 11.0f) {
                    sig.aspect = SignalAspect.GREEN
                    sig.cycleTimer = 0f
                }
            }

            if (!sig.passedChecked && pos >= sig.positionMeters) {
                sig.passedChecked = true
                if (sig.aspect == SignalAspect.RED && speedKmh > 6f) {
                    signalViolations++
                    physics.applyPenaltySmoothness(18f)
                    listener?.onAnnouncement("SPAD WARNING! Passed RED Signal!", true)
                    if (activeMode == GameMode.REAL_LIFE) {
                        physics.engageEmergencyBrake()
                        listener?.onAnnouncement("SPAD! Auto Emergency Brake Engaged!", true)
                    }
                    if (activeMode != GameMode.FREE_DRIVE && signalViolations >= 2) {
                        failMission("Passed multiple RED signals against danger aspect.")
                        return
                    }
                } else if (sig.aspect == SignalAspect.YELLOW && speedKmh > 65f) {
                    physics.applyPenaltySmoothness(6f)
                    listener?.onAnnouncement("Caution: Reduce speed at Yellow signal!", true)
                }
            }
        }

        currentSpeedLimitKmh = config.baseSpeedLimitKmh.toFloat()
        for (zone in track.speedZones) {
            if (pos >= zone.startMeters && pos <= zone.endMeters) {
                currentSpeedLimitKmh = min(currentSpeedLimitKmh, zone.limitKmh.toFloat())
            }
        }
        val nextSig = getNextSignal(pos)
        if (nextSig != null && (nextSig.positionMeters - pos) < 350f) {
            if (nextSig.aspect == SignalAspect.YELLOW) {
                currentSpeedLimitKmh = min(currentSpeedLimitKmh, 60f)
            } else if (nextSig.aspect == SignalAspect.RED) {
                currentSpeedLimitKmh = min(currentSpeedLimitKmh, 35f)
            }
        }

        if (speedKmh > currentSpeedLimitKmh + 8f && overspeedCooldown <= 0f) {
            overspeedViolations++
            overspeedCooldown = 3.0f
            physics.applyPenaltySmoothness(6f)
            listener?.onAnnouncement("OVERSPEED! Limit is ${currentSpeedLimitKmh.toInt()} km/h", true)
        }

        if (activeMode != GameMode.FREE_DRIVE && activeMode != GameMode.ENDLESS) {
            val limit = if (activeMode == GameMode.TIME_CHALLENGE) {
                config.timeLimitSeconds * 0.85f
            } else {
                config.timeLimitSeconds.toFloat()
            }
            if (elapsedSeconds > limit) {
                failMission("Schedule deadline exceeded before reaching ${config.toStation}.")
                return
            }
        }

        if (physics.getEnergyPercent() <= 0f && speedKmh < 1.0f) {
            if (activeMode == GameMode.FREE_DRIVE) {
                physics.refuelPartial(50f)
            } else {
                failMission("Out of traction energy/fuel before completing route.")
                return
            }
        }

        if (activeMode == GameMode.ENDLESS) {
            endlessDistanceMeters = pos
            if (endlessDistanceMeters >= endlessNextCheckpoint) {
                endlessNextCheckpoint += 1500f
                physics.refuelPartial(25f)
                listener?.onStationChime()
                listener?.onAnnouncement("Checkpoint reached! +25% Energy Restored", false)
            }
            return
        }

        if (nextStationIndex < track.stations.size) {
            val target = track.stations[nextStationIndex]
            val distToStop = target.stopTargetMeters - pos

            if (distToStop < -130f && !target.visited) {
                if (target.isFinalDestination) {
                    failMission("Overshot terminal platform at ${target.name}!")
                } else {
                    target.visited = true
                    nextStationIndex++
                    physics.applyPenaltySmoothness(20f)
                    listener?.onAnnouncement("Missed scheduled halt at ${target.name}!", true)
                }
                return
            }

            val inPlatformZone = abs(distToStop) <= 105f
            if (inPlatformZone && speedKmh < 1.0f && !target.visited) {
                if (!currentlyBoarding) {
                    currentlyBoarding = true
                    boardingStation = target
                    boardingTimer = 3.5f
                    physics.setDoorsOpen(true)
                    listener?.onStationChime()
                    val actionWord = if (physics.getTrain().isCargo) {
                        "Unloading/Loading Cargo at "
                    } else {
                        "Boarding Passengers at "
                    }
                    listener?.onAnnouncement("$actionWord${target.name}...", false)
                } else if (boardingStation == target) {
                    boardingTimer -= dt
                    if (boardingTimer <= 0f) {
                        currentlyBoarding = false
                        target.visited = true
                        physics.setDoorsOpen(false)
                        if (target.isFinalDestination) {
                            completeMission(physics, abs(distToStop))
                        } else {
                            nextStationIndex++
                            listener?.onAnnouncement(
                                "Doors closed! Depart ${target.name} for ${getNextStationName()}",
                                false
                            )
                        }
                    }
                }
            }
        }
    }

    private fun completeMission(physics: TrainPhysics, stopErrorMeters: Float) {
        ended = true
        var stars = 3
        if (overspeedViolations > 2 || signalViolations > 0 || stopErrorMeters > 55f || physics.getSmoothnessScore() < 65f) {
            stars = 2
        }
        if (overspeedViolations > 5 || stopErrorMeters > 85f || physics.getSmoothnessScore() < 40f) {
            stars = 1
        }

        val bonus = ((physics.getSmoothnessScore() / 100f) * 80f).roundToInt() + (stars * 40)
        var coins = config.rewardCoins + bonus
        if (activeMode == GameMode.REAL_LIFE || physics.isRealLifeMode()) {
            coins = (coins * 1.35f).roundToInt()
        }
        if (activeMode == GameMode.FREE_DRIVE) {
            coins = max(80, config.rewardCoins / 2)
        }

        val summary = String.format(
            Locale.US,
            "Stopped %.1fm from marker • Smoothness %.0f%%",
            stopErrorMeters,
            physics.getSmoothnessScore()
        )

        listener?.onMissionCompleted(
            MissionResult(
                true, stars, coins, elapsedSeconds,
                physics.getPositionMeters(), physics.getMaxRecordedSpeedKmh(),
                physics.getSmoothnessScore(), summary
            )
        )
    }

    private fun failMission(reason: String) {
        ended = true
        listener?.onMissionFailed(reason)
    }

    fun getNextSignal(currentPos: Float): SignalFeature? =
        track.signals.firstOrNull { it.positionMeters > currentPos - 15f }

    fun getNextStation(): StationFeature {
        return if (nextStationIndex < track.stations.size) {
            track.stations[nextStationIndex]
        } else {
            track.stations[track.stations.size - 1]
        }
    }

    fun getNextStationName(): String = getNextStation().name

    fun getCurrentSpeedLimitKmh(): Float = currentSpeedLimitKmh
    fun getElapsedSeconds(): Float = elapsedSeconds

    fun getRemainingSeconds(): Float {
        if (activeMode == GameMode.FREE_DRIVE || activeMode == GameMode.ENDLESS) return 999f
        val limit = if (activeMode == GameMode.TIME_CHALLENGE) {
            config.timeLimitSeconds * 0.85f
        } else {
            config.timeLimitSeconds.toFloat()
        }
        return max(0f, limit - elapsedSeconds)
    }

    fun isCurrentlyBoarding(): Boolean = currentlyBoarding
    fun getBoardingTimer(): Float = boardingTimer
    fun getOverspeedViolations(): Int = overspeedViolations

    companion object {
        @JvmStatic
        fun getDailyMissions(save: GameSaveManager): List<DailyMission> = listOf(
            DailyMission(
                "daily_runs", "Daily Duty", "Complete 2 railway runs today",
                250, 2, save.getDailyRunsCompleted(), save.isDailyMissionClaimed("daily_runs")
            ),
            DailyMission(
                "daily_dist", "Long Haul", "Drive 15 km across Indian routes",
                300, 15, save.getDailyDistanceKm().roundToInt(), save.isDailyMissionClaimed("daily_dist")
            ),
            DailyMission(
                "daily_stars", "Master Pilot", "Earn 3 stars on any level",
                350, 1, save.getDailyThreeStars(), save.isDailyMissionClaimed("daily_stars")
            )
        )

        @JvmStatic
        fun getAchievements(save: GameSaveManager): List<Achievement> = listOf(
            Achievement(
                "ach_first", "First Departure", "Complete Level 1: Rajkot to Wankaner",
                150, save.isAchievementUnlocked("ach_first")
            ),
            Achievement(
                "ach_5levels", "Division Driver", "Unlock 5 railway routes",
                300, save.isAchievementUnlocked("ach_5levels")
            ),
            Achievement(
                "ach_10levels", "Mountain Conqueror", "Reach Level 10 Mountain Railway",
                500, save.isAchievementUnlocked("ach_10levels")
            ),
            Achievement(
                "ach_25levels", "Grand Trunk Veteran", "Reach Level 25 across Indian Corridors",
                800, save.isAchievementUnlocked("ach_25levels")
            ),
            Achievement(
                "ach_50levels", "Centenary Chief Pilot", "Complete all 50 Indian Railway levels",
                1500, save.isAchievementUnlocked("ach_50levels")
            ),
            Achievement(
                "ach_3trains", "Fleet Collector", "Own at least 3 locomotives",
                400, save.isAchievementUnlocked("ach_3trains")
            ),
            Achievement(
                "ach_50km", "Iron Horse Veteran", "Drive 50 km total distance",
                600, save.isAchievementUnlocked("ach_50km")
            ),
            Achievement(
                "ach_smooth", "Velvet Braking", "Finish a mission with 95%+ smoothness",
                350, save.isAchievementUnlocked("ach_smooth")
            )
        )
    }
}

// Daily challenge tracking and route-based mission objective notes
