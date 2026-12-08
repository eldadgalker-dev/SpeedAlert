// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.speedalert

import android.content.Context
import android.location.Location
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Every "מהירות מותרת XX" said, with the exact time and place (user request 2026-12-08: places where
 * several limits are said in a row, to check the limit database). Kept on the phone, shown on the
 * logs screen and handed to the phone's own share sheet; never sent by the app. Kept to [MAX_LINES].
 *
 * Line: `time,version,limit,lat,lon,accuracy_m,speed_kmh,heading,ahead_m` — the place is the fix,
 * the limit was judged [ahead_m] further along the heading (where the middle of the sentence is heard).
 */
object LimitLog {
    private const val FILE = "limit-log.csv"
    private const val MAX_LINES = 3000
    const val HEADER = "time,version,limit,lat,lon,accuracy_m,speed_kmh,heading,ahead_m"

    fun file(ctx: Context) = File(File(ctx.filesDir, "logs").apply { mkdirs() }, FILE)

    /** One CSV line (pure, unit tested). */
    fun line(timeMs: Long, limit: Int, lat: Double, lon: Double, accuracyM: Float?, speedKmh: Double,
             heading: Double?, aheadM: Double): String {
        val time = SimpleDateFormat("dd/MM/yyyy HH:mm:ss.SSS", Locale.ROOT).format(Date(timeMs))
        return String.format(Locale.ROOT, "%s,%s,%d,%.6f,%.6f,%s,%.0f,%s,%.0f", time, BuildConfig.VERSION_NAME, limit,
            lat, lon, accuracyM?.let { String.format(Locale.ROOT, "%.0f", it) } ?: "", speedKmh,
            heading?.let { String.format(Locale.ROOT, "%.0f", it) } ?: "", aheadM)
    }

    @Synchronized fun add(ctx: Context, limit: Int, loc: Location, speedKmh: Double, heading: Double?, aheadM: Double) {
        val f = file(ctx)
        runCatching {
            if (!f.exists()) f.writeText(HEADER + "\n")
            f.appendText(line(System.currentTimeMillis(), limit, loc.latitude, loc.longitude,
                if (loc.hasAccuracy()) loc.accuracy else null, speedKmh, heading, aheadM) + "\n")
            if (f.length() < (MAX_LINES + 200) * 50L) return@runCatching
            val lines = f.readLines()
            if (lines.size > MAX_LINES + 200) f.writeText((listOf(HEADER) + lines.takeLast(MAX_LINES)).joinToString("\n", postfix = "\n"))
        }
    }

    /** The last [tail] lines, newest first, for the screen. */
    fun report(ctx: Context, tail: Int = 200): String {
        val lines = runCatching { file(ctx).readLines().drop(1).filter { it.isNotBlank() } }.getOrDefault(emptyList())
        if (lines.isEmpty()) return "אין עדיין רישומים. כל הודעת \"מהירות מותרת\" נרשמת כאן עם הזמן והמיקום."
        val shown = (if (tail > 0) lines.takeLast(tail) else lines).reversed()
        return "${lines.size} רישומים (החדש למעלה)\n" + HEADER + "\n" + shown.joinToString("\n")
    }
}
