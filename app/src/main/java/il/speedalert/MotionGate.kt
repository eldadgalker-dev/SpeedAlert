// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.speedalert

import kotlin.math.sqrt

/**
 * Tells motion that goes on (a car on the road shakes the phone all the time) from a single
 * movement of the phone, before the GPS is switched on (user request 2026-12-22: "הזזה אחת בודדת
 * לא צריכה להניע GPS בכלל רק אם יש תאוצה למשך כמה שניות"). Fed with raw accelerometer samples after
 * the significant-motion trigger. Each second is "moving" when the acceleration varies in it by
 * [MOVING_RMS] or more around its own mean, so gravity and the phone's tilt do not matter.
 * Pure, unit tested.
 */
class MotionGate {
    private var secondStart = 0L
    private var n = 0
    private val sum = DoubleArray(3)
    private var squares = 0.0
    private var seconds = 0
    private var moving = 0

    /** True: motion went on, switch the GPS on. False: it was one movement. Null: not decided yet. */
    fun add(tMs: Long, x: Float, y: Float, z: Float): Boolean? {
        if (n == 0 && seconds == 0) secondStart = tMs
        if (tMs - secondStart >= 1000) {
            if (n >= MIN_SAMPLES) {
                val variance = squares / n - sum.sumOf { (it / n) * (it / n) }
                seconds++
                if (sqrt(variance.coerceAtLeast(0.0)) >= MOVING_RMS) moving++
            }
            secondStart = tMs; n = 0; sum.fill(0.0); squares = 0.0
            if (moving >= NEED) return true
            if (seconds - moving > SECONDS - NEED) return false   // enough moving seconds are out of reach
        }
        n++
        sum[0] += x.toDouble(); sum[1] += y.toDouble(); sum[2] += z.toDouble()
        squares += (x * x + y * y + z * z).toDouble()
        return null
    }

    companion object {
        /** Of [SECONDS] seconds, this many must be moving. */
        const val NEED = 5
        const val SECONDS = 7
        /** m/s². A phone at rest shows about 0.02-0.05; in a moving car usually 0.3 and more (estimate, not measured on this phone). */
        const val MOVING_RMS = 0.15
        const val MIN_SAMPLES = 5
    }
}
