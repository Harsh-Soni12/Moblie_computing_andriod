package com.indianrailway.simulator2d

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Local persistence via SharedPreferences for player progression,
 * coins, unlocked levels, stars, train garage upgrades, daily rewards, and settings.
 */
class GameSaveManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    init {
        ensureDefaults()
        refreshDailyReset()
    }

    private fun ensureDefaults() {
        if (!prefs.contains(KEY_COINS)) {
            prefs.edit()
                .putInt(KEY_COINS, 500)
                .putInt(KEY_UNLOCKED_LEVEL, 1)
                .putString(KEY_SELECTED_TRAIN, "steam_heritage")
                .putBoolean("train_unlocked_steam_heritage", true)
                .putBoolean("train_unlocked_icf_passenger", true)
                .putFloat(KEY_MUSIC_VOL, 0.65f)
                .putFloat(KEY_SFX_VOL, 0.90f)
                .putInt(KEY_GRAPHICS, 2)
                .putFloat(KEY_SENSITIVITY, 1.0f)
                .putBoolean(KEY_VIBRATION, true)
                .putString(KEY_LANGUAGE, "English")
                .putBoolean(KEY_LEFT_HANDED, false)
                .putBoolean(KEY_HIGH_CONTRAST, false)
                .putBoolean(KEY_REAL_LIFE_MODE, true)
                .putBoolean(KEY_LEVER_SPRING_BACK, false)
                .putBoolean("migrated_hold_v3", true)
                .putInt(KEY_PACK_ENERGY, 1)
                .apply()
        } else {
            if (!prefs.getBoolean("migrated_steam_v2", false)) {
                prefs.edit()
                    .putBoolean("train_unlocked_steam_heritage", true)
                    .putString(KEY_SELECTED_TRAIN, "steam_heritage")
                    .putBoolean("migrated_steam_v2", true)
                    .apply()
            }
            if (!prefs.getBoolean("migrated_hold_v3", false)) {
                prefs.edit()
                    .putBoolean(KEY_LEVER_SPRING_BACK, false)
                    .putBoolean("migrated_hold_v3", true)
                    .apply()
            }
        }
    }

    private fun refreshDailyReset() {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val saved = prefs.getString(KEY_LAST_DAILY_DATE, "")
        if (today != saved) {
            prefs.edit()
                .putString(KEY_LAST_DAILY_DATE, today)
                .putBoolean(KEY_DAILY_REWARD_CLAIMED, false)
                .putInt(KEY_DAILY_RUNS, 0)
                .putFloat(KEY_DAILY_KM, 0f)
                .putInt(KEY_DAILY_3STARS, 0)
                .putBoolean("daily_claimed_daily_runs", false)
                .putBoolean("daily_claimed_daily_dist", false)
                .putBoolean("daily_claimed_daily_stars", false)
                .apply()
        }
    }

    fun getCoins(): Int = prefs.getInt(KEY_COINS, 500)
    fun addCoins(amount: Int) {
        prefs.edit().putInt(KEY_COINS, max(0, getCoins() + amount)).apply()
    }

    fun spendCoins(cost: Int): Boolean {
        val current = getCoins()
        if (current < cost) return false
        prefs.edit().putInt(KEY_COINS, current - cost).apply()
        return true
    }

    fun getXp(): Int = prefs.getInt(KEY_XP, 0)
    fun addXp(amount: Int) {
        prefs.edit().putInt(KEY_XP, getXp() + amount).apply()
    }

    fun getPilotRank(): String = when {
        getXp() >= 4000 -> "Rajdhani Chief Pilot"
        getXp() >= 2000 -> "Mail/Express Loco Pilot"
        getXp() >= 700 -> "Senior Loco Pilot"
        else -> "Assistant Loco Pilot"
    }

    fun getHighestUnlockedLevel(): Int = prefs.getInt(KEY_UNLOCKED_LEVEL, 1)

    fun recordLevelCompletion(
        levelNumber: Int,
        stars: Int,
        coinsEarned: Int,
        distanceKm: Float,
        smoothness: Float
    ) {
        val ed = prefs.edit()
        val prevStars = getLevelStars(levelNumber)
        if (stars > prevStars) {
            ed.putInt("level_stars_$levelNumber", stars)
        }
        val highest = getHighestUnlockedLevel()
        if (levelNumber >= highest && levelNumber < LevelManager.TOTAL_LEVELS) {
            ed.putInt(KEY_UNLOCKED_LEVEL, levelNumber + 1)
        }
        ed.putInt(KEY_COINS, getCoins() + coinsEarned)
        ed.putInt(KEY_XP, getXp() + stars * 100 + 50)

        val newTotalKm = getTotalDistanceKm() + distanceKm
        ed.putFloat(KEY_TOTAL_KM, newTotalKm)
        ed.putInt(KEY_DAILY_RUNS, getDailyRunsCompleted() + 1)
        ed.putFloat(KEY_DAILY_KM, getDailyDistanceKm() + distanceKm)
        if (stars == 3) {
            ed.putInt(KEY_DAILY_3STARS, getDailyThreeStars() + 1)
        }
        ed.apply()

        if (levelNumber == 1) unlockAchievement("ach_first", 150)
        if (getHighestUnlockedLevel() >= 5) unlockAchievement("ach_5levels", 300)
        if (getHighestUnlockedLevel() >= 10) unlockAchievement("ach_10levels", 500)
        if (getHighestUnlockedLevel() >= 25) unlockAchievement("ach_25levels", 800)
        if (levelNumber >= LevelManager.TOTAL_LEVELS) unlockAchievement("ach_50levels", 1500)
        if (newTotalKm >= 50f) unlockAchievement("ach_50km", 600)
        if (smoothness >= 95f) unlockAchievement("ach_smooth", 350)
    }

    fun getLevelStars(levelNumber: Int): Int = prefs.getInt("level_stars_$levelNumber", 0)

    fun getTotalStars(): Int = (1..LevelManager.TOTAL_LEVELS).sumOf { getLevelStars(it) }

    fun getTotalDistanceKm(): Float = prefs.getFloat(KEY_TOTAL_KM, 0f)

    // Train Garage
    fun getSelectedTrainId(): String = prefs.getString(KEY_SELECTED_TRAIN, "steam_heritage") ?: "steam_heritage"
    fun setSelectedTrainId(id: String) {
        prefs.edit().putString(KEY_SELECTED_TRAIN, id).apply()
    }

    fun isTrainUnlocked(id: String): Boolean {
        if (id == "steam_heritage") return true
        return prefs.getBoolean("train_unlocked_$id", false)
    }

    fun unlockTrain(train: Train): Boolean {
        if (isTrainUnlocked(train.id)) return true
        if (!spendCoins(train.unlockCost)) return false
        prefs.edit().putBoolean("train_unlocked_${train.id}", true).apply()

        val owned = Train.getCatalog().count { isTrainUnlocked(it.id) }
        if (owned >= 3) unlockAchievement("ach_3trains", 400)
        return true
    }

    fun getTrainUpgradeLevel(trainId: String, statKey: String): Int =
        prefs.getInt("upg_${trainId}_$statKey", 0)

    fun getUpgradeCost(currentLevel: Int): Int = 200 + (currentLevel * 180)

    fun upgradeTrainStat(trainId: String, statKey: String): Boolean {
        val cur = getTrainUpgradeLevel(trainId, statKey)
        if (cur >= 5) return false
        val cost = getUpgradeCost(cur)
        if (!spendCoins(cost)) return false
        prefs.edit().putInt("upg_${trainId}_$statKey", cur + 1).apply()
        return true
    }

    fun applyTuneUpBundle(trainId: String, bundleCost: Int): Boolean {
        val s = getTrainUpgradeLevel(trainId, "speed")
        val a = getTrainUpgradeLevel(trainId, "accel")
        val b = getTrainUpgradeLevel(trainId, "brake")
        if (s >= 5 && a >= 5 && b >= 5) return false
        if (!spendCoins(bundleCost)) return false
        val ed = prefs.edit()
        if (s < 5) ed.putInt("upg_${trainId}_speed", s + 1)
        if (a < 5) ed.putInt("upg_${trainId}_accel", a + 1)
        if (b < 5) ed.putInt("upg_${trainId}_brake", b + 1)
        ed.apply()
        return true
    }

    fun getTrainLivery(trainId: String): Int = prefs.getInt("livery_$trainId", 0)

    fun setTrainLivery(trainId: String, liveryIdx: Int) {
        prefs.edit().putInt("livery_$trainId", liveryIdx % 4).apply()
    }

    fun isLiveryOwned(trainId: String, liveryIdx: Int): Boolean {
        val idx = liveryIdx % 4
        if (idx == 0) return true
        return prefs.getBoolean("livery_owned_${trainId}_$idx", false)
    }

    fun getLiveryCost(liveryIdx: Int): Int = when (liveryIdx % 4) {
        1 -> 150
        2 -> 200
        3 -> 250
        else -> 0
    }

    fun buyTrainLivery(trainId: String, liveryIdx: Int): Boolean {
        val idx = liveryIdx % 4
        if (isLiveryOwned(trainId, idx)) {
            setTrainLivery(trainId, idx)
            return true
        }
        val cost = getLiveryCost(idx)
        if (!spendCoins(cost)) return false
        prefs.edit()
            .putBoolean("livery_owned_${trainId}_$idx", true)
            .putInt("livery_$trainId", idx)
            .apply()
        return true
    }

    fun cycleTrainLivery(trainId: String) {
        val next = (getTrainLivery(trainId) + 1) % 4
        prefs.edit().putInt("livery_$trainId", next).apply()
    }

    // Shop Consumables & Supplies
    fun getEnergyPackCount(): Int = prefs.getInt(KEY_PACK_ENERGY, 1)
    fun getBoosterPackCount(): Int = prefs.getInt(KEY_PACK_BOOSTER, 0)
    fun getBrakeKitCount(): Int = prefs.getInt(KEY_PACK_BRAKE, 0)
    fun getSanderKitCount(): Int = prefs.getInt(KEY_PACK_SANDER, 0)

    fun buyShopPack(packKey: String, cost: Int): Boolean {
        if (!spendCoins(cost)) return false
        val cur = prefs.getInt(packKey, 0)
        prefs.edit().putInt(packKey, cur + 1).apply()
        return true
    }

    fun consumeShopPack(packKey: String): Boolean {
        val cur = prefs.getInt(packKey, 0)
        if (cur <= 0) return false
        prefs.edit().putInt(packKey, cur - 1).apply()
        return true
    }

    // Daily Reward & Missions
    fun isDailyRewardClaimed(): Boolean = prefs.getBoolean(KEY_DAILY_REWARD_CLAIMED, false)
    fun claimDailyReward(): Boolean {
        if (isDailyRewardClaimed()) return false
        prefs.edit().putBoolean(KEY_DAILY_REWARD_CLAIMED, true).apply()
        addCoins(300)
        return true
    }

    fun getDailyRunsCompleted(): Int = prefs.getInt(KEY_DAILY_RUNS, 0)
    fun getDailyDistanceKm(): Float = prefs.getFloat(KEY_DAILY_KM, 0f)
    fun getDailyThreeStars(): Int = prefs.getInt(KEY_DAILY_3STARS, 0)

    fun isDailyMissionClaimed(id: String): Boolean = prefs.getBoolean("daily_claimed_$id", false)

    fun claimDailyMission(id: String, coins: Int): Boolean {
        if (isDailyMissionClaimed(id)) return false
        prefs.edit().putBoolean("daily_claimed_$id", true).apply()
        addCoins(coins)
        return true
    }

    // Achievements
    fun isAchievementUnlocked(id: String): Boolean = prefs.getBoolean("ach_$id", false)

    fun unlockAchievement(id: String, bonusCoins: Int) {
        if (!isAchievementUnlocked(id)) {
            prefs.edit().putBoolean("ach_$id", true).apply()
            addCoins(bonusCoins)
        }
    }

    // Settings
    fun getMusicVolume(): Float = prefs.getFloat(KEY_MUSIC_VOL, 0.65f)
    fun setMusicVolume(v: Float) {
        prefs.edit().putFloat(KEY_MUSIC_VOL, v).apply()
    }

    fun getSfxVolume(): Float = prefs.getFloat(KEY_SFX_VOL, 1.0f)
    fun setSfxVolume(v: Float) {
        prefs.edit().putFloat(KEY_SFX_VOL, v).apply()
    }

    fun getGraphicsQuality(): Int = prefs.getInt(KEY_GRAPHICS, 2)
    fun setGraphicsQuality(q: Int) {
        prefs.edit().putInt(KEY_GRAPHICS, q).apply()
    }

    fun getControlSensitivity(): Float = prefs.getFloat(KEY_SENSITIVITY, 1.0f)
    fun setControlSensitivity(s: Float) {
        prefs.edit().putFloat(KEY_SENSITIVITY, s).apply()
    }

    fun isVibrationEnabled(): Boolean = prefs.getBoolean(KEY_VIBRATION, true)
    fun setVibrationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VIBRATION, enabled).apply()
    }

    fun getLanguage(): String = prefs.getString(KEY_LANGUAGE, "English") ?: "English"
    fun setLanguage(lang: String) {
        prefs.edit().putString(KEY_LANGUAGE, lang).apply()
    }

    fun isLeftHandedControls(): Boolean = prefs.getBoolean(KEY_LEFT_HANDED, false)
    fun setLeftHandedControls(left: Boolean) {
        prefs.edit().putBoolean(KEY_LEFT_HANDED, left).apply()
    }

    fun isHighContrastMode(): Boolean = prefs.getBoolean(KEY_HIGH_CONTRAST, false)
    fun setHighContrastMode(hc: Boolean) {
        prefs.edit().putBoolean(KEY_HIGH_CONTRAST, hc).apply()
    }

    fun isRealLifeMode(): Boolean = prefs.getBoolean(KEY_REAL_LIFE_MODE, true)
    fun setRealLifeMode(realLife: Boolean) {
        prefs.edit().putBoolean(KEY_REAL_LIFE_MODE, realLife).apply()
    }

    fun isLeverSpringBackEnabled(): Boolean = prefs.getBoolean(KEY_LEVER_SPRING_BACK, false)
    fun setLeverSpringBackEnabled(springBack: Boolean) {
        prefs.edit().putBoolean(KEY_LEVER_SPRING_BACK, springBack).apply()
    }

    fun getHornStyle(): Int = prefs.getInt(KEY_HORN_STYLE, 0)
    fun setHornStyle(style: Int) {
        prefs.edit().putInt(KEY_HORN_STYLE, style.coerceIn(0, 4)).apply()
    }

    fun isDebugOverlayEnabled(): Boolean = prefs.getBoolean(KEY_DEBUG_OVERLAY, false)
    fun setDebugOverlayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEBUG_OVERLAY, enabled).apply()
    }

    companion object {
        private const val PREF_NAME = "IndianRailwaySim2D_Save"

        private const val KEY_COINS = "coins"
        private const val KEY_XP = "xp"
        private const val KEY_UNLOCKED_LEVEL = "unlocked_level"
        private const val KEY_SELECTED_TRAIN = "selected_train"
        private const val KEY_TOTAL_KM = "total_km"
        private const val KEY_LAST_DAILY_DATE = "last_daily_date"
        private const val KEY_DAILY_REWARD_CLAIMED = "daily_reward_claimed"
        private const val KEY_DAILY_RUNS = "daily_runs"
        private const val KEY_DAILY_KM = "daily_km"
        private const val KEY_DAILY_3STARS = "daily_3stars"

        private const val KEY_MUSIC_VOL = "music_vol"
        private const val KEY_SFX_VOL = "sfx_vol"
        private const val KEY_GRAPHICS = "graphics_quality"
        private const val KEY_SENSITIVITY = "control_sensitivity"
        private const val KEY_VIBRATION = "vibration_enabled"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_LEFT_HANDED = "left_handed"
        private const val KEY_HIGH_CONTRAST = "high_contrast"
        private const val KEY_REAL_LIFE_MODE = "real_life_mode"
        private const val KEY_LEVER_SPRING_BACK = "lever_spring_back"
        private const val KEY_HORN_STYLE = "horn_style"
        private const val KEY_DEBUG_OVERLAY = "debug_overlay"

        private const val KEY_PACK_ENERGY = "shop_pack_energy"
        private const val KEY_PACK_BOOSTER = "shop_pack_booster"
        private const val KEY_PACK_BRAKE = "shop_pack_brake"
        private const val KEY_PACK_SANDER = "shop_pack_sander"

        @JvmStatic fun getEnergyPackKey(): String = KEY_PACK_ENERGY
        @JvmStatic fun getBoosterPackKey(): String = KEY_PACK_BOOSTER
        @JvmStatic fun getBrakeKitKey(): String = KEY_PACK_BRAKE
        @JvmStatic fun getSanderKitKey(): String = KEY_PACK_SANDER
    }
}

// SharedPreferences persistence for coins, unlocked locomotives, and level stars
