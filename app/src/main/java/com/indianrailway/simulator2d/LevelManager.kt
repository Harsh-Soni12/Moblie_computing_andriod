package com.indianrailway.simulator2d

import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Defines all 7 game modes, 50 progressive Indian Railway levels,
 * and deterministic track features (stations, signals, speed boards, bridges, tunnels, crossings).
 */
object LevelManager {

    const val TOTAL_LEVELS = 50

    enum class GameMode(@JvmField val title: String, @JvmField val description: String) {
        CAREER("Career Mode", "Complete official Indian Railways missions and unlock routes."),
        REAL_LIFE("Real Life Mode", "Authentic Indian Railways physics, cab telemetry, weather grip, and realistic visuals."),
        FREE_DRIVE("Free Driving", "Relaxed scenic driving with custom weather and time of day."),
        CARGO_DELIVERY("Cargo Delivery", "Haul heavy freight safely within tight braking margins."),
        PASSENGER_TRANSPORT("Passenger Transport", "Pick up and drop off passengers smoothly on schedule."),
        TIME_CHALLENGE("Time Challenge", "Beat aggressive express timetables without overspeeding."),
        ENDLESS("Endless Railway", "Non-stop procedural Indian rail corridor with dynamic weather.")
    }

    enum class WeatherType { CLEAR, RAIN, FOG, STORM, SNOW }
    enum class TimeOfDay { DAY, SUNSET, NIGHT, DYNAMIC }
    enum class SceneryTheme { PLAINS, DESERT, COASTAL, MOUNTAIN, URBAN, FOREST_GHAT, SNOW_HIMALAYA }
    enum class SignalAspect { GREEN, DOUBLE_YELLOW, YELLOW, RED }

    data class StationFeature(
        @JvmField val name: String,
        @JvmField val code: String,
        @JvmField val stopTargetMeters: Float,
        @JvmField val isFinalDestination: Boolean
    ) {
        @JvmField val lengthMeters: Float = 240f
        @JvmField val startMeters: Float = stopTargetMeters - 170f
        @JvmField var visited: Boolean = false
    }

    data class SignalFeature(
        @JvmField val positionMeters: Float,
        @JvmField var aspect: SignalAspect
    ) {
        @JvmField var cycleTimer: Float = 0f
        @JvmField var passedChecked: Boolean = false
    }

    data class SpeedZone(
        @JvmField val startMeters: Float,
        @JvmField val endMeters: Float,
        @JvmField val limitKmh: Int
    )

    data class SceneryStructure(
        @JvmField val type: Type,
        @JvmField val startMeters: Float,
        @JvmField val endMeters: Float
    ) {
        enum class Type { BRIDGE, TUNNEL, CROSSING }
        @JvmField var bellPlayed: Boolean = false
    }

    data class LevelConfig(
        @JvmField val levelNumber: Int,
        @JvmField val challengeTitle: String,
        @JvmField val fromStation: String,
        @JvmField val toStation: String,
        @JvmField val totalDistanceMeters: Float,
        @JvmField val timeLimitSeconds: Int,
        @JvmField val baseSpeedLimitKmh: Int,
        @JvmField val mode: GameMode,
        @JvmField val weather: WeatherType,
        @JvmField val timeOfDay: TimeOfDay,
        @JvmField val theme: SceneryTheme,
        @JvmField val intermediateStops: Int,
        @JvmField val rewardCoins: Int,
        @JvmField val difficulty: Int,
        @JvmField val briefing: String
    ) {
        fun getRouteDisplay(): String = "$fromStation – $toStation"
    }

    class WorldTrack {
        @JvmField val stations: MutableList<StationFeature> = ArrayList()
        @JvmField val signals: MutableList<SignalFeature> = ArrayList()
        @JvmField val speedZones: MutableList<SpeedZone> = ArrayList()
        @JvmField val structures: MutableList<SceneryStructure> = ArrayList()
    }

    private val INTERMEDIATE_POOL = arrayOf(
        arrayOf("Bharuch Jn", "BH"), arrayOf("Anand Jn", "ANND"), arrayOf("Lonavala", "LNL"), arrayOf("Alwar", "AWR"),
        arrayOf("Katpadi Jn", "KPD"), arrayOf("Itarsi Jn", "ET"), arrayOf("Ratnagiri", "RN"), arrayOf("Kharagpur", "KGP"),
        arrayOf("Mathura Jn", "MTJ"), arrayOf("Guntur Jn", "GNT"), arrayOf("Asansol", "ASN"), arrayOf("Kazipet", "KZJ")
    )

    private val LEVELS: List<LevelConfig> by lazy {
        val levels = mutableListOf(
            LevelConfig(
                1, "First Journey", "Rajkot", "Wankaner",
                3600f, 225, 90, GameMode.CAREER, WeatherType.CLEAR, TimeOfDay.DAY,
                SceneryTheme.PLAINS, 0, 150, 1,
                "Depart Rajkot smoothly and stop accurately on the platform at Wankaner."
            ),
            LevelConfig(
                2, "Station Departure", "Wankaner", "Surendranagar",
                4300f, 260, 95, GameMode.PASSENGER_TRANSPORT, WeatherType.CLEAR, TimeOfDay.DAY,
                SceneryTheme.PLAINS, 1, 180, 1,
                "Make one intermediate passenger halt and arrive at Surendranagar on time."
            ),
            LevelConfig(
                3, "Control the Speed", "Rajkot", "Jamnagar",
                4900f, 280, 90, GameMode.CAREER, WeatherType.CLEAR, TimeOfDay.SUNSET,
                SceneryTheme.COASTAL, 1, 210, 2,
                "Observe bridge speed limits along the coastal belt toward Jamnagar."
            ),
            LevelConfig(
                4, "Perfect Station Stop", "Ahmedabad", "Vadodara",
                5500f, 295, 110, GameMode.PASSENGER_TRANSPORT, WeatherType.CLEAR, TimeOfDay.DAY,
                SceneryTheme.URBAN, 1, 240, 2,
                "Drive a high-density Gujarat corridor with precision platform braking."
            ),
            LevelConfig(
                5, "Passenger Express", "Vadodara", "Surat",
                6100f, 305, 115, GameMode.TIME_CHALLENGE, WeatherType.RAIN, TimeOfDay.DAY,
                SceneryTheme.PLAINS, 1, 280, 2,
                "Monsoon showers reduce rail adhesion. Brake earlier before Surat!"
            ),
            LevelConfig(
                6, "Signal Challenge", "Rajkot", "Ahmedabad",
                6800f, 340, 110, GameMode.CAREER, WeatherType.CLEAR, TimeOfDay.SUNSET,
                SceneryTheme.URBAN, 2, 320, 3,
                "Multiple yellow and red signals guard junctions into Ahmedabad."
            ),
            LevelConfig(
                7, "Night Journey", "Mumbai", "Pune",
                7400f, 360, 100, GameMode.CAREER, WeatherType.RAIN, TimeOfDay.NIGHT,
                SceneryTheme.MOUNTAIN, 1, 370, 3,
                "Switch on headlights! Climb the Bhor Ghat tunnels through night rain."
            ),
            LevelConfig(
                8, "Desert Express", "Delhi", "Jaipur",
                7800f, 350, 120, GameMode.TIME_CHALLENGE, WeatherType.CLEAR, TimeOfDay.DAY,
                SceneryTheme.DESERT, 1, 400, 3,
                "Maintain express speed across Rajasthan while obeying crossing limits."
            ),
            LevelConfig(
                9, "Express Run", "Chennai", "Bengaluru",
                8400f, 365, 125, GameMode.PASSENGER_TRANSPORT, WeatherType.CLEAR, TimeOfDay.DYNAMIC,
                SceneryTheme.MOUNTAIN, 2, 440, 3,
                "Transition from sunlit plains into dusk as you climb toward Bengaluru."
            ),
            LevelConfig(
                10, "Mountain Railway", "Kalka", "Shimla",
                7200f, 395, 70, GameMode.CAREER, WeatherType.FOG, TimeOfDay.DAY,
                SceneryTheme.MOUNTAIN, 2, 520, 4,
                "Steep mountain gradients, narrow bridges, dense fog, and tight curves."
            )
        )

        val extraRoutes = arrayOf(
            arrayOf("Delhi", "Agra", "Taj Superfast Sprint", "DESERT", "CLEAR", "DAY", "TIME_CHALLENGE"),
            arrayOf("Jaipur", "Ajmer", "Aravalli Freight Haul", "DESERT", "CLEAR", "SUNSET", "CARGO_DELIVERY"),
            arrayOf("Mumbai", "Nashik", "Thull Ghat Climb", "MOUNTAIN", "RAIN", "NIGHT", "CAREER"),
            arrayOf("Howrah", "Kharagpur", "Eastern Mainline", "URBAN", "CLEAR", "DAY", "PASSENGER_TRANSPORT"),
            arrayOf("Nagpur", "Bhopal", "Satpura Night Mail", "MOUNTAIN", "FOG", "NIGHT", "CAREER"),
            arrayOf("Kochi", "Trivandrum", "Backwater Monsoon Run", "COASTAL", "STORM", "DAY", "PASSENGER_TRANSPORT"),
            arrayOf("Ratnagiri", "Madgaon", "Konkan Viaducts", "COASTAL", "RAIN", "DYNAMIC", "CAREER"),
            arrayOf("Pune", "Solapur", "Deccan Coal Express", "PLAINS", "CLEAR", "SUNSET", "CARGO_DELIVERY"),
            arrayOf("Patna", "Varanasi", "Ganga Bridge Crossing", "PLAINS", "FOG", "DAY", "CAREER"),
            arrayOf("Bengaluru", "Mysuru", "Wodeyar Express", "URBAN", "CLEAR", "DAY", "TIME_CHALLENGE"),
            arrayOf("Vijayawada", "Visakhapatnam", "Coromandel Freight", "COASTAL", "RAIN", "NIGHT", "CARGO_DELIVERY"),
            arrayOf("Guwahati", "Siliguri", "Dooars Fog Corridor", "MOUNTAIN", "FOG", "DAY", "CAREER"),
            arrayOf("Lucknow", "Kanpur", "Awadh Commuter Rush", "URBAN", "CLEAR", "SUNSET", "PASSENGER_TRANSPORT"),
            arrayOf("Bhopal", "Jhansi", "Bundelkhand Superfast", "PLAINS", "CLEAR", "NIGHT", "TIME_CHALLENGE"),
            arrayOf("Jammu", "Udhampur", "Shivalik Tunnel Line", "MOUNTAIN", "RAIN", "DAY", "CAREER"),
            arrayOf("Surat", "Mumbai", "Western Quadruple Line", "URBAN", "STORM", "NIGHT", "PASSENGER_TRANSPORT"),
            arrayOf("Bilaspur", "Raipur", "Heavy Ore Corridor", "PLAINS", "CLEAR", "DAY", "CARGO_DELIVERY"),
            arrayOf("Hyderabad", "Secunderabad", "Twin-City Express", "URBAN", "FOG", "NIGHT", "TIME_CHALLENGE"),
            arrayOf("Madurai", "Rameswaram", "Pamban Sea Bridge", "COASTAL", "STORM", "SUNSET", "CAREER"),
            arrayOf("New Delhi", "Mumbai Central", "Grand Rajdhani Finale", "URBAN", "RAIN", "DYNAMIC", "CAREER"),
            arrayOf("Jammu", "Banihal", "Pir Panjal Snow Pass", "SNOW_HIMALAYA", "SNOW", "DAY", "CAREER"),
            arrayOf("Udhampur", "Katra", "Chenab Steel Viaduct", "SNOW_HIMALAYA", "CLEAR", "SUNSET", "REAL_LIFE"),
            arrayOf("Siliguri", "Darjeeling", "Himalayan Mist Climb", "FOREST_GHAT", "FOG", "DAY", "CAREER"),
            arrayOf("Vasco", "Londa", "Dudhsagar Waterfall Ghat", "FOREST_GHAT", "RAIN", "DAY", "PASSENGER_TRANSPORT"),
            arrayOf("Jaisalmer", "Jodhpur", "Thar Golden Mirage", "DESERT", "CLEAR", "SUNSET", "TIME_CHALLENGE"),
            arrayOf("Guwahati", "Dibrugarh", "Brahmaputra Express", "FOREST_GHAT", "STORM", "DYNAMIC", "CARGO_DELIVERY"),
            arrayOf("Banihal", "Baramulla", "Kashmir Snow Valley", "SNOW_HIMALAYA", "SNOW", "NIGHT", "REAL_LIFE"),
            arrayOf("Rishikesh", "Karnaprayag", "Devbhoomi Tunnel Line", "MOUNTAIN", "FOG", "DAY", "CAREER"),
            arrayOf("Coorg", "Mangaluru", "Sahyadri Canopy Haul", "FOREST_GHAT", "RAIN", "SUNSET", "CARGO_DELIVERY"),
            arrayOf("Kanyakumari", "New Delhi", "Bharat Maha Express Finale", "SNOW_HIMALAYA", "CLEAR", "DYNAMIC", "REAL_LIFE"),
            arrayOf("Varanasi", "New Delhi", "Vande Bharat Dawn Sprint", "PLAINS", "CLEAR", "DAY", "TIME_CHALLENGE"),
            arrayOf("Howrah", "Digha", "Sundarbans Coastal Mail", "COASTAL", "RAIN", "SUNSET", "PASSENGER_TRANSPORT"),
            arrayOf("Bikaner", "Jodhpur", "Thar Night Express", "DESERT", "CLEAR", "NIGHT", "CAREER"),
            arrayOf("Agra", "Bhopal", "Bhopal Shatabdi Dash", "PLAINS", "FOG", "DAY", "TIME_CHALLENGE"),
            arrayOf("Dhanbad", "Mughalsarai", "Eastern Coal Mega Haul", "URBAN", "STORM", "NIGHT", "CARGO_DELIVERY"),
            arrayOf("Mettupalayam", "Ooty", "Nilgiri Rack Ghat Climb", "FOREST_GHAT", "FOG", "DAY", "REAL_LIFE"),
            arrayOf("Madgaon", "Mangaluru", "Konkan Emerald Monsoon", "COASTAL", "STORM", "DYNAMIC", "CAREER"),
            arrayOf("Baramulla", "Srinagar", "Kargil Foothills Supply", "SNOW_HIMALAYA", "SNOW", "SUNSET", "CARGO_DELIVERY"),
            arrayOf("Mumbai", "Ahmedabad", "Western High-Speed Corridor", "URBAN", "CLEAR", "DYNAMIC", "TIME_CHALLENGE"),
            arrayOf("Dibrugarh", "Kanyakumari", "Trans-India Golden Centenary", "MOUNTAIN", "STORM", "DYNAMIC", "REAL_LIFE")
        )

        extraRoutes.forEachIndexed { i, r ->
            val lvl = 11 + i
            val theme = SceneryTheme.valueOf(r[3])
            val weather = WeatherType.valueOf(r[4])
            val tod = TimeOfDay.valueOf(r[5])
            val mode = GameMode.valueOf(r[6])

            val dist = 6800f + (i * 380f)
            val maxSpd = if (mode == GameMode.CARGO_DELIVERY) 95 else min(160, 105 + (i * 3))
            val timeLim = ((dist / (maxSpd / 3.6f)) * 1.48f).roundToInt() + 45
            val stops = if (lvl == 30 || lvl == 40 || lvl == 50) 3 else if (lvl % 3 == 0) 2 else 1
            val coins = 480 + (i * 45)
            val diff = min(5, 3 + (i / 7))

            levels.add(
                LevelConfig(
                    lvl, r[2], r[0], r[1], dist, timeLim, maxSpd,
                    mode, weather, tod, theme, stops, coins, diff,
                    "Operate ${r[2]} from ${r[0]} to ${r[1]} safely on schedule."
                )
            )
        }
        levels
    }

    @JvmStatic
    fun getAllLevels(): List<LevelConfig> = LEVELS

    @JvmStatic
    fun getLevel(levelNumber: Int): LevelConfig {
        val idx = max(0, min(LEVELS.size - 1, levelNumber - 1))
        return LEVELS[idx]
    }

    @JvmStatic
    fun generateTrack(config: LevelConfig): WorldTrack {
        val track = WorldTrack()
        val rng = Random(config.levelNumber * 7919L + 101L)

        val origin = StationFeature(config.fromStation, makeCode(config.fromStation), 120f, false)
        origin.visited = true
        track.stations.add(origin)

        if (config.intermediateStops > 0) {
            val step = (config.totalDistanceMeters - 700f) / (config.intermediateStops + 1)
            for (i in 1..config.intermediateStops) {
                val pos = (((350f + step * i) / 50f).roundToInt() * 50f)
                val st = INTERMEDIATE_POOL[(config.levelNumber + i) % INTERMEDIATE_POOL.size]
                track.stations.add(StationFeature(st[0], st[1], pos, false))
            }
        }

        track.stations.add(
            StationFeature(config.toStation, makeCode(config.toStation), config.totalDistanceMeters, true)
        )

        var cursor = 560f
        var lastCrossingPos = -999f
        var placedEarlyCrossing = false
        while (cursor < config.totalDistanceMeters - 460f) {
            if (!isNearAnyStation(track.stations, cursor, 260f)) {
                val needCrossing = !placedEarlyCrossing || (cursor - lastCrossingPos >= 780f)
                val roll = rng.nextInt(3)
                if (!needCrossing && roll == 0 && (config.theme == SceneryTheme.MOUNTAIN || config.levelNumber >= 5)) {
                    val len = 220f + rng.nextInt(140)
                    if (!isNearAnyStation(track.stations, cursor + len * 0.5f, 240f)) {
                        track.structures.add(SceneryStructure(SceneryStructure.Type.TUNNEL, cursor, cursor + len))
                        track.speedZones.add(
                            SpeedZone(cursor - 120f, cursor + len + 40f, max(55, config.baseSpeedLimitKmh - 25))
                        )
                        cursor += len + 300f
                        continue
                    }
                } else if (!needCrossing && roll == 1) {
                    val len = 240f + rng.nextInt(160)
                    if (!isNearAnyStation(track.stations, cursor + len * 0.5f, 240f)) {
                        track.structures.add(SceneryStructure(SceneryStructure.Type.BRIDGE, cursor, cursor + len))
                        track.speedZones.add(
                            SpeedZone(cursor - 100f, cursor + len + 40f, max(60, config.baseSpeedLimitKmh - 20))
                        )
                        cursor += len + 280f
                        continue
                    }
                } else {
                    track.structures.add(SceneryStructure(SceneryStructure.Type.CROSSING, cursor, cursor + 44f))
                    lastCrossingPos = cursor
                    placedEarlyCrossing = true
                    cursor += 340f
                    continue
                }
            }
            cursor += 220f
        }

        var sigPos = 680f
        while (sigPos < config.totalDistanceMeters - 300f) {
            if (!isNearAnyStation(track.stations, sigPos, 180f)) {
                var initial = SignalAspect.GREEN
                if (config.difficulty >= 2 && rng.nextFloat() < 0.35f) {
                    initial = SignalAspect.YELLOW
                } else if (config.difficulty >= 3 && rng.nextFloat() < 0.22f) {
                    initial = SignalAspect.RED
                }
                track.signals.add(SignalFeature(sigPos, initial))
            }
            sigPos += 760f
        }

        return track
    }

    private fun isNearAnyStation(stations: List<StationFeature>, pos: Float, margin: Float): Boolean =
        stations.any { abs(pos - it.stopTargetMeters) < margin }

    private fun makeCode(name: String): String {
        val clean = name.replace(Regex("[^A-Za-z]"), "").uppercase()
        return if (clean.length >= 3) clean.substring(0, 3) else clean
    }
}

// Route segment distance milestones and track speed limit rule notes

// Level completion star rating thresholds and coin reward payout notes
