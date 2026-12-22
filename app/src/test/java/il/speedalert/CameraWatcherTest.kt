// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.speedalert

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraWatcherTest {
    private val penalties = Penalties(
        urban = listOf(Penalties.Band(1, 20, Penalty(250, 0, false)), Penalties.Band(21, 30, Penalty(750, 8, false))),
        interurban = listOf(Penalties.Band(1, 25, Penalty(250, 0, false)), Penalties.Band(26, 40, Penalty(750, 8, false))),
    )

    // Camera on a north-bound road; 0.0001 deg latitude is about 11 m.
    private val cam = Camera(1, 32.0050, 34.8, limit = 90, direction = null, urban = false)
    private fun watcher(vararg cams: Camera) = CameraWatcher(cams.toList(), penalties)

    /** Drives north from [fromLat] to [toLat] in 11 m steps, one fix per second; returns the alerts. */
    private fun drive(w: CameraWatcher, fromLat: Double, toLat: Double, speed: Double, heading: (Int) -> Double = { 0.0 }): List<Alert> {
        val alerts = mutableListOf<Alert>()
        var lat = fromLat
        var i = 0
        while (lat <= toLat) {
            w.onLocation(lat, 34.8, speed, heading(i))?.let(alerts::add)
            lat += 0.0001
            i++
        }
        return alerts
    }

    @Test fun distanceIsTheOneLeftWhenHeard() {
        // 108 km/h = 30 m/s; fix 500 ms old, 3 beeps of 300 ms, engine start 400 ms, 75 ms per unit:
        // the opening "מצלמה רגילה בעוד " (18 units) is over after 0.5+0.9+0.4+1.35 = 3.15 s, 94.5 m on.
        val w = watcher(cam).apply { timing = SpeechTiming(400.0, 75.0, 300).apply { fixAgeMs = 500 } }
        assertEquals("מצלמה רגילה בעוד 410 מטר. מהירות נוכחית 108. מותרת 90. הוֹרֵד 18 קילומטר לשעה. קנס 250 שקלים.",
            w.message(cam, 500.0, 108.0))
        // Near the camera the full sentence would end after it: the fine and then the speed go.
        val short = w.message(cam, 200.0, 108.0)
        assertTrue(short, short.startsWith("מצלמה רגילה בעוד 110 מטר.") && !short.contains("קנס"))
        assertEquals("מצלמה רגילה בעוד 10 מטר. מותרת 90. הוֹרֵד 18 קילומטר לשעה.", w.message(cam, 60.0, 108.0))
    }

    @Test fun timingLearnsFromSpokenSentences() {
        val t = SpeechTiming(400.0, 75.0)
        repeat(30) { t.learn("מצלמה רגילה בעוד 300 מטר.", 1000, 3000) }
        assertEquals(1000.0, t.startMs, 1.0)
        assertEquals(3000.0 / SpeechTiming.units("מצלמה רגילה בעוד 300 מטר."), t.msPerUnit, 0.5)
    }

    @Test fun alertsWithCurrentSpeedFrom500MetresUntilPassed() {
        // Fixes every 11 m from 556 m before the camera: every fix inside 500 m speaks until it is passed.
        val alerts = drive(watcher(cam), 32.0000, 32.0120, 120.0)
        assertTrue(alerts.all { it.repeat })
        assertEquals(44, alerts.size)
        assertEquals("מצלמה רגילה בעוד 480 מטר. מהירות נוכחית 120. מותרת 90. הוֹרֵד 30 קילומטר לשעה. קנס 750 שקלים ועוד 8 נקודות.",
            alerts[0].text)
        assertTrue(alerts.last().text.substringAfter("בעוד ").substringBefore(" ").toInt() <= 20)
    }

    @Test fun passSoundOncePerCameraJustBeforeIt() {
        val w = watcher(cam)
        val marks = mutableListOf<Pair<Double, Pair<Long, Long>>>()
        var lat = 32.0000
        while (lat <= 32.0120) {
            w.onLocation(lat, 34.8, 120.0, 0.0)
            w.passAt?.let { marks += Geo.distance(lat, 34.8, cam.lat, cam.lon) to it }
            lat += 0.0001
        }
        assertEquals(1, marks.size)
        val (d, at) = marks[0]
        assertEquals(1L, at.first)
        assertTrue(d <= 60.0)                                       // within 1.5 s (+10 m) at 120 km/h
        assertEquals(((d - 10) / (120 / 3.6) * 1000).toLong(), at.second)   // timed to 10 m before the camera
    }

    @Test fun legalSpeedAnnouncesSpeedAndLimit() {
        val alerts = drive(watcher(cam), 31.9990, 32.0010, 85.0)
        assertEquals("מצלמה רגילה בעוד 480 מטר. מהירות נוכחית 85. מותרת 90. מהירות תקינה.", alerts[0].text)
    }

    /** The time of a car that left 32.0 at [kmh], for the limit messages. */
    private fun ms(lat: Double, kmh: Double) = ((lat - 32.0) * 111_195 / (kmh / 3.6) * 1000).toLong()

    /** Drives at [kmh] with a voice that takes the time of [SpeechTiming]; returns what was spoken. */
    private fun spokenOnTheWay(w: CameraWatcher, kmh: (Double) -> Double): List<String> {
        val t = SpeechTiming().also { w.timing = it }
        val said = mutableListOf<String>()
        var lat = 32.0; var now = 0L; var busy = 0L
        while (lat < 32.0060 && now < 3_600_000) {
            val v = kmh(lat)
            val a = w.onLocation(lat, 34.8, v, if (v >= 10) 0.0 else null)
            if (a != null && a.repeat && now >= busy) { said += a.text; w.spoken(a.key); busy = now + t.until(a.text, 1).toLong() }
            lat += v / 3.6 / 111_195; now += 1000
        }
        return said
    }

    @Test fun slowCarHearsNoMoreThanACarAtTheLimit() {
        // User request 2026-12-22: at 15 km/h no more alerts up to the camera than at the limit.
        val atLimit = spokenOnTheWay(watcher(cam)) { 90.0 }.size
        assertTrue("$atLimit", atLimit in 2..4)
        for (v in listOf(15.0, 30.0, 60.0)) {
            val n = spokenOnTheWay(watcher(cam)) { v }.size
            assertTrue("$v: $n, at the limit $atLimit", n in 1..atLimit)
        }
    }

    @Test fun silentWhileStandingNearTheCamera() {
        // User request 2026-12-22 (before it, the alert went on at a red light).
        val w = watcher(cam)
        drive(w, 32.0000, 32.0030, 60.0)
        w.spoken(w.approaching)
        for (i in 0 until 60) {
            assertNull(w.onLocation(32.0030 + listOf(0.0, 0.00004, -0.00003, 0.00005)[i % 4], 34.8, 0.0, null))
            assertEquals(CameraWatcher.KEY + cam.id, w.approaching)      // still ahead: speed messages stay silent
        }
        assertTrue(drive(w, 32.0031, 32.0049, 60.0).isNotEmpty())        // drives on: heard again before the camera
    }

    @Test fun goingOverTheLimitIsToldAtOnceButOnce() {
        val w = watcher(cam)
        drive(w, 32.0000, 32.0010, 80.0); w.spoken(w.approaching)
        assertNull(w.onLocation(32.0011, 34.8, 80.0, 0.0))
        assertNotNull(w.onLocation(32.0012, 34.8, 100.0, 0.0)); w.spoken(w.approaching)
        assertNull(w.onLocation(32.0013, 34.8, 85.0, 0.0))
        assertNull(w.onLocation(32.0014, 34.8, 100.0, 0.0))
    }

    @Test fun onlyCamerasOfOurDirectionOfTravel() {
        // User request 2026-12-22: not the opposite carriageway, not the road under the bridge.
        fun n(c: Camera) = drive(watcher(c), 32.0000, 32.0045, 80.0).size
        val red = cam.copy(kind = Camera.Kind.RED_LIGHT)
        for (c in listOf(cam, red)) {
            assertEquals(0, n(c.copy(direction = 180.0)))
            assertEquals(0, n(c.copy(approaches = listOf(180.0))))
            assertEquals(0, n(c.copy(approaches = listOf(90.0, 270.0))))
            assertTrue(n(c.copy(approaches = listOf(350.0, 170.0))) > 0)
            assertTrue(n(c.copy(direction = 180.0, approaches = listOf(5.0))) > 0)   // the roads count, not the OSM tag
            assertTrue(n(c) > 0)                                                  // unknown: announced
        }
    }

    @Test fun parallelRoadDoesNotCountWhenWeAreOnAnother() {
        // Log 2026-12-22: 3 m from the 70 road, 20 m from the 100 road beside it. 1 m = 1.06 units of longitude.
        fun at(near: Int, far: Int, other: Int = 100) = Roads.parse(
            "# test\n70 0 3200000 ${3480000 + near} 1000 0\n$other 0 3200000 ${3480000 - far} 1000 0\n").at(32.005, 34.8, 0.0)?.limit
        assertEquals(70, at(3, 19))
        assertEquals(100, at(3, 12))    // outer lane of a wide highway beside a service road
        assertEquals(100, at(9, 19))    // on neither: the higher one, as before
        assertEquals(70, at(3, 19, 0))   // nor does one beside us with an unknown limit
        assertNull(at(3, 12, 0))
    }

    @Test fun limitsCloseTogetherAreNotSaidOneAfterTheOther() {
        // Log 2026-12-22: 70, 100, 70 within 14 s. A 200 m stretch of 100 at 60 km/h (12 s), then 70 again.
        fun said(text: String, kmh: Double): List<Pair<Long, String>> {
            val w = LimitWatcher().apply { roads = Roads.parse(text) }
            val out = mutableListOf<Pair<Long, String>>()
            var lat = 32.0010
            while (lat < 32.0190) {
                val now = ms(lat, kmh)
                w.onLocation(lat, 34.8, kmh, 0.0, now)?.let { out += now to it.text.removePrefix(LimitWatcher.PREFIX) }
                lat += kmh / 3.6 / 111_195
            }
            return out
        }
        val short = "# test\n70 1 3200000 3480000 1000 0\n100 0 3201000 3480000 70 0\n70 1 3201070 3480000 1000 0\n"
        assertEquals(listOf("70."), said(short, 80.0).map { it.second })
        // Three real changes: every pair at least the gap apart, the last limit is said.
        val steps = "# test\n50 1 3200000 3480000 700 0\n70 1 3200700 3480000 250 0\n90 0 3200950 3480000 1000 0\n"
        val s = said(steps, 80.0)
        assertEquals("90.", s.last().second)
        assertTrue("$s", s.zipWithNext().all { (a, b) -> b.first - a.first >= LimitWatcher.GAP_MS })
    }

    @Test fun silentAfterPassingEvenWithHeadingJitter() {
        // Field report 2026-10-28: alerts continued after the camera.
        val w = watcher(cam)
        drive(w, 32.0000, 32.0049, 100.0) { i -> if (i % 2 == 0) 20.0 else 340.0 }
        assertTrue(drive(w, 32.0053, 32.0140, 100.0) { i -> if (i % 2 == 0) 20.0 else 340.0 }.isEmpty())
    }

    @Test fun oppositeDirectionTwinIsSilent() {
        val twin = cam.copy(id = 2, lat = 32.0060)
        val alerts = drive(watcher(cam, twin), 32.0000, 32.0120, 100.0)
        assertTrue(alerts.isNotEmpty())
        // Every alert is about the first camera: the distance only goes down.
        val metres = alerts.map { it.text.substringAfter("בעוד ").substringBefore(" ").toInt() }
        assertEquals(metres.sortedDescending(), metres)
    }

    @Test fun ignoresCameraBehindOrOffToTheSide() {
        assertTrue(drive(watcher(cam), 32.0000, 32.0010, 100.0) { 180.0 }.isEmpty())
        assertTrue(drive(watcher(cam), 32.0000, 32.0010, 100.0) { 90.0 }.isEmpty())
    }

    @Test fun ignoresCameraFacingAcrossTheRoad() {
        assertTrue(drive(watcher(cam.copy(direction = 90.0)), 32.0000, 32.0045, 100.0).isEmpty())
    }

    @Test fun alertsAgainOnNextPass() {
        val w = watcher(cam)
        drive(w, 32.0000, 32.0060, 100.0)
        assertNull(w.onLocation(31.9900, 34.8, 100.0, 180.0)) // > 1 km away: forgotten
        assertTrue(drive(w, 32.0000, 32.0045, 100.0).isNotEmpty())
    }

    @Test fun redLightCameraRepeatsUntilPassed() {
        val red = cam.copy(kind = Camera.Kind.RED_LIGHT, limit = 50)
        val w = watcher(red)
        val alerts = drive(w, 32.0000, 32.0049, 60.0)
        assertTrue(alerts.size > 20 && alerts.all { it.repeat })
        assertEquals("מצלמת רמזור בעוד 280 מטר.", alerts[0].text)
        assertTrue(drive(w, 32.0053, 32.0120, 60.0).isEmpty())
        // Under the limit the alert says so.
        assertEquals("מצלמת רמזור בעוד 280 מטר. מהירות תקינה.", drive(watcher(red), 32.0000, 32.0030, 45.0)[0].text)
    }

    @Test fun redLightCameraSilentAfterStopping() {
        val w = watcher(cam.copy(kind = Camera.Kind.RED_LIGHT, limit = 50))
        assertTrue(drive(w, 32.0000, 32.0040, 60.0).isNotEmpty())
        assertNull(w.onLocation(32.0045, 34.8, 0.0, null))     // stopped at the light
        assertTrue(drive(w, 32.0046, 32.0049, 30.0).isEmpty())  // green: drives on, silent
    }

    @Test fun speedingWithoutCamera() {
        // A north-south road, limit 50, urban: "50 1 lat lon dlat dlon".
        val roads = Roads.parse("# test\n50 1 3200000 3480000 1000 0\n")
        val w = SpeedingWatcher(penalties).apply { this.roads = roads }
        assertNull(w.onLocation(32.002, 34.8, 75.0, 0.0))            // 25 over: no alert
        assertNull(w.onLocation(32.002, 34.8, 80.0, 0.0))            // 30 over: confirming
        assertNull(w.onLocation(32.002, 34.8, 80.0, 0.0))
        val a = w.onLocation(32.002, 34.8, 80.0, 180.0)              // either direction of the road
        assertEquals("חריגת מהירות. מהירות נוכחית 80. מותרת 50. הוֹרֵד 30 קילומטר לשעה. קנס 750 שקלים ועוד 8 נקודות.", a!!.text)
        assertTrue(a.repeat)
        assertEquals(SpeedingWatcher.KEY, a.key)
        // Field report 2026-11-08: a fix without a road match does not silence an alert under way.
        assertNotNull(w.onLocation(32.002, 34.8, 80.0, 90.0))        // crossing, not along the road
        assertNotNull(w.onLocation(32.002, 34.8031, 80.0, 0.0))      // 290 m off the road
        assertEquals("חריגת מהירות. מהירות נוכחית 60. מותרת 50. הוֹרֵד 10 קילומטר לשעה. קנס 250 שקלים.",
            w.onLocation(32.002, 34.8, 60.0, 0.0)!!.text)            // slowing down, still over: goes on
        assertNotNull(w.onLocation(32.002, 34.8, 51.0, 0.0))         // 1 over: still goes on
        assertEquals("מהירות תקינה. מותרת 50.", w.onLocation(32.002, 34.8, 48.0, 0.0)!!.text)
        assertNull(w.onLocation(32.002, 34.8, 45.0, 0.0))            // said once
        assertNull(w.onLocation(32.002, 34.8, 60.0, 0.0))            // 10 over again: under the start threshold
    }

    @Test fun speedingAtTheLimitIsNeverReduceZero() {
        val roads = Roads.parse("# test\n50 1 3200000 3480000 1000 0\n")
        val w = SpeedingWatcher(penalties).apply { this.roads = roads }
        repeat(3) { w.onLocation(32.002, 34.8, 85.0, 0.0) }
        assertNotNull(w.onLocation(32.002, 34.8, 85.0, 0.0))
        // 50.4 is spoken "50": that is the limit, so "מהירות תקינה", not "הוֹרֵד 0" or "הוֹרֵד 1".
        assertEquals("מהירות תקינה. מותרת 50.", w.onLocation(32.002, 34.8, 50.4, 0.0)!!.text)
        assertEquals("מצלמה רגילה בעוד 500 מטר. מהירות נוכחית 90. מותרת 90. מהירות תקינה.", watcher(cam).message(cam, 500.0, 90.4))
    }

    @Test fun speedingGoesOnInACurveWithoutTheLimit() {
        // Field report 2026-11-20: the alert stopped in every curve (no road match) until the road was straight again.
        val roads = Roads.parse("# test\n50 1 3200000 3480000 1000 0\n")
        val w = SpeedingWatcher(penalties).apply { this.roads = roads }
        repeat(4) { w.onLocation(32.002, 34.8, 85.0, 0.0) }
        repeat(100) { assertEquals("חריגת מהירות. מהירות נוכחית 85.", w.onLocation(32.002, 34.9, 85.0, 0.0)!!.text) }   // no road here
        assertEquals("חריגת מהירות. מהירות נוכחית 85.", w.onLocation(32.002, 34.8, 85.0, 45.0)!!.text)   // across the road: no match
        assertTrue(w.onLocation(32.002, 34.8, 85.0, 0.0)!!.text.contains("מותרת 50."))   // back on the road: the limit again
        assertEquals("חריגת מהירות. מהירות נוכחית 55.", w.onLocation(32.002, 34.9, 55.0, 0.0)!!.text)   // still over the last limit
        val ok = w.onLocation(32.002, 34.9, 50.0, 0.0)!!
        assertEquals(CameraWatcher.OK, ok.text)                      // the closing sentence, without the limit
        assertTrue(!ok.repeat)
        assertNull(w.onLocation(32.002, 34.9, 50.0, 0.0))
    }

    @Test fun speedingJudgesTheRoadWhereTheSentenceIsHeard() {
        // 50 from lat 32.0000 to 32.0100, then 90 to 32.0300; at 90 km/h the middle of the sentence is about 100 m on.
        val roads = Roads.parse("# test\n50 1 3200000 3480000 1000 0\n90 0 3201000 3480000 2000 0\n")
        val t = SpeechTiming(startMs = 400.0, msPerUnit = 75.0)
        val w = SpeedingWatcher(penalties).apply { this.roads = roads; timing = t }
        repeat(5) { assertNull(w.onLocation(32.0095, 34.8, 90.0, 0.0)) }   // 40 over 50 here, but heard on the 90 road
        val early = SpeedingWatcher(penalties).apply { this.roads = roads }
        repeat(2) { early.onLocation(32.0095, 34.8, 90.0, 0.0) }
        assertNotNull(early.onLocation(32.0095, 34.8, 90.0, 0.0))          // without timing: the road under the car
    }

    @Test fun aLimitAlreadySaidIsNotSaidAgainByItself() {
        // User request 2026-12-08: after "מהירות תקינה. מותרת 50." no "מהירות מותרת 50." right after.
        val roads = Roads.parse("# test\n50 1 3200000 3480000 1000 0\n")
        val w = LimitWatcher().apply { this.roads = roads }
        w.heard(50, 0)
        repeat(5) { assertNull(w.onLocation(32.002, 34.8, 50.0, 0.0, 20_000L + it * 1000)) }
        val s = SpeedingWatcher(penalties).apply { this.roads = roads }
        repeat(2) { s.onLocation(32.002, 34.8, 85.0, 0.0) }
        assertEquals(50, s.onLocation(32.002, 34.8, 85.0, 0.0)!!.limit)   // the alert carries the limit it says
        assertEquals(50, s.onLocation(32.002, 34.8, 50.0, 0.0)!!.limit)   // and so does "מהירות תקינה. מותרת 50."
    }

    @Test fun limitLogLineHasExactTimeAndPlace() {
        val l = LimitLog.line(0L, 70, 31.9876543, 34.7712346, 4.2f, 63.4, 12.0, 41.6).split(",")
        assertEquals(LimitLog.HEADER.split(",").size, l.size)
        assertTrue(l[0].matches(Regex("""\d\d/\d\d/\d{4} \d\d:\d\d:\d\d\.\d{3}""")))
        assertEquals(listOf("70", "31.987654", "34.771235", "4", "63", "12", "42"), l.drop(2))
    }

    @Test fun limitIsSaidAtEveryChange() {
        val roads = Roads.parse("# test\n50 1 3200000 3480000 1000 0\n90 0 3201000 3480000 2000 0\n")
        val w = LimitWatcher().apply { this.roads = roads }
        val said = mutableListOf<Pair<Double, String>>()
        var lat = 32.0010
        while (lat < 32.0200) {                                       // a fix every 11 m
            w.onLocation(lat, 34.8, 60.0, 0.0, ms(lat, 60.0))?.let { assertTrue(!it.repeat); said += lat to it.text }
            lat += 0.0001
        }
        assertEquals(listOf("מהירות מותרת 50.", "מהירות מותרת 90."), said.map { it.second })
        assertTrue(said[1].first < 32.0100)                           // said before the change, not after
        assertNull(w.onLocation(32.0122, 34.9, 60.0, 0.0, 999_000))            // no road: keeps the last limit
        assertNull(w.onLocation(32.0122, 34.8, 60.0, null, 999_000))           // standing still: nothing
    }

    @Test fun aShortStretchOfAnotherLimitIsNotSaid() {
        // Database check 2026-12-08: a 10 m link of 50 between two 40 roads (heard over about 50 m, since a road
        // within 20 m with a higher limit wins) says nothing.
        val roads = Roads.parse("# test\n40 1 3200000 3480000 1000 0\n50 1 3201000 3480000 9 0\n40 1 3201009 3480000 1000 0\n")
        val w = LimitWatcher().apply { this.roads = roads }
        val said = mutableListOf<String>()
        var lat = 32.0010
        while (lat < 32.0190) { w.onLocation(lat, 34.8, 50.0, 0.0, ms(lat, 50.0))?.let { said += it.text }; lat += 0.0001 }
        assertEquals(listOf("מהירות מותרת 40."), said)
    }

    @Test fun limitIsSaidBeforeTheChangeSoItsMiddleIsHeardThere() {
        val roads = Roads.parse("# test\n50 1 3200000 3480000 1000 0\n90 0 3201000 3480000 2000 0\n")
        val w = LimitWatcher().apply { this.roads = roads; timing = SpeechTiming(startMs = 400.0, msPerUnit = 75.0) }
        // 100 km/h; the sentence starts about 1 s after the fix and its middle is heard about 1 s later,
        // the confirming fix comes 2 s later: the change at 32.0100 is announced some 100 m before it.
        var said: Double? = null
        var lat = 32.0050
        while (lat < 32.0100 && said == null) {
            if (w.onLocation(lat, 34.8, 100.0, 0.0, ms(lat, 100.0))?.text == "מהירות מותרת 90.") said = lat
            lat += 0.0001
        }
        assertNotNull(said)
        assertTrue("$said", said!! < 32.0095)
    }

    @Test fun limitChangeHasOneBeepAndLeavesTheEventOpen() {
        val b = EventBeeps()
        assertEquals(3, b.forNext(Alert("x", repeat = true, key = SpeedingWatcher.KEY), 0))
        assertEquals(1, b.forNext(Alert("מהירות מותרת 90.", repeat = false, key = LimitWatcher.KEY), 500))
        assertEquals(1, b.forNext(Alert("x", repeat = true, key = SpeedingWatcher.KEY), 1000))
    }

    @Test fun regularAndAverageCamerasAreNamed() {
        val avg = cam.copy(kind = Camera.Kind.AVERAGE)
        assertTrue(watcher(avg).message(avg, 500.0, 80.0).startsWith("מצלמת ממוצע בעוד 500 מטר."))
        assertTrue(watcher(cam).message(cam, 500.0, 80.0).startsWith("מצלמה רגילה בעוד 500 מטר."))
        assertTrue(drive(watcher(avg), 32.0000, 32.0040, 80.0).isNotEmpty())   // announced from 500 m like a speed camera
    }

    @Test fun beepsThreeThenOneUntilTheEventEnds() {
        val b = EventBeeps()
        val speeding = Alert("x", repeat = true, key = SpeedingWatcher.KEY)
        val ok = Alert("ok", repeat = false, key = SpeedingWatcher.KEY)
        val camera = Alert("c", repeat = true, key = CameraWatcher.KEY + 1)
        var t = 0L
        fun next(a: Alert): Int { t += 1000; b.tick(listOf(a.key), t); return b.forNext(a, t) }
        assertEquals(listOf(3, 1, 1, 1), listOf(next(speeding), next(speeding), next(speeding), next(ok)))
        assertEquals(3, next(speeding))                               // a new event after the closing sentence
        assertEquals(listOf(3, 1), listOf(next(camera), next(camera)))   // the camera silences speeding: its own event
        t += 5000; b.tick(emptyList(), t)                             // camera passed, nothing due for 5 s
        assertEquals(3, next(speeding))
        assertEquals(1, next(Alert("long gap still same event", repeat = true, key = SpeedingWatcher.KEY)))
    }

    @Test fun cameraNotAheadAfterTurningOff() {
        val w = watcher(cam)
        val before = drive(w, 32.0000, 32.0015, 80.0)
        assertTrue(before.isNotEmpty())                               // announced, about 390 m before it
        // Turns east onto another road: the camera falls behind to the side.
        val after = (1..10).mapNotNull { w.onLocation(32.0015, 34.8 + it * 0.0005, 80.0, 90.0) }
        val end = after.dropWhile { it.repeat }                       // the first step east is within GPS jitter
        assertEquals(listOf(CameraWatcher.NOT_AHEAD), end.map { it.text })     // once, then quiet
        assertEquals(CameraWatcher.KEY + cam.id, end[0].key)            // closes the camera event: one beep
        assertNull(w.passAt)
    }

    @Test fun speedingFollowsTheNewRoadLimit() {
        // Two north-south roads: limit 50 at 34.8, limit 80 at 34.81.
        val roads = Roads.parse("# test\n50 1 3200000 3480000 1000 0\n80 0 3200000 3481000 1000 0\n")
        val w = SpeedingWatcher(penalties).apply { this.roads = roads }
        repeat(3) { w.onLocation(32.002, 34.8, 85.0, 0.0) }
        assertTrue(w.onLocation(32.002, 34.8, 85.0, 0.0)!!.text.contains("מותרת 50. הוֹרֵד 35"))
        assertTrue(w.onLocation(32.003, 34.81, 85.0, 0.0)!!.text.contains("מותרת 80. הוֹרֵד 5"))   // changed road, still over
        assertEquals("מהירות תקינה. מותרת 80.", w.onLocation(32.004, 34.81, 79.0, 0.0)!!.text)
    }

    @Test fun speedingUsesTheFasterRoadBesideARamp() {
        // Field report 2026-10-29: a 50 km/h ramp 8 m from the car, the 90 km/h highway 12 m away.
        val roads = Roads.parse(listOf("90 0 3200000 3480000 1000 0", "50 1 3200000 3480015 1000 0",
            "0 0 3200000 3490000 1000 0").joinToString("\n"))
        assertEquals(90, roads.at(32.002, 34.80008, 0.0)!!.limit)
        val w = SpeedingWatcher(penalties).apply { this.roads = roads }
        repeat(5) { assertNull(w.onLocation(32.002, 34.80008, 100.0, 0.0)) }
        // Unknown limit (0) on the road: no alert at any speed.
        assertNull(roads.at(32.002, 34.9, 0.0))
    }

    @Test fun israeliDate() {
        assertEquals("28/10/2026", Database.israeliDate("2026-10-28"))
        assertEquals("?", Database.israeliDate("?"))
    }

    @Test fun busLaneAnnouncedOnceOnEntry() {
        val lane = BusLane("כביש 9", 32.0100, 34.8, 32.0300, 34.8)
        val w = BusLaneWatcher(listOf(lane))
        val alerts = mutableListOf<Alert>()
        var lat = 32.0000
        while (lat <= 32.0450) { w.onLocation(lat, 34.8, 80.0, 0.0)?.let(alerts::add); lat += 0.0001 }
        assertEquals(listOf("אכיפת נתיב תחבורה ציבורית בכביש 9. אסור לנסוע בנתיב התחבורה הציבורית."), alerts.map { it.text })
    }

    private fun drive(w: BusLaneWatcher, from: Double, to: Double, heading: Double): List<String> {
        val out = mutableListOf<String>(); var lat = from; val step = if (to > from) 0.00005 else -0.00005
        while ((to - lat) * step > 0) { w.onLocation(lat, 34.8, 40.0, heading)?.let { out += it.text }; lat += step }
        return out
    }

    private val always = 0.0..24.0
    private fun urban(name: String, a: Double, b: Double, wk: List<ClosedFloatingPointRange<Double>> = listOf(always)) =
        BusLane(name, a, 34.8, b, 34.8, LaneHours(wk, listOf(always), emptyList()))

    @Test fun urbanLaneOneWayAndInHours() {
        val sunday10 = java.time.ZonedDateTime.of(2026, 11, 8, 10, 0, 0, 0, java.time.ZoneId.of("Asia/Jerusalem"))
        val lane = urban("הרצל : א - ב", 32.0100, 32.0120)
        val w = BusLaneWatcher(listOf(lane)).apply { clock = { sunday10 } }
        assertEquals(listOf("מצלמת אכיפה בנתיב התחבורה הציבורית בהרצל. אסור לנסוע בנתיב."), drive(w, 32.0080, 32.0150, 0.0))
        // Opposite direction: never.
        assertEquals(emptyList<String>(), drive(BusLaneWatcher(listOf(lane)).apply { clock = { sunday10 } }, 32.0150, 32.0080, 180.0))
        // Out of hours (Sun-Thu 16-19 only): never.
        val late = BusLaneWatcher(listOf(urban("הרצל", 32.0100, 32.0120, listOf(16.0..19.0)))).apply { clock = { sunday10 } }
        assertEquals(emptyList<String>(), drive(late, 32.0080, 32.0150, 0.0))
        // Saturday with no windows: never.
        val sat = BusLaneWatcher(listOf(lane)).apply { clock = { sunday10.minusDays(1) } }
        assertEquals(emptyList<String>(), drive(sat, 32.0080, 32.0150, 0.0))
    }

    @Test fun urbanLaneSegmentsOfOneStreetAnnouncedOnce() {
        val sunday10 = java.time.ZonedDateTime.of(2026, 11, 8, 10, 0, 0, 0, java.time.ZoneId.of("Asia/Jerusalem"))
        val w = BusLaneWatcher(listOf(urban("הרצל : א - ב", 32.0100, 32.0120), urban("הרצל : ב - ג", 32.0121, 32.0140)))
            .apply { clock = { sunday10 } }
        assertEquals(1, drive(w, 32.0080, 32.0160, 0.0).size)
    }

    @Test fun busLanesFileParses() {
        val lanes = Database.parseBusLanes(java.io.File("../data/buslanes.json").readText(Charsets.UTF_8))
        assertTrue(lanes.count { !it.oneWay } >= 6)
        assertTrue(lanes.count { it.oneWay } >= 60)
        assertTrue(lanes.all { it.aLat in 29.4..33.4 && it.aLon in 34.2..35.9 })
    }
}
