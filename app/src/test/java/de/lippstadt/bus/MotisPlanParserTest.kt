package de.lippstadt.bus

import de.lippstadt.bus.data.MotisPlanParser
import de.lippstadt.bus.data.TransitConnection
import de.lippstadt.bus.data.buildSpokenSummary
import de.lippstadt.bus.data.delayLabel
import de.lippstadt.bus.data.distanceMeters
import de.lippstadt.bus.data.isoToLocalHhMm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneId

class MotisPlanParserTest {

    private val berlin = ZoneId.of("Europe/Berlin")
    private val ref = OffsetDateTime.parse("2026-11-23T08:00:00Z").toInstant().toEpochMilli()

    private val json = """
    {"itineraries":[
      {"duration":1800,"legs":[
        {"mode":"WALK","duration":240,"distance":300,
         "from":{"name":"START","lat":51.67,"lon":8.34},
         "to":{"name":"Lippstadt Rathaus","lat":51.671,"lon":8.345},
         "legGeometry":{"points":"_p~iF~ps|U_ulLnnqC","precision":5},
         "startTime":"2026-11-23T08:06:00Z","endTime":"2026-11-23T08:10:00Z"},
        {"mode":"BUS","duration":600,"distance":4000,"routeShortName":"C1","headsign":"Bahnhof",
         "from":{"name":"Lippstadt Rathaus","lat":51.671,"lon":8.345},
         "to":{"name":"Bahnhof","lat":51.67,"lon":8.35},
         "startTime":"2026-11-23T08:12:00Z","scheduledStartTime":"2026-11-23T08:10:00Z","realTime":true,
         "endTime":"2026-11-23T08:22:00Z"},
        {"mode":"REGIONAL_RAIL","duration":600,"distance":15000,"routeShortName":"RB89","headsign":"Paderborn",
         "from":{"name":"Bahnhof","lat":51.67,"lon":8.35},
         "to":{"name":"END","lat":51.7,"lon":8.7},
         "startTime":"2026-11-23T08:26:00Z","endTime":"2026-11-23T08:36:00Z"}
      ]},
      {"duration":600,"legs":[
        {"mode":"BUS","routeShortName":"C2","headsign":"Alt",
         "from":{"name":"Alt"},"to":{"name":"END"},
         "startTime":"2026-11-23T07:30:00Z","endTime":"2026-11-23T07:40:00Z"}
      ]}
    ]}
    """.trimIndent()

    @Test
    fun convertsUtcToLocalTime() {
        assertEquals("09:15", isoToLocalHhMm("2026-11-23T08:15:00Z", berlin))
        assertEquals("10:15", isoToLocalHhMm("2026-07-01T08:15:00Z", berlin))
    }

    @Test
    fun parsesItineraryWithTransferAndDelay() {
        val list = MotisPlanParser.parse(json, "Paderborn Hbf", 51.7, 8.7, ref, berlin)
        // Zweite Verbindung liegt in der Vergangenheit und wird verworfen
        assertEquals(1, list.size)
        val c = list.first()
        assertEquals("C1 → RB89", c.summaryLines)
        assertEquals("09:12", c.firstDepartureTime)
        assertEquals("09:36", c.finalArrivalTime)
        assertEquals(2, c.firstDelayMinutes)
        assertEquals(1, c.transfersCount)
        assertFalse(c.isWalkOnly)
        assertTrue(c.legs.any { it.isTransfer && it.durationMinutes == 4 })
        assertEquals("Aktueller Standort", c.legs.first().fromStop)
        assertEquals("Paderborn Hbf", c.legs.last().toStop)
        // Streckenverlauf aus der Antwort, sonst gerade Linie zwischen den Haltestellen
        assertEquals(listOf(38.5 to -120.2, 40.7 to -120.95), c.legs.first().path)
        assertEquals(listOf(51.671 to 8.345, 51.67 to 8.35), c.legs[1].path)
        assertTrue(buildSpokenSummary(c).contains("9 Uhr 12"))
    }

    @Test
    fun showsDelayPerLegAndMarksMissingRealtime() {
        val legs = MotisPlanParser.parse(json, "Ziel", 51.7, 8.7, ref, berlin).first().transitLegs
        assertEquals(listOf("+2 Min (Plan 09:10)", "nur Fahrplan"), legs.map { delayLabel(it) })
        assertEquals("pünktlich", delayLabel(legs[0].copy(delayMinutes = 0)))

        val early = json.replace("\"startTime\":\"2026-11-23T08:12:00Z\"", "\"startTime\":\"2026-11-23T08:08:30Z\"")
        val leg = MotisPlanParser.parse(early, "Ziel", 51.7, 8.7, ref, berlin).first().transitLegs.first()
        assertEquals("2 Min früher (Plan 09:10)", delayLabel(leg))
    }

    @Test
    fun refreshKeepsSelectedJourneyWhenDelayChanges() {
        fun parse(s: String) = MotisPlanParser.parse(s, "Ziel", 51.7, 8.7, ref, berlin)
        val selected = parse(json).first()
        val later = parse(json.replace("2026-11-23T08:12:00Z", "2026-11-23T08:15:00Z"))
        val other = MotisPlanParser.directWalk(51.67, 8.34, "Ziel", 51.68, 8.34, ref, berlin)

        val (list, idx) = MotisPlanParser.mergeRefreshed(selected, listOf(other) + later, emptyList())!!
        assertEquals(1, idx)
        assertEquals(5, list[idx].firstDelayMinutes)
        // Nur in der S-/U-Bahn-Liste vorhanden: wird angehängt
        assertEquals(1, MotisPlanParser.mergeRefreshed(selected, listOf(other), later)!!.second)
        assertNull(MotisPlanParser.mergeRefreshed(selected, listOf(other), emptyList()))
    }

    @Test
    fun directWalkFallback() {
        val c = MotisPlanParser.directWalk(51.67, 8.34, "Ziel", 51.68, 8.34, ref, berlin)
        assertTrue(c.isWalkOnly)
        assertEquals(1, c.legs.size)
        assertTrue(c.totalWalkMeters in 1100..1125)
    }

    @Test
    fun directWalkCompetesWithBusByArrival() {
        fun plan(walkEnd: String) = """
        {"direct":[{"duration":780,"legs":[
          {"mode":"WALK","duration":780,"distance":950,"from":{"name":"START","lat":52.47,"lon":13.38},
           "to":{"name":"END","lat":52.46,"lon":13.37},
           "startTime":"2026-11-23T08:00:00Z","endTime":"$walkEnd"}]}],
         "itineraries":[{"duration":540,"legs":[
          {"mode":"BUS","routeShortName":"140","headsign":"X","from":{"name":"S Tempelhof"},"to":{"name":"END"},
           "startTime":"2026-11-23T08:03:00Z","endTime":"2026-11-23T08:09:00Z"}]}]}
        """.trimIndent()
        // Bus kommt 4 Min früher an → Bus oben
        val a = MotisPlanParser.parse(plan("2026-11-23T08:13:00Z"), "Ziel", 52.46, 13.37, ref, berlin)
        assertEquals(2, a.size)
        assertFalse(a.first().isWalkOnly)
        // Fußweg kommt 2 Min früher an → Fußweg oben (auch bei < 5 Min Unterschied)
        val b = MotisPlanParser.parse(plan("2026-11-23T08:07:00Z"), "Ziel", 52.46, 13.37, ref, berlin)
        assertTrue(b.first().isWalkOnly)
        assertEquals(950, b.first().totalWalkMeters)
    }

    /** Verbindung mit Ankunft in Minuten nach [ref]. */
    private fun conn(name: String, arrival: Int, transfers: Int, walk: Int, walkOnly: Boolean = false) =
        MotisPlanParser.directWalk(51.67, 8.34, "Ziel", 51.68, 8.34, ref, berlin).copy(
            summaryLines = name, arrivalMillis = ref + arrival * 60_000L,
            transfersCount = transfers, totalWalkMeters = walk, isWalkOnly = walkOnly
        )

    private fun order(vararg c: TransitConnection) =
        MotisPlanParser.sortConnections(c.toList()).map { it.summaryLines }

    @Test
    fun muchLessWalkingBeatsDirectConnection() {
        // Erlenstraße -> Hauptfriedhof: C2+C5 statt 1,5 km Fußweg zum Bahnhof
        assertEquals(listOf("C2 → C5", "C5"), order(conn("C5", 40, 0, 1500), conn("C2 → C5", 40, 1, 300)))
    }

    @Test
    fun directConnectionWinsWhenWalkingIsSimilar() {
        assertEquals(listOf("C5", "C2 → C5"), order(conn("C2 → C5", 40, 1, 300), conn("C5", 40, 0, 700)))
    }

    @Test
    fun clearlyEarlierArrivalBeatsLessWalking() {
        assertEquals(listOf("C5", "C2 → C5"), order(conn("C2 → C5", 45, 1, 300), conn("C5", 40, 0, 1500)))
    }

    @Test
    fun walkOnlyStaysOrderedByArrival() {
        assertEquals(
            listOf("C5", "Fußweg", "C2 → C5"),
            order(conn("C2 → C5", 43, 1, 300), conn("Fußweg", 42, 0, 2000, walkOnly = true), conn("C5", 40, 0, 1500))
        )
    }

    @Test
    fun longWalkToFirstStopAsksForNearerStop() {
        fun first(walkMinutes: Int) = MotisPlanParser.parse(json, "Ziel", 51.7, 8.7, ref, berlin).map { c ->
            c.copy(legs = c.legs.mapIndexed { i, l -> if (i == 0) l.copy(durationMinutes = walkMinutes) else l })
        }
        assertTrue(MotisPlanParser.startsWithLongWalk(first(22)))
        assertFalse(MotisPlanParser.startsWithLongWalk(first(4)))
        // Reiner Fußweg ist schon am schnellsten: keine zweite Abfrage
        assertFalse(MotisPlanParser.startsWithLongWalk(listOf(conn("Fußweg", 22, 0, 1500, walkOnly = true))))
        assertFalse(MotisPlanParser.startsWithLongWalk(emptyList()))
    }

    @Test
    fun addMissingSkipsKnownJourneysAndSorts() {
        val known = MotisPlanParser.parse(json, "Ziel", 51.7, 8.7, ref, berlin)
        val farWalk = known.map { it.copy(totalWalkMeters = 1500) }
        val nearer = MotisPlanParser.parse(json.replace("\"C1\"", "\"C2\""), "Ziel", 51.7, 8.7, ref, berlin)
        assertEquals(
            listOf("C2 → RB89", "C1 → RB89"),
            MotisPlanParser.addMissing(farWalk, known + nearer).map { it.summaryLines }
        )
    }

    @Test
    fun haversineDistance() {
        val d = distanceMeters(51.6717, 8.3447, 51.7189, 8.7575) // Lippstadt → Paderborn
        assertTrue(d in 28_000.0..30_000.0)
    }
}
