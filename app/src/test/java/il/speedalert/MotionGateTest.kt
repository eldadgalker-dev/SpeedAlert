// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.speedalert

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sin

/** A single movement does not switch the GPS on, motion of several seconds does (user request 2026-12-22). */
class MotionGateTest {
    /** 20 samples a second for 12 s; [shake] is the amplitude at each millisecond. */
    private fun run(shake: (Long) -> Double): Boolean? {
        val g = MotionGate()
        for (t in 0L until 12_000L step 50) {
            val a = shake(t) * sin(t / 40.0)
            g.add(5_000 + t, a.toFloat(), (0.3 * a).toFloat(), (9.81 + a).toFloat())?.let { return it }
        }
        return null
    }

    @Test fun oneMovementIsNotEnough() {
        assertEquals(false, run { if (it < 1500) 5.0 else 0.02 })
    }

    @Test fun phoneAtRestIsNotMoving() { assertEquals(false, run { 0.03 }) }

    @Test fun roadVibrationIs() { assertEquals(true, run { 0.5 }) }

    @Test fun aShortPauseInTheMotionIsAllowed() { assertEquals(true, run { if (it in 2000..2999) 0.0 else 0.5 }) }

    @Test fun noSamplesDecideNothing() { assertEquals(null, MotionGate().add(0, 0f, 0f, 9.81f)) }
}
