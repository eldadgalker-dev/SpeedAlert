// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.speedalert

/**
 * Decides that a drive started from a real change of the phone's position, not from the motion
 * sensor or a single fast fix (user request 2026-12-12: a quick movement of the phone started
 * "התרעת מהירות פעילה"). The motion sensor only switches the GPS on; a drive is confirmed when an
 * accurate fix is at least [START_M] (and more than both accuracies) away from an accurate fix of
 * the last [WINDOW_MS], at an average of at least [DRIVING_KMH] between them, and the current fix
 * is at driving speed. Once confirmed, the drive lasts until no driving-speed fix for [PAUSE_MS].
 * Pure, unit tested; costs no extra GPS time.
 */
class DriveStart {
    private class Fix(val lat: Double, val lon: Double, val acc: Double, val t: Long)
    private val fixes = ArrayDeque<Fix>()
    private var lastDriving = 0L

    /** True while a confirmed drive goes on. */
    var confirmed = false
        private set

    /** [accuracyM] negative when the fix has none. Returns true when this fix is part of a confirmed drive at driving speed. */
    fun onFix(lat: Double, lon: Double, accuracyM: Double, speedKmh: Double, nowMs: Long): Boolean {
        val fast = speedKmh >= DRIVING_KMH
        if (confirmed && !fast && nowMs - lastDriving > PAUSE_MS) { confirmed = false; fixes.clear() }
        if (confirmed) {
            if (fast) lastDriving = nowMs
            return fast
        }
        if (accuracyM < 0 || accuracyM > MAX_ACC_M) return false
        while (fixes.isNotEmpty() && nowMs - fixes.first().t > WINDOW_MS) fixes.removeFirst()
        val start = fast && fixes.any { f ->
            val d = Geo.distance(f.lat, f.lon, lat, lon)
            val dt = nowMs - f.t
            d >= START_M && d > f.acc + accuracyM && dt > 0 && d / dt * 3600.0 >= DRIVING_KMH
        }
        fixes.addLast(Fix(lat, lon, accuracyM, nowMs))
        if (fixes.size > MAX_FIXES) fixes.removeFirst()
        if (start) { confirmed = true; lastDriving = nowMs; fixes.clear() }
        return start
    }

    companion object {
        const val DRIVING_KMH = 15.0
        const val START_M = 100.0
        const val MAX_ACC_M = 40.0
        const val WINDOW_MS = 90_000L
        const val PAUSE_MS = 10 * 60_000L
        private const val MAX_FIXES = 120
    }
}
