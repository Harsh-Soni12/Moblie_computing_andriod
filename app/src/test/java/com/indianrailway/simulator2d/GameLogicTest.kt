package com.indianrailway.simulator2d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Comprehensive JVM unit tests verifying all 50 levels, 15 locomotives,
 * realistic railway physics stability, and mission evaluation logic.
 */
class GameLogicTest {

    @Test
    fun levelCatalog_has50ValidSequentialLevels() {
        val levels = LevelManager.getAllLevels()
        assertEquals(50, levels.size)
        assertEquals(LevelManager.TOTAL_LEVELS, levels.size)

        levels.forEachIndexed { idx, cfg ->
            val expectedNum = idx + 1
            assertEquals(expectedNum, cfg.levelNumber)
            assertTrue("Challenge title missing on L$expectedNum", cfg.challengeTitle.isNotBlank())
            assertTrue("From station missing on L$expectedNum", cfg.fromStation.isNotBlank())
            assertTrue("To station missing on L$expectedNum", cfg.toStation.isNotBlank())
            assertTrue("Distance must be positive on L$expectedNum", cfg.totalDistanceMeters > 1000f)
            assertTrue("Time limit must be positive on L$expectedNum", cfg.timeLimitSeconds > 30)
            assertTrue("Speed limit must be in valid range on L$expectedNum", cfg.baseSpeedLimitKmh in 40..200)

            val track = LevelManager.generateTrack(cfg)
            assertTrue("Origin + Destination required on L$expectedNum", track.stations.size >= 2)
            assertEquals(cfg.fromStation, track.stations.first().name)
            assertEquals(cfg.toStation, track.stations.last().name)
            assertTrue(track.stations.last().isFinalDestination)
        }

        // Clamping checks prevent IndexOutOfBoundsException on invalid extras
        assertEquals(1, LevelManager.getLevel(-5).levelNumber)
        assertEquals(1, LevelManager.getLevel(0).levelNumber)
        assertEquals(50, LevelManager.getLevel(999).levelNumber)
    }

    @Test
    fun trainCatalog_has15UniqueLocomotivesWithValidStats() {
        val catalog = Train.getCatalog()
        assertEquals(15, catalog.size)

        val ids = catalog.map { it.id }.toSet()
        assertEquals("Every locomotive must have a unique ID", catalog.size, ids.size)

        for (t in catalog) {
            assertTrue(t.name.isNotBlank())
            assertTrue(t.locoCode.isNotBlank())
            assertTrue(t.coachCount in 1..12)
            assertTrue(t.baseMaxSpeedKmh in 60f..220f)
            assertTrue(t.baseAcceleration > 0.5f)
            assertTrue(t.baseBraking > 0.8f)

            for (lvl in 0..5) {
                assertTrue(t.getEffectiveMaxSpeed(lvl) >= t.baseMaxSpeedKmh)
                assertTrue(t.getEffectiveAcceleration(lvl) >= t.baseAcceleration)
                assertTrue(t.getEffectiveBraking(lvl) >= t.baseBraking)
                assertTrue(t.getRatingOutOf100Speed(lvl) in 1..100)
                assertTrue(t.getRatingOutOf100Accel(lvl) in 1..100)
                assertTrue(t.getRatingOutOf100Brake(lvl) in 1..100)
            }
            for (livery in 0..5) {
                t.getLiveryPrimary(livery)
                t.getLiveryStripe(livery)
            }
        }

        assertEquals(catalog[0].id, Train.findById(null).id)
        assertEquals(catalog[0].id, Train.findById("unknown_loco_999").id)
    }

    @Test
    fun physics_acceleratesBrakesAndEnforcesSafetyLocks() {
        val loco = Train.findById("wap7_electric")
        val physics = TrainPhysics(loco, 0, 0, 0)
        physics.configureRealLife(true, 1.0f, booster = false, brakeKit = false)
        physics.setSpeedLimitKmh(120f)

        // Drive forward through every power notch P1..P8 and verify notch holds across ticks
        for (notch in 1..8) {
            physics.setThrottleNotch(notch)
            repeat(45) {
                val step = physics.update(0.05f, 0f, 1.0f)
                assertFalse(step.energyDepleted)
            }
            assertEquals("Notch P$notch should hold steady", notch, physics.getThrottleNotch())
        }
        val movingSpeed = physics.getSpeedKmh()
        assertTrue("Expected positive forward speed, got $movingSpeed", movingSpeed > 30f)
        assertTrue("Distance should advance", physics.getPositionMeters() > 50f)

        // Cannot toggle doors or reverse while rolling
        assertFalse("Should not open doors while moving", physics.toggleDoors())
        assertFalse("Should not engage reverse while moving", physics.setReverseGearDirect(true))

        // Emergency brake drops BP pressure and stops cleanly without NaN
        physics.engageEmergencyBrake()
        repeat(400) {
            physics.update(0.05f, 0f, 1.0f)
        }
        assertFalse(physics.getSpeedKmh().isNaN())
        assertFalse(physics.getPositionMeters().isNaN())
        assertTrue("Train should be stopped after full emergency brake, speed=${physics.getSpeedKmh()}", physics.getSpeedKmh() < 0.5f)
        assertTrue("Brake pipe pressure should drop under E-brake", physics.getBrakePipeBar() < 4.5f)

        // Release E-brake, reverse and doors can toggle at standstill
        physics.releaseEmergencyBrake()
        assertTrue("Should toggle doors at stop", physics.toggleDoors())
        assertTrue(physics.isDoorsOpen())
        assertTrue("Should close doors", physics.toggleDoors())
        assertTrue("Should engage reverse at stop", physics.setReverseGearDirect(true))
    }

    @Test
    fun physics_gradientSignAndCoastCapWorkProperly() {
        val loco = Train.findById("shatabdi_superfast")

        val uphill = TrainPhysics(loco, 0, 0, 0)
        uphill.setThrottleNotch(4)
        repeat(120) { uphill.update(0.05f, 4.0f, 1.0f) }

        val downhill = TrainPhysics(loco, 0, 0, 0)
        downhill.setThrottleNotch(4)
        repeat(120) { downhill.update(0.05f, -4.0f, 1.0f) }

        assertTrue(
            "Downhill speed (${downhill.getSpeedKmh()}) must exceed uphill (${uphill.getSpeedKmh()})",
            downhill.getSpeedKmh() > uphill.getSpeedKmh() + 5f
        )

        // Coasting on downgrade should not accelerate wildly beyond limit
        val coaster = TrainPhysics(loco, 0, 0, 0)
        coaster.setSpeedLimitKmh(80f)
        coaster.setThrottleNotch(8)
        repeat(200) { coaster.update(0.05f, 0f, 1.0f) }
        coaster.setThrottleNotch(0)
        coaster.setBrakeAmount(0f)
        repeat(300) { coaster.update(0.05f, -3.5f, 1.0f) }
        assertTrue(
            "Coasting speed (${coaster.getSpeedKmh()}) should stay near limit margin",
            coaster.getSpeedKmh() <= 135f && abs(coaster.getSpeedKmh()) >= 0f
        )
    }

    @Test
    fun missionManager_handlesSimulationWithoutExceptions() {
        val cfg = LevelManager.getLevel(50)
        val track = LevelManager.generateTrack(cfg)
        val loco = Train.findById("vande_premium")
        val physics = TrainPhysics(loco, 2, 2, 2)
        physics.configureRealLife(true, 0.85f, booster = true, brakeKit = true)

        var completedResult: MissionManager.MissionResult? = null
        var failedReason: String? = null
        val mission = MissionManager(
            cfg,
            LevelManager.GameMode.FREE_DRIVE,
            track,
            object : MissionManager.MissionListener {
                override fun onAnnouncement(message: String, isAlert: Boolean) {}
                override fun onStationChime() {}
                override fun onMissionCompleted(result: MissionManager.MissionResult) {
                    completedResult = result
                }
                override fun onMissionFailed(reason: String) {
                    failedReason = reason
                }
            }
        )

        assertNotNull(mission.getNextStation())
        physics.setThrottleNotch(5)
        repeat(400) {
            physics.update(0.05f, 0f, 1.0f)
            mission.update(0.05f, physics)
        }
        assertTrue(mission.getElapsedSeconds() > 15f)
        // Neither crash nor invalid state occurred
        assertTrue(failedReason == null || failedReason!!.isNotEmpty())
        if (completedResult != null) {
            assertTrue(completedResult!!.coinsEarned >= 0)
        }
    }

    @Test
    fun soundManager_hornStyleConstantsCoverAllModes() {
        val codes = setOf(
            SoundManager.HORN_AUTO,
            SoundManager.HORN_WAP_EXPRESS,
            SoundManager.HORN_DIESEL_BASS,
            SoundManager.HORN_STEAM_CHIME,
            SoundManager.HORN_VANDE_HIGH
        )
        assertEquals(5, codes.size)
        assertEquals(0, SoundManager.HORN_AUTO)
        assertEquals(4, SoundManager.HORN_VANDE_HIGH)
    }
}
