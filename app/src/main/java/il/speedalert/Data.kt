// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.speedalert

import android.content.Context
import org.json.JSONObject

data class Camera(
    val id: Long,
    val lat: Double,
    val lon: Double,
    val limit: Int?,        // km/h, null when unknown
    val direction: Double?, // degrees, null when unknown
    val urban: Boolean,
    val kind: Kind = Kind.SPEED,
    /** Travel headings of the traffic it watches (tools/fetch_cameras.py); null in data older than 2026-12-22. */
    val approaches: List<Double>? = null,
) {
    /** SPEED: a regular (spot) speed camera; AVERAGE: a camera of an average-speed section. */
    enum class Kind { SPEED, RED_LIGHT, AVERAGE }
}

/**
 * A bus lane with enforcement cameras (data/buslanes.json), from end [a] to end [b].
 * Interurban sections (gov.il list): [hours] null, both directions. Urban lanes (data.gov.il):
 * one way, from a to b, enforced only in [hours].
 */
data class BusLane(val name: String, val aLat: Double, val aLon: Double, val bLat: Double, val bLon: Double,
                   val hours: LaneHours? = null) {
    val oneWay get() = hours != null
    /** Street name for speech: "בית אשל : רמב"ם - ..." -> "בית אשל". */
    val street get() = name.substringBefore(':').trim()
}

/** Enforcement windows (hours of the day, 0..24) for Sun-Thu, Friday and Saturday. */
class LaneHours(val wk: List<ClosedFloatingPointRange<Double>>, val fri: List<ClosedFloatingPointRange<Double>>,
                val sat: List<ClosedFloatingPointRange<Double>>) {
    fun active(t: java.time.ZonedDateTime): Boolean {
        val h = t.hour + t.minute / 60.0
        val day = when (t.dayOfWeek) { java.time.DayOfWeek.FRIDAY -> fri; java.time.DayOfWeek.SATURDAY -> sat; else -> wk }
        return day.any { h in it }
    }
}

data class Penalty(val fine: Int, val points: Int, val court: Boolean)

class Penalties(private val urban: List<Band>, private val interurban: List<Band>) {
    class Band(val from: Int, val to: Int, val penalty: Penalty)

    fun forExcess(overKmh: Int, urbanRoad: Boolean): Penalty? =
        (if (urbanRoad) urban else interurban).firstOrNull { overKmh in it.from..it.to }?.penalty

    /** "הוֹרֵד N קילומטר לשעה." plus the fine and points, as spoken. */
    fun spoken(overKmh: Int, urbanRoad: Boolean): String {
        val p = forExcess(overKmh, urbanRoad)
        val tail = when {
            p == null -> ""
            p.court -> " הזמנה לדין, ${p.points} נקודות ופסילה."
            p.points == 0 -> " קנס ${p.fine} שקלים."   // no "ללא נקודות" (user request 2026-11-02)
            else -> " קנס ${p.fine} שקלים ועוד ${p.points} נקודות."
        }
        // Niqqud: without it TTS reads "הורד" as "ורד" (rose).
        return "הוֹרֵד $overKmh קילומטר לשעה.$tail"
    }

    companion object {
        fun parse(json: String): Penalties {
            val o = JSONObject(json)
            fun bands(key: String) = o.getJSONArray(key).let { a ->
                (0 until a.length()).map { i ->
                    val b = a.getJSONObject(i)
                    Band(b.getInt("from"), b.getInt("to"),
                        Penalty(b.getInt("fine"), b.getInt("points"), b.optBoolean("court", false)))
                }
            }
            return Penalties(bands("urban"), bands("interurban"))
        }
    }
}

/**
 * Camera and penalty tables. The newest valid copy downloaded from GitHub (filesDir) wins;
 * the copy packed into the APK (assets) is the fallback.
 */
object Database {
    const val CAMERAS = "cameras.json"
    const val PENALTIES = "penalties.json"
    const val BUS_LANES = "buslanes.json"
    const val SECTIONS = "sections.json"
    const val PARKING = "parking.json"

    fun cameras(ctx: Context): List<Camera> = parseCameras(read(ctx, CAMERAS))

    fun penalties(ctx: Context) = Penalties.parse(read(ctx, PENALTIES))

    fun busLanes(ctx: Context): List<BusLane> = parseBusLanes(read(ctx, BUS_LANES))


    fun parking(ctx: Context): List<ParkingCamera> = parseParking(read(ctx, PARKING))

    fun parseParking(json: String): List<ParkingCamera> {
        val a = JSONObject(json).getJSONArray("cameras")
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            ParkingCamera(o.getString("name"), o.optString("city"), o.getDouble("lat"), o.getDouble("lon"))
        }.onEach { require(it.lat in 29.0..34.0 && it.lon in 34.0..36.0) { "bad position ${it.name}" } }
    }

    fun sections(ctx: Context): List<AverageSection> = parseSections(read(ctx, SECTIONS))

    /** Average-speed sections; an empty list is valid (none published yet). */
    fun parseSections(json: String): List<AverageSection> {
        val a = JSONObject(json).getJSONArray("sections")
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val from = o.getJSONArray("from"); val to = o.getJSONArray("to")
            AverageSection(o.optString("name"), o.getInt("limit"), from.getDouble(0), from.getDouble(1),
                to.getDouble(0), to.getDouble(1), if (o.has("length_m")) o.getDouble("length_m") else null)
        }.onEach { require(it.limit in 30..130) { "bad limit ${it.limit}" } }
    }

    fun parseBusLanes(json: String): List<BusLane> {
        val root = JSONObject(json)
        val a = root.getJSONArray("sections")
        val sections = (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val from = o.getJSONArray("from"); val to = o.getJSONArray("to")
            BusLane(o.getString("road"), from.getDouble(0), from.getDouble(1), to.getDouble(0), to.getDouble(1))
        }
        val u = root.optJSONArray("lanes") ?: return sections
        fun windows(o: JSONObject, key: String) = o.optJSONArray(key)?.let { w ->
            (0 until w.length()).map { w.getJSONArray(it).let { p -> p.getDouble(0)..p.getDouble(1) } }
        } ?: emptyList()
        return sections + (0 until u.length()).map { i ->
            val o = u.getJSONObject(i)
            val from = o.getJSONArray("from"); val to = o.getJSONArray("to")
            BusLane(o.getString("name"), from.getDouble(0), from.getDouble(1), to.getDouble(0), to.getDouble(1),
                LaneHours(windows(o, "wk"), windows(o, "fri"), windows(o, "sat")))
        }
    }

    fun parseCameras(json: String): List<Camera> {
        val a = JSONObject(json).getJSONArray("cameras")
        return (0 until a.length()).map { i ->
            val c = a.getJSONObject(i)
            Camera(
                id = c.getLong("id"),
                lat = c.getDouble("lat"),
                lon = c.getDouble("lon"),
                limit = if (c.isNull("limit")) null else c.getInt("limit"),
                direction = if (c.isNull("direction")) null else c.getDouble("direction"),
                urban = c.optBoolean("urban", false),
                kind = when (c.optString("kind")) {
                    "red_light" -> Camera.Kind.RED_LIGHT
                    "average" -> Camera.Kind.AVERAGE
                    else -> Camera.Kind.SPEED
                },
                approaches = c.optJSONArray("approaches")?.let { h -> (0 until h.length()).map { h.getDouble(it) } }
                    ?.takeIf { it.isNotEmpty() },
            )
        }
    }

    /** Date of the data in use ("fetched" field), for the status line. */
    fun fetched(ctx: Context): String = israeliDate(JSONObject(read(ctx, CAMERAS)).optString("fetched", "?"))

    /** "2026-10-28" -> "28/10/2026" (he-IL short date); anything else is returned as is. */
    fun israeliDate(iso: String): String =
        runCatching { java.time.LocalDate.parse(iso.take(10)).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) }
            .getOrDefault(iso)

    fun read(ctx: Context, name: String): String {
        val local = java.io.File(ctx.filesDir, name)
        if (local.isFile) runCatching { return local.readText(Charsets.UTF_8) }
        return ctx.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
