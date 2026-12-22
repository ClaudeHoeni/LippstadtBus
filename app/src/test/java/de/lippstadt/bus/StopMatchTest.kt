package de.lippstadt.bus

import de.lippstadt.bus.data.GeoCandidate
import de.lippstadt.bus.data.StopMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StopMatchTest {

    private fun stop(name: String, lat: Double = 52.466) = GeoCandidate(name, "", lat, 13.379, isStop = true)

    private val berlin = listOf(
        "Berliner Platz", "Berlinickeplatz (Berlin)", "Berliner Str. (Berlin)", "S+U Tempelhof (Berlin)",
        "S Südkreuz Bhf (Berlin)", "Alt-Tempelhof (Berlin)", "Viktoriastr. (Berlin)"
    ).map { stop(it) }

    private val lippstadt = listOf(
        "Lippstadt, Rathaus", "Lippstadt, Am Bernhardbrunnen", "Lippstadt, Bustreff Bahnhof",
        "Rixbeck, Kirche", "Bökenförde, Friedhofstr.", "Cappel, Helfkamp"
    ).map { stop(it) }

    private fun find(pool: List<GeoCandidate>, city: String, q: String) =
        StopMatch.best(pool, q, city, 52.466, 13.379).firstOrNull()?.name

    @Test
    fun findsStopDespiteTypos() {
        for (q in listOf("Berlinicke-Platz", "Berlineke-Platz", "Berlinecke Platz", "Berlin icke Platz", "Berlinikeplaz", "Berlin Berlinekeplatz")) {
            assertEquals(q, "Berlinickeplatz (Berlin)", find(berlin, "Berlin", q))
        }
        assertEquals("S Südkreuz Bhf (Berlin)", find(berlin, "Berlin", "Südkreutz"))
        assertEquals("Viktoriastr. (Berlin)", find(berlin, "Berlin", "Victoria Strasse"))
        assertEquals("Lippstadt, Rathaus", find(lippstadt, "Lippstadt", "Rathhaus Lipstadt"))
        assertEquals("Lippstadt, Am Bernhardbrunnen", find(lippstadt, "Lippstadt", "Bernhardbrunen"))
        assertEquals("Bökenförde, Friedhofstr.", find(lippstadt, "Lippstadt", "Bökenvörde Friedhofstraße"))
    }

    @Test
    fun stationBeatsDistrictOfSameName() {
        val pool = listOf(GeoCandidate("Tempelhof", "", 52.466, 13.379)) + berlin
        assertEquals("S+U Tempelhof (Berlin)", find(pool, "Berlin", "Tempelhoff"))
    }

    @Test
    fun unrelatedNamesAreNotCorrected() {
        for (q in listOf("Hamburg", "Paderborn", "Marienkirche", "Kaufhaus", "Zoo")) assertEquals(q, null, find(berlin + lippstadt, "Berlin", q))
    }

    @Test
    fun correctInputIsKept() {
        assertTrue(StopMatch.isKnown(berlin, "Berliner Platz"))
        assertTrue(StopMatch.isKnown(lippstadt, "Rathaus Lippstadt"))
        assertFalse(StopMatch.isKnown(berlin, "Berlineke-Platz"))
    }

    @Test
    fun namedCityBeatsNearerStopElsewhere() {
        val pool = listOf(stop("Dedinghausen, Bahnhof"), stop("Lippstadt, Bustreff Bahnhof", lat = 52.49))
        assertEquals("Lippstadt, Bustreff Bahnhof", find(pool, "Lippstadt", "Lipstadt Bahnhof"))
    }

    @Test
    fun nearerStopWinsOnSameName() {
        val near = stop("Soest, Kirche")
        val far = stop("Rixbeck, Kirche", lat = 52.55)
        assertEquals(near, StopMatch.best(listOf(far, near), "Kirrche", "", 52.466, 13.379).first())
    }
}
