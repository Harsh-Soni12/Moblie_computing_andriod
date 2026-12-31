package com.indianrailway.simulator2d

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Handles realistic 2D longitudinal railway physics:
 * - 8 throttle notches + reverse (only engageable at standstill)
 * - Service air brake (0..1) and Emergency brake
 * - Aerodynamic drag, rolling friction, and track gradient force
 * - Fuel/energy drain, wheel rotation, jerk/smoothness tracking
 */
class TrainPhysics(
    private val train: Train,
    speedLevel: Int,
    accelLevel: Int,
    brakeLevel: Int
) {

    class PhysicsStepResult {
        @JvmField var triggerWheelClack: Boolean = false
        @JvmField var energyDepleted: Boolean = false
        @JvmField var jerkMagnitude: Float = 0f
    }

    private val maxSpeedMs: Float = train.getEffectiveMaxSpeed(speedLevel) / 3.6f
    private val maxAccelMs2: Float = train.getEffectiveAcceleration(accelLevel)
    private val maxBrakeMs2: Float = train.getEffectiveBraking(brakeLevel)

    private var positionMeters = 0f
    private var velocityMs = 0f
    private var accelerationMs2 = 0f
    private var previousAccelMs2 = 0f

    private var throttleNotch = 0
    private var brakeAmount = 0f
    private var emergencyBrake = false
    private var reverseGear = false
    private var slowModeCap = false
    private var doorsOpen = false

    private var wheelAngleRad = 0f
    private var energyPercent = 100f
    private var maxRecordedSpeedKmh = 0f
    private var smoothnessScore = 100f
    private var clackAccumulatorMeters = 0f

    // Real Life Mode simulation state
    private var realLifeMode = false
    private var adhesionFactor = 1.0f
    private var boosterActive = false
    private var brakeKitActive = false
    private var wheelSlipping = false
    private var smoothedThrottle = 0f
    private var smoothedBrake = 0f
    private var brakePipeBar = 5.0f
    private var brakeCylinderBar = 0.0f
    private var lastGradientPercent = 0f
    private var speedLimitKmh = 0f

    fun configureRealLife(
        realLifeMode: Boolean,
        weatherAdhesion: Float,
        booster: Boolean,
        brakeKit: Boolean
    ) {
        this.realLifeMode = realLifeMode
        this.adhesionFactor = max(0.55f, min(1.0f, weatherAdhesion))
        this.boosterActive = booster
        this.brakeKitActive = brakeKit
    }

    /**
     * Advances simulation by [dt] seconds.
     *
     * @param dt                    frame step in seconds (clamped internally to 0.05s)
     * @param gradientPercent       track grade in percent (`100 * tan(theta)`):
     *                              positive values represent an uphill climb (retards train),
     *                              negative values represent a downhill drop (accelerates train)
     * @param sensitivityMultiplier user control sensitivity scalar
     */
    fun update(dt: Float, gradientPercent: Float, sensitivityMultiplier: Float): PhysicsStepResult {
        val result = PhysicsStepResult()
        if (dt <= 0f) return result
        val clampedDt = min(dt, 0.05f)
        lastGradientPercent = gradientPercent

        val targetThrottle = if (doorsOpen || energyPercent <= 0f) 0f else throttleNotch / MAX_THROTTLE_NOTCH.toFloat()
        var targetBrake = if (emergencyBrake) 1.55f else brakeAmount
        if (doorsOpen && abs(velocityMs) < 0.2f) {
            velocityMs = 0f
            targetBrake = max(targetBrake, 1.0f)
        }

        if (realLifeMode) {
            smoothedThrottle += (targetThrottle - smoothedThrottle) * min(1f, clampedDt * 2.4f)
            val brakeRate = if (emergencyBrake) 7.5f else 3.2f
            smoothedBrake += (targetBrake - smoothedBrake) * min(1f, clampedDt * brakeRate)
        } else {
            smoothedThrottle = targetThrottle
            smoothedBrake = targetBrake
        }

        val effectiveThrottle = smoothedThrottle
        val effectiveBrake = smoothedBrake

        val targetBp = max(2.6f, 5.0f - (min(1.5f, effectiveBrake) * 1.45f))
        val targetBc = min(3.8f, effectiveBrake * 3.1f)
        brakePipeBar += (targetBp - brakePipeBar) * min(1f, clampedDt * 3.5f)
        brakeCylinderBar += (targetBc - brakeCylinderBar) * min(1f, clampedDt * 4.2f)

        val grip = if (realLifeMode) adhesionFactor else 1.0f
        wheelSlipping = realLifeMode && grip < 0.85f && effectiveThrottle > 0.78f && abs(velocityMs) < 12f
        val slipPenalty = if (wheelSlipping) 0.68f else 1.0f
        val boostMult = if (boosterActive) 1.18f else 1.0f
        val brakeMult = if (brakeKitActive) 1.20f else 1.0f

        val speedRatio = min(1f, abs(velocityMs) / maxSpeedMs)
        val tractionFactor = max(0.15f, 1.0f - (speedRatio * 0.72f))
        var tractiveAccel = effectiveThrottle * maxAccelMs2 * tractionFactor *
            sensitivityMultiplier * grip * slipPenalty * boostMult

        if (reverseGear) {
            if (abs(velocityMs) > 6.94f && velocityMs < 0f) {
                tractiveAccel = 0f
            }
            tractiveAccel = -tractiveAccel * 0.55f
        }

        var drag = 0f
        if (abs(velocityMs) > 0.01f) {
            val s = sign(velocityMs)
            val rolling = if (realLifeMode) 0.042f else 0.055f
            val aero = (if (realLifeMode) 0.00052f else 0.00048f) * velocityMs * velocityMs
            drag = -s * (rolling + aero)
        }

        val gradeScale = if (realLifeMode) 0.65f else 0.45f
        var gradeAccel = -GRAVITY_MS2 * (gradientPercent / 100f) * gradeScale

        // With traction and brake both off, gravity must not accelerate the train past
        // the current speed limit (plus a small tolerance), so a steep downgrade cannot
        // make the loco run away on its own.
        val coasting = effectiveThrottle <= 0.001f && effectiveBrake <= 0.01f && !emergencyBrake
        if (coasting && !reverseGear && velocityMs > 0f && speedLimitKmh > 0f) {
            val coastCapMs = (speedLimitKmh + COAST_GRADE_MARGIN_KMH) / 3.6f
            if (velocityMs >= coastCapMs && gradeAccel > 0f) {
                gradeAccel = 0f
            }
        }

        var brakeDecel = 0f
        if (effectiveBrake > 0.01f) {
            if (abs(velocityMs) > 0.02f) {
                brakeDecel = -sign(velocityMs) * effectiveBrake * maxBrakeMs2 * grip * brakeMult
            } else {
                velocityMs = 0f
                tractiveAccel = 0f
            }
        }

        previousAccelMs2 = accelerationMs2
        accelerationMs2 = tractiveAccel + drag + gradeAccel + brakeDecel

        val effectiveMaxForward = if (slowModeCap) min(maxSpeedMs, 50f / 3.6f) else maxSpeedMs
        var nextVelocity = velocityMs + accelerationMs2 * clampedDt
        if (!reverseGear && velocityMs >= 0f && nextVelocity > effectiveMaxForward) {
            nextVelocity = effectiveMaxForward
            accelerationMs2 = 0f
        }
        if (reverseGear && nextVelocity < -6.94f) {
            nextVelocity = -6.94f
        }

        if ((velocityMs > 0f && nextVelocity < 0f && tractiveAccel >= 0f) ||
            (velocityMs < 0f && nextVelocity > 0f && tractiveAccel <= 0f)
        ) {
            nextVelocity = 0f
            accelerationMs2 = 0f
        }

        velocityMs = nextVelocity

        val deltaMeters = velocityMs * clampedDt
        positionMeters = max(0f, positionMeters + deltaMeters)
        if (positionMeters == 0f && velocityMs < 0f) {
            velocityMs = 0f
        }

        wheelAngleRad = (wheelAngleRad + (deltaMeters / 0.54f)) % (Math.PI * 2.0).toFloat()

        clackAccumulatorMeters += abs(deltaMeters)
        if (clackAccumulatorMeters >= 13.0f && abs(velocityMs) > 1.2f) {
            clackAccumulatorMeters -= 13.0f
            result.triggerWheelClack = true
        }

        if (effectiveThrottle > 0f) {
            val drainRate = (0.14f + effectiveThrottle * 0.34f) / train.energyEfficiency
            energyPercent = max(0f, energyPercent - drainRate * clampedDt)
        } else if (train.isElectric && brakeAmount > 0.1f && velocityMs > 3f) {
            energyPercent = min(100f, energyPercent + 0.04f * clampedDt)
        }
        result.energyDepleted = energyPercent <= 0f

        val jerk = abs(accelerationMs2 - previousAccelMs2) / clampedDt
        result.jerkMagnitude = jerk
        if (emergencyBrake && abs(velocityMs) > 8f) {
            smoothnessScore = max(0f, smoothnessScore - 6.5f * clampedDt)
        } else if (jerk > 6.0f) {
            smoothnessScore = max(0f, smoothnessScore - 1.4f * clampedDt)
        }

        val currentKmh = getSpeedKmh()
        if (currentKmh > maxRecordedSpeedKmh) {
            maxRecordedSpeedKmh = currentKmh
        }

        return result
    }

    fun increaseThrottle() {
        if (emergencyBrake) emergencyBrake = false
        if (brakeAmount > 0f) brakeAmount = 0f
        if (throttleNotch < MAX_THROTTLE_NOTCH) throttleNotch++
    }

    fun decreaseThrottle() {
        if (throttleNotch > 0) throttleNotch--
    }

    fun setThrottleNotch(notch: Int) {
        throttleNotch = max(0, min(MAX_THROTTLE_NOTCH, notch))
        if (throttleNotch > 0) {
            emergencyBrake = false
            brakeAmount = 0f
        }
    }

    fun setBrakeAmount(amount: Float) {
        brakeAmount = max(0f, min(1f, amount))
        if (brakeAmount > 0.05f) {
            throttleNotch = 0
        }
        if (brakeAmount == 0f) {
            emergencyBrake = false
        }
    }

    fun engageEmergencyBrake() {
        emergencyBrake = true
        throttleNotch = 0
        brakeAmount = 1f
    }

    fun releaseEmergencyBrake() {
        emergencyBrake = false
        brakeAmount = 0.25f
    }

    fun setThrottleFraction(fraction: Float) {
        val notch = (max(0f, min(1f, fraction)) * MAX_THROTTLE_NOTCH).roundToInt()
        setThrottleNotch(notch)
    }

    fun setReverseGearDirect(reverse: Boolean): Boolean {
        if (this.reverseGear == reverse) return true
        if (abs(velocityMs) <= 0.6f) {
            velocityMs = 0f
            this.reverseGear = reverse
            return true
        }
        return false
    }

    fun setSpeedLimitKmh(limitKmh: Float) {
        this.speedLimitKmh = limitKmh
    }

    fun setSlowModeCap(slow: Boolean) {
        this.slowModeCap = slow
    }

    fun isSlowModeCap(): Boolean = slowModeCap

    fun toggleReverse(): Boolean {
        if (abs(velocityMs) <= 0.4f) {
            velocityMs = 0f
            reverseGear = !reverseGear
            return true
        }
        return false
    }

    fun toggleDoors(): Boolean {
        if (abs(velocityMs) <= 0.4f) {
            velocityMs = 0f
            doorsOpen = !doorsOpen
            if (doorsOpen) throttleNotch = 0
            return true
        }
        return false
    }

    fun setDoorsOpen(open: Boolean) {
        if (open && abs(velocityMs) > 0.5f) return
        this.doorsOpen = open
    }

    fun applyPenaltySmoothness(penalty: Float) {
        smoothnessScore = max(0f, smoothnessScore - penalty)
    }

    fun refuelPartial(amount: Float) {
        energyPercent = min(100f, energyPercent + amount)
    }

    fun getPositionMeters(): Float = positionMeters
    fun getVelocityMs(): Float = velocityMs
    fun getSpeedKmh(): Float = abs(velocityMs) * 3.6f
    fun getThrottleNotch(): Int = throttleNotch
    fun getBrakeAmount(): Float = brakeAmount
    fun isEmergencyBrake(): Boolean = emergencyBrake
    fun isReverseGear(): Boolean = reverseGear
    fun isDoorsOpen(): Boolean = doorsOpen
    fun getWheelAngleRad(): Float = wheelAngleRad
    fun getEnergyPercent(): Float = energyPercent
    fun getMaxRecordedSpeedKmh(): Float = maxRecordedSpeedKmh
    fun getSmoothnessScore(): Float = smoothnessScore
    fun getTrain(): Train = train
    fun isRealLifeMode(): Boolean = realLifeMode
    fun isWheelSlipping(): Boolean = wheelSlipping
    fun getBrakePipeBar(): Float = brakePipeBar
    fun getBrakeCylinderBar(): Float = brakeCylinderBar
    fun getLastGradientPercent(): Float = lastGradientPercent
    fun getAccelerationMs2(): Float = accelerationMs2

    companion object {
        const val MAX_THROTTLE_NOTCH = 8
        private const val GRAVITY_MS2 = 9.81f

        /** Extra km/h above the current speed limit that gravity alone may reach. */
        private const val COAST_GRADE_MARGIN_KMH = 10f
    }
}

// Locomotive acceleration curve and tractive effort calculation notes

// Air-brake pressure release and emergency braking deceleration notes
