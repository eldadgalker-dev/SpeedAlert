// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.speedalert

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveStartTest {
    private val lat0 = 32.0
    private val lon0 = 34.8
    private val mLat = 1.0 / 111_195.0   // degrees of latitude per metre

    /** A fix [m] metres north of the start. */
    private fun DriveStart.at(m: Double, acc: Double, kmh: Double, t: Long) = onFix(lat0 + m * mLat, lon0, acc, kmh, t)

    @Test fun aQuickMovementOfThePhoneIsNoDrive() {
        val d = DriveStart()
        assertFalse(d.at(0.0, 5.0, 0.0, 0))
        assertFalse(d.at(1.0, 5.0, 25.0, 1000))      // one fast fix, the phone did not go anywhere
        assertFalse(d.at(2.0, 5.0, 30.0, 2000))
        assertFalse(d.confirmed)
    }

    @Test fun aRealDriveIsConfirmedAfterTheCarMoved() {
        val d = DriveStart()
        var t = 0L; var m = 0.0
        var started = -1L
        while (t <= 30_000) {
            if (d.at(m, 8.0, 36.0, t) && started < 0) started = t
            t += 1000; m += 10.0                       // 36 km/h
        }
        assertTrue(d.confirmed)
        assertTrue(started in 9_000..11_000)           // after about 100 m
    }

    @Test fun inaccurateFixesAreIgnored() {
        val d = DriveStart()
        assertFalse(d.at(0.0, 200.0, 0.0, 0))
        assertFalse(d.at(150.0, 200.0, 40.0, 10_000))  // a jump of a network fix
        assertFalse(d.confirmed)
    }

    @Test fun aJumpWithinTheAccuracyIsNoDrive() {
        val d = DriveStart()
        assertFalse(d.at(0.0, 40.0, 0.0, 0))
        assertFalse(d.at(70.0, 40.0, 30.0, 5_000))     // 70 m apart with 40 m + 40 m accuracy
        assertFalse(d.confirmed)
    }

    @Test fun walkingIsNoDrive() {
        val d = DriveStart()
        var t = 0L; var m = 0.0
        while (t <= 120_000) { assertFalse(d.at(m, 5.0, 5.0, t)); t += 1000; m += 1.4 }
    }

    @Test fun aStopShorterThanThePauseKeepsTheDrive() {
        val d = DriveStart()
        assertFalse(d.at(0.0, 5.0, 0.0, 0))
        assertTrue(d.at(200.0, 5.0, 50.0, 15_000))
        assertFalse(d.at(200.0, 5.0, 0.0, 60_000))     // a red light
        assertTrue(d.at(210.0, 5.0, 30.0, 120_000))    // goes on: the same drive, no new start needed
        assertFalse(d.at(210.0, 5.0, 0.0, 120_000 + DriveStart.PAUSE_MS + 1))
        assertFalse(d.confirmed)                       // parked: the next drive needs a real move again
        assertFalse(d.at(211.0, 5.0, 30.0, 120_000 + DriveStart.PAUSE_MS + 2000))
    }
}
