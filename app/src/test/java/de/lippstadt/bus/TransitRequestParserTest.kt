package de.lippstadt.bus

import de.lippstadt.bus.data.parseNaturalTransitRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class TransitRequestParserTest {

    private val tz = TimeZone.getTimeZone("Europe/Berlin")

    /** Montag, 23.11.2026, 10:00 Uhr */
    private val now: Long = Calendar.getInstance(tz).apply {
        clear()
        set(2026, Calendar.NOVEMBER, 23, 10, 0, 0)
    }.timeInMillis

    private fun parse(text: String) = parseNaturalTransitRequest(text, now, tz)

    private fun calOf(millis: Long) = Calendar.getInstance(tz).apply { timeInMillis = millis }

    @Test
    fun parsesDestinationAndMode() {
        val p = parse("Wann fährt ein Bus zum Rathaus")
        assertEquals("Rathaus", p.destination)
        assertEquals("BUS", p.preferredMode)
        assertNull(p.poiCategory)
    }

    @Test
    fun fromToUsesDestination() {
        val p = parse("Von der Lange Straße nach Bad Waldliesborn")
        assertEquals("Bad Waldliesborn", p.destination)
    }

    @Test
    fun cityEssenIsNotRestaurant() {
        val p = parse("Wie komme ich nach Essen")
        assertNull(p.poiCategory)
        assertEquals("Essen", p.destination)
    }

    @Test
    fun nearestStopIsPoiSearch() {
        val p = parse("Wo ist die nächste Haltestelle")
        assertTrue(p.poiCategory!!.isTransitStopSearch)
        assertNull(p.poiAnchorPlace)
    }

    @Test
    fun poiWithAnchorKeepsCase() {
        val p = parse("Apotheke am Rathausplatz")
        assertEquals("Apotheke", p.poiCategory!!.label)
        assertEquals("Rathausplatz", p.poiAnchorPlace)
    }

    @Test
    fun poiNearbyHasNoAnchor() {
        val p = parse("Bäckerei in der Nähe")
        assertEquals("Bäckerei", p.poiCategory!!.label)
        assertNull(p.poiAnchorPlace)
    }

    @Test
    fun brandSearchFiltersByName() {
        val p = parse("Wie komme ich zum Rewe")
        assertEquals("Rewe", p.poiCategory!!.label)
        assertTrue(p.poiCategory!!.overpassQueries.all { it.contains("rewe") })
    }

    @Test
    fun stopAsOriginDoesNotHijackDestination() {
        val p = parse("Bus von der Haltestelle Lipperoder Straße zum Rathaus")
        assertNull(p.poiCategory)
        assertEquals("Rathaus", p.destination)
    }

    @Test
    fun relativeMinutes() {
        val p = parse("In 30 Minuten zum Rathaus")
        assertEquals(now + 30 * 60_000L, p.targetTimeMillis)
        assertEquals("Rathaus", p.destination)
    }

    @Test
    fun tomorrowAtTime() {
        val p = parse("Morgen um 7:30 zum Rathaus")
        val c = calOf(p.targetTimeMillis!!)
        assertEquals(24, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, c.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, c.get(Calendar.MINUTE))
        assertEquals("Rathaus", p.destination)
    }

    @Test
    fun dateAtEndOfSentence() {
        val p = parse("Zum Rathaus am 24.12.")
        val c = calOf(p.targetTimeMillis!!)
        assertEquals(24, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(Calendar.DECEMBER, c.get(Calendar.MONTH))
        assertEquals("Rathaus", p.destination)
    }

    @Test
    fun todayAloneMeansNow() {
        val p = parse("Heute zum Rathaus")
        assertNull(p.targetTimeMillis)
        assertEquals("Rathaus", p.destination)
    }

    @Test
    fun pastTimeRollsToNextDay() {
        val p = parse("Um 8 Uhr zum Rathaus")
        val c = calOf(p.targetTimeMillis!!)
        assertEquals(24, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(8, c.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun eveningShiftsHour() {
        val p = parse("Heute abend um 7 zum Rathaus")
        val c = calOf(p.targetTimeMillis!!)
        assertEquals(23, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(19, c.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun weekdayDefaultsToMorning() {
        val p = parse("Freitag nach Paderborn")
        assertNotNull(p.targetTimeMillis)
        val c = calOf(p.targetTimeMillis!!)
        assertEquals(Calendar.FRIDAY, c.get(Calendar.DAY_OF_WEEK))
        assertEquals(8, c.get(Calendar.HOUR_OF_DAY))
        assertEquals("Paderborn", p.destination)
    }

    @Test
    fun genericStationMeansNearestStation() {
        for (q in listOf("Bahnhof", "Zum Bahnhof", "Wo ist der nächste Bahnhof", "Bahnhof in der Nähe")) {
            assertEquals(q, "Nächster Bahnhof", parse(q).poiCategory?.label)
        }
    }

    @Test
    fun namedStationIsNormalSearch() {
        val p = parse("Lippstadt Bahnhof")
        assertNull(p.poiCategory)
        assertEquals("Lippstadt Bahnhof", p.destination)
    }

    @Test
    fun hairdresserIsPoi() {
        assertEquals("Friseur", parse("friseur").poiCategory?.label)
    }

    @Test
    fun ignoresFillerPhrases() {
        assertEquals("Lippstadt", parse("Ich möchte nach Lippstadt").destination)
        assertEquals("Rathaus", parse("zum Rathaus").destination)
        assertEquals("Lippstadt", parse("Wie komme ich am besten nach Lippstadt").destination)
        assertEquals("Bad Waldliesborn", parse("Ich möchte nach Bad Waldliesborn fahren").destination)
        assertEquals("Rathaus", parse("Ich will zum Rathaus, bitte").destination)
        assertEquals("Erwitte", parse("Kannst du mir sagen, wie ich nach Erwitte komme?").destination)
        assertEquals("Lange Straße", parse("Ich muss zur Lange Straße").destination)
    }

    @Test
    fun namedStopIsNotNearestStopSearch() {
        val p = parse("Ich möchte zur Haltestelle Lippstadt Rathaus")
        assertNull(p.poiCategory)
        assertEquals("Lippstadt Rathaus", p.destination)
        assertTrue(parse("Ich möchte zur nächsten Haltestelle").poiCategory!!.isTransitStopSearch)
        assertTrue(parse("Haltestelle in der Nähe").poiCategory!!.isTransitStopSearch)
    }

    @Test
    fun cemeteryWithPlaceName() {
        for (q in listOf("Friedhof Cappel", "Friedhof in Cappel", "Wie komme ich zum Friedhof Cappel?")) {
            assertEquals(q, "Cappel", parse(q).poiAnchorPlace)
        }
        for (q in listOf("Friedhof", "Hauptfriedhof", "Friedhof in der Nähe", "Friedhof hier")) {
            assertNull(q, parse(q).poiAnchorPlace)
        }
    }
}
