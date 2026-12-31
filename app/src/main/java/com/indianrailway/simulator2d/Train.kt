package com.indianrailway.simulator2d

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Represents a locomotive + consist configuration (Steam, Diesel, Electric, Cargo, Premium),
 * including performance ratings, visual livery colors, and upgrade levels.
 */
data class Train(
    @JvmField val id: String,
    @JvmField val name: String,
    @JvmField val locoCode: String,
    @JvmField val category: Category,
    @JvmField val description: String,
    @JvmField val unlockCost: Int,
    @JvmField val isElectric: Boolean,
    @JvmField val isSteam: Boolean = false,
    @JvmField val isCargo: Boolean,
    @JvmField val coachCount: Int,
    @JvmField val capacity: Int,
    @JvmField val baseMaxSpeedKmh: Float,
    @JvmField val baseAcceleration: Float,
    @JvmField val baseBraking: Float,
    @JvmField val energyEfficiency: Float,
    @JvmField val primaryColor: Int,
    @JvmField val secondaryColor: Int,
    @JvmField val stripeColor: Int,
    @JvmField val coachColor: Int
) {
    enum class Category(@JvmField val label: String) {
        STEAM("Steam Locomotive"),
        PASSENGER("Passenger Train"),
        EXPRESS("Express Train"),
        SUPERFAST("Superfast Train"),
        ELECTRIC("Electric Locomotive"),
        DIESEL("Diesel Locomotive"),
        CARGO("Cargo Goods Train"),
        PREMIUM("Premium Long-Distance")
    }

    constructor(
        id: String, name: String, locoCode: String, category: Category, description: String,
        unlockCost: Int, isElectric: Boolean, isCargo: Boolean, coachCount: Int, capacity: Int,
        baseMaxSpeedKmh: Float, baseAcceleration: Float, baseBraking: Float, energyEfficiency: Float,
        primaryColor: Int, secondaryColor: Int, stripeColor: Int, coachColor: Int
    ) : this(
        id, name, locoCode, category, description,
        unlockCost, isElectric, false, isCargo, coachCount, capacity,
        baseMaxSpeedKmh, baseAcceleration, baseBraking, energyEfficiency,
        primaryColor, secondaryColor, stripeColor, coachColor
    )

    fun getEffectiveMaxSpeed(speedUpgradeLevel: Int): Float =
        baseMaxSpeedKmh + (speedUpgradeLevel * 8f)

    fun getEffectiveAcceleration(accelUpgradeLevel: Int): Float =
        baseAcceleration * (1f + accelUpgradeLevel * 0.10f)

    fun getEffectiveBraking(brakeUpgradeLevel: Int): Float =
        baseBraking * (1f + brakeUpgradeLevel * 0.10f)

    fun getRatingOutOf100Speed(upgradeLevel: Int): Int =
        min(100, ((getEffectiveMaxSpeed(upgradeLevel) / 180f) * 100f).roundToInt())

    fun getRatingOutOf100Accel(upgradeLevel: Int): Int =
        min(100, ((getEffectiveAcceleration(upgradeLevel) / 2.2f) * 100f).roundToInt())

    fun getRatingOutOf100Brake(upgradeLevel: Int): Int =
        min(100, ((getEffectiveBraking(upgradeLevel) / 2.6f) * 100f).roundToInt())

    fun getLiveryPrimary(liveryIndex: Int): Int = when (liveryIndex % 4) {
        1 -> 0xFFB71C1C.toInt()
        2 -> 0xFF0D47A1.toInt()
        3 -> 0xFF1B5E20.toInt()
        else -> primaryColor
    }

    fun getLiveryStripe(liveryIndex: Int): Int = when (liveryIndex % 4) {
        1 -> 0xFFFFD54F.toInt()
        2 -> 0xFFE0E7EF.toInt()
        3 -> 0xFFFF9F1C.toInt()
        else -> stripeColor
    }

    companion object {
        private val CATALOG: List<Train> = listOf(
            Train(
                "steam_heritage",
                "Classic Steam Express 4-6-0",
                "WP-STEAM",
                Category.STEAM,
                "Authentic heritage steam locomotive with silver smokebox, brass bell, red cowcatcher, coal tender & red coaches.",
                0,
                isElectric = false, isSteam = true, isCargo = false,
                coachCount = 4, capacity = 420,
                baseMaxSpeedKmh = 100f, baseAcceleration = 1.12f, baseBraking = 1.38f, energyEfficiency = 1.15f,
                primaryColor = 0xFF1B1E22.toInt(),
                secondaryColor = 0xFFE2E7EC.toInt(),
                stripeColor = 0xFFB71C1C.toInt(),
                coachColor = 0xFFB82626.toInt()
            ),
            Train(
                "wds6_shunter",
                "WDS-6 Yard Shunter Diesel",
                "WDS-6",
                Category.DIESEL,
                "High-torque Indian yard & short-haul diesel shunter with crisp low-speed control and responsive air brakes.",
                150,
                isElectric = false, isSteam = false, isCargo = true,
                coachCount = 3, capacity = 950,
                baseMaxSpeedKmh = 85f, baseAcceleration = 1.35f, baseBraking = 1.65f, energyEfficiency = 1.18f,
                primaryColor = 0xFFE65100.toInt(),
                secondaryColor = 0xFFFFE0B2.toInt(),
                stripeColor = 0xFF1B2631.toInt(),
                coachColor = 0xFF546E7A.toInt()
            ),
            Train(
                "icf_passenger",
                "Indian Passenger Train",
                "WAM-4 / ICF",
                Category.PASSENGER,
                "Dependable regional passenger service connecting towns and junctions across India.",
                200,
                isElectric = true, isSteam = false, isCargo = false,
                coachCount = 4, capacity = 480,
                baseMaxSpeedKmh = 95f, baseAcceleration = 1.05f, baseBraking = 1.35f, energyEfficiency = 1.15f,
                primaryColor = 0xFF1D4E89.toInt(),
                secondaryColor = 0xFFD6DEE8.toInt(),
                stripeColor = 0xFFFF9F1C.toInt(),
                coachColor = 0xFF19457A.toInt()
            ),
            Train(
                "steam_giant",
                "Heavy Iron Steam 4-8-4",
                "BIG-484",
                Category.STEAM,
                "Heavy mainline black steam locomotive with massive coal smoke plume, dual steam cylinders & golden express coaches.",
                350,
                isElectric = false, isSteam = true, isCargo = false,
                coachCount = 6, capacity = 680,
                baseMaxSpeedKmh = 122f, baseAcceleration = 1.32f, baseBraking = 1.52f, energyEfficiency = 1.12f,
                primaryColor = 0xFF14171A.toInt(),
                secondaryColor = 0xFF8D969E.toInt(),
                stripeColor = 0xFFD4A024.toInt(),
                coachColor = 0xFFD99B26.toInt()
            ),
            Train(
                "wdm3a_diesel",
                "WDM-3A Diesel Express",
                "WDM-3A",
                Category.DIESEL,
                "Iconic Indian Railways Alco diesel locomotive built for non-electrified and ghat routes.",
                450,
                isElectric = false, isSteam = false, isCargo = false,
                coachCount = 5, capacity = 620,
                baseMaxSpeedKmh = 115f, baseAcceleration = 1.25f, baseBraking = 1.45f, energyEfficiency = 1.00f,
                primaryColor = 0xFFD9531E.toInt(),
                secondaryColor = 0xFFF4EBD9.toInt(),
                stripeColor = 0xFF173B61.toInt(),
                coachColor = 0xFF2A5C8F.toInt()
            ),
            Train(
                "emu_suburban",
                "Mumbai Suburban EMU",
                "EMU-AC",
                Category.ELECTRIC,
                "Rapid commuter electric multiple unit tuned for brisk station starts and pinpoint platform stops.",
                550,
                isElectric = true, isSteam = false, isCargo = false,
                coachCount = 6, capacity = 1450,
                baseMaxSpeedKmh = 110f, baseAcceleration = 1.72f, baseBraking = 1.95f, energyEfficiency = 1.36f,
                primaryColor = 0xFFECEFF4.toInt(),
                secondaryColor = 0xFF6A1B9A.toInt(),
                stripeColor = 0xFFFF9F1C.toInt(),
                coachColor = 0xFF5E35B1.toInt()
            ),
            Train(
                "wap4_express",
                "WAP-4 Express",
                "WAP-4",
                Category.EXPRESS,
                "Legendary blood-red Indian electric workhorse pulling classic Mail and Express trains.",
                900,
                isElectric = true, isSteam = false, isCargo = false,
                coachCount = 6, capacity = 780,
                baseMaxSpeedKmh = 130f, baseAcceleration = 1.38f, baseBraking = 1.60f, energyEfficiency = 1.18f,
                primaryColor = 0xFFB82626.toInt(),
                secondaryColor = 0xFFEFECE6.toInt(),
                stripeColor = 0xFFF5B700.toInt(),
                coachColor = 0xFFA62639.toInt()
            ),
            Train(
                "wdg4g_ge",
                "WDG-4G Twin-Cab Freight",
                "WDG-4G",
                Category.CARGO,
                "Modern 4,500 HP Evolution diesel freight locomotive engineered for steep mountain haulage.",
                1050,
                isElectric = false, isSteam = false, isCargo = true,
                coachCount = 8, capacity = 2900,
                baseMaxSpeedKmh = 105f, baseAcceleration = 1.16f, baseBraking = 1.44f, energyEfficiency = 1.22f,
                primaryColor = 0xFFE65100.toInt(),
                secondaryColor = 0xFF212529.toInt(),
                stripeColor = 0xFFFFD54F.toInt(),
                coachColor = 0xFF37474F.toInt()
            ),
            Train(
                "wag9_cargo",
                "WAG-9 Heavy Freight",
                "WAG-9H",
                Category.CARGO,
                "High-torque 6,000 HP electric freight locomotive built for heavy coal and container rakes.",
                1300,
                isElectric = true, isSteam = false, isCargo = true,
                coachCount = 7, capacity = 2400,
                baseMaxSpeedKmh = 100f, baseAcceleration = 0.98f, baseBraking = 1.30f, energyEfficiency = 1.25f,
                primaryColor = 0xFF1E6B43.toInt(),
                secondaryColor = 0xFFF2C12E.toInt(),
                stripeColor = 0xFFF4F7FA.toInt(),
                coachColor = 0xFF4E5D6C.toInt()
            ),
            Train(
                "amrit_bharat",
                "Amrit Bharat Push-Pull",
                "AB-PP",
                Category.EXPRESS,
                "Modern saffron-and-steel push-pull express consist offering jerk-free pickup and reliable timetable pace.",
                1550,
                isElectric = true, isSteam = false, isCargo = false,
                coachCount = 7, capacity = 980,
                baseMaxSpeedKmh = 135f, baseAcceleration = 1.50f, baseBraking = 1.74f, energyEfficiency = 1.26f,
                primaryColor = 0xFFF57C00.toInt(),
                secondaryColor = 0xFFCFD8DC.toInt(),
                stripeColor = 0xFF102B40.toInt(),
                coachColor = 0xFFD86300.toInt()
            ),
            Train(
                "wap7_electric",
                "WAP-7 Electric",
                "WAP-7",
                Category.ELECTRIC,
                "Flagship 3-phase passenger electric locomotive with brisk pickup and regenerative braking.",
                1850,
                isElectric = true, isSteam = false, isCargo = false,
                coachCount = 7, capacity = 920,
                baseMaxSpeedKmh = 145f, baseAcceleration = 1.60f, baseBraking = 1.85f, energyEfficiency = 1.32f,
                primaryColor = 0xFFEAEFF5.toInt(),
                secondaryColor = 0xFFC62828.toInt(),
                stripeColor = 0xFF102B40.toInt(),
                coachColor = 0xFFC62828.toInt()
            ),
            Train(
                "rajdhani_lhb",
                "Rajdhani LHB Flagship",
                "WAP-7R",
                Category.SUPERFAST,
                "Prestigious crimson-and-silver LHB superfast consist holding priority signals across trunk corridors.",
                2200,
                isElectric = true, isSteam = false, isCargo = false,
                coachCount = 8, capacity = 960,
                baseMaxSpeedKmh = 155f, baseAcceleration = 1.70f, baseBraking = 1.96f, energyEfficiency = 1.30f,
                primaryColor = 0xFFC62828.toInt(),
                secondaryColor = 0xFFECEFF1.toInt(),
                stripeColor = 0xFFB0BEC5.toInt(),
                coachColor = 0xFFB71C1C.toInt()
            ),
            Train(
                "shatabdi_superfast",
                "Shatabdi Superfast",
                "WAP-5 SF",
                Category.SUPERFAST,
                "High-speed intercity superfast rake delivering crisp acceleration and tight schedules.",
                2600,
                isElectric = true, isSteam = false, isCargo = false,
                coachCount = 6, capacity = 840,
                baseMaxSpeedKmh = 160f, baseAcceleration = 1.78f, baseBraking = 2.05f, energyEfficiency = 1.28f,
                primaryColor = 0xFF1565C0.toInt(),
                secondaryColor = 0xFFECEFF4.toInt(),
                stripeColor = 0xFFFF9F1C.toInt(),
                coachColor = 0xFF1976D2.toInt()
            ),
            Train(
                "tejas_express",
                "Tejas Saffron Luxury",
                "TEJAS-180",
                Category.PREMIUM,
                "Saffron-and-gold luxury semi-high-speed LHB trainset with enhanced electropneumatic brakes.",
                3200,
                isElectric = true, isSteam = false, isCargo = false,
                coachCount = 7, capacity = 900,
                baseMaxSpeedKmh = 168f, baseAcceleration = 1.88f, baseBraking = 2.18f, energyEfficiency = 1.38f,
                primaryColor = 0xFFFF6F00.toInt(),
                secondaryColor = 0xFF263238.toInt(),
                stripeColor = 0xFFFFD54F.toInt(),
                coachColor = 0xFFEF6C00.toInt()
            ),
            Train(
                "vande_premium",
                "Vande Express Premium",
                "VB-180",
                Category.PREMIUM,
                "Aerodynamic semi-high-speed long-distance flagship with precision electro-pneumatic brakes.",
                3800,
                isElectric = true, isSteam = false, isCargo = false,
                coachCount = 7, capacity = 1080,
                baseMaxSpeedKmh = 175f, baseAcceleration = 1.98f, baseBraking = 2.30f, energyEfficiency = 1.40f,
                primaryColor = 0xFFF4F7FA.toInt(),
                secondaryColor = 0xFFFF7A00.toInt(),
                stripeColor = 0xFF102B40.toInt(),
                coachColor = 0xFFE8EEF5.toInt()
            )
        )

        @JvmStatic
        fun getCatalog(): List<Train> = CATALOG

        @JvmStatic
        fun findById(id: String?): Train =
            CATALOG.firstOrNull { it.id == id } ?: CATALOG[0]
    }
}

// Locomotive weight, max speed, and traction specifications
