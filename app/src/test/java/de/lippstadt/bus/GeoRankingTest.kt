package de.lippstadt.bus

import de.lippstadt.bus.data.GeoCandidate
import de.lippstadt.bus.data.GeoRanking
import org.junit.Assert.assertEquals
import org.junit.Test

class GeoRankingTest {

    // Standort: Berlin-Tempelhof
    private val lat = 52.4700
    private val lon = 13.3850

    @Test
    fun dropsFarAwayAlternatives() {
        val local = GeoCandidate("S+U Tempelhof (Berlin)", "12099 Tempelhof", 52.4703, 13.3857, isStop = true)
        val far = GeoCandidate("Marke, S-Bahnhof (Bus)", "06779 Raguhn-Jeßnitz", 51.70, 12.30, isStop = true)
        val result = GeoRanking.rank(listOf(far, local), "S-Bahnhof Tempelhof", lat, lon)
        assertEquals(listOf(local), result)
    }

    @Test
    fun nearbyWinsOverSameNameFarAway() {
        val farBhf = GeoCandidate("Bahnhof", "Hamburg", 53.55, 10.00, isStop = true)
        val nearBhf = GeoCandidate("Bahnhof", "Berlin", 52.48, 13.39, isStop = true)
        assertEquals(nearBhf, GeoRanking.rank(listOf(farBhf, nearBhf), "Bahnhof", lat, lon).first())
    }

    @Test
    fun explicitFarDestinationStillWorks() {
        val hamburg = GeoCandidate("Hamburg Hbf", "Hamburg", 53.553, 10.006, isStop = true)
        val result = GeoRanking.rank(listOf(hamburg), "Hamburg Hbf", lat, lon)
        assertEquals(listOf(hamburg), result)
    }

    @Test
    fun localMatchBeatsFarExactMatch() {
        // Lippstadt: "Tivoli" darf nicht in Metz landen
        val metz = GeoCandidate("TIVOLI", "57000 Moselle, Metz", 49.11, 6.18, isStop = true)
        val lp = GeoCandidate("Tivoli", "Lippstadt", 51.6770, 8.3500, isStop = true)
        val result = GeoRanking.rank(listOf(metz, lp), "Tivoli", 51.6735, 8.3446)
        assertEquals(listOf(lp), result)
    }

    @Test
    fun dropsFarGenericButKeepsCities() {
        val lat = 51.6735; val lon = 8.3446 // Lippstadt
        val farStop = GeoCandidate("Friedhof", "Kreis Unna, Werne", 51.66, 7.63, isStop = true)
        assertEquals(emptyList<GeoCandidate>(), GeoRanking.rank(listOf(farStop), "Friedhof", lat, lon))
        val erwitte = GeoCandidate("Erwitte", "59597 Kreis Soest, Erwitte", 51.61, 8.34)
        assertEquals(listOf(erwitte), GeoRanking.rank(listOf(erwitte), "Erwitte", lat, lon))
    }

    @Test
    fun exactNameKeptBeyondFiveKm() {
        // Ostkreuz -> Berlinickeplatz ca. 9 km
        val stop = GeoCandidate("Berlinickeplatz (Berlin)", "12103 Tempelhof-Schöneberg, Tempelhof", 52.46582, 13.378505, isStop = true)
        assertEquals(listOf(stop), GeoRanking.rank(listOf(stop), "Berlinickeplatz", 52.5030, 13.4690))
    }

    @Test
    fun stationBeatsDistrictOfSameName() {
        val district = GeoCandidate("Friedrichsfelde Ost", "12681 Marzahn", 52.5206, 13.5309)
        val station = GeoCandidate("S Friedrichsfelde Ost (Berlin)", "10315 Lichtenberg", 52.5135, 13.5191, isStop = true)
        for (q in listOf("Friedrichsfelde Ost", "friedrichsfelde-ost", "S Friedrichsfelde Ost")) {
            for ((lat, lon) in listOf(52.525 to 13.505, 52.5225 to 13.53, 52.466 to 13.379)) {
                assertEquals(q, station, GeoRanking.rank(listOf(district, station), q, lat, lon, "Berlin").first())
            }
        }
    }

    @Test
    fun placeOrStreetLeadsToStopOfSameName() {
        fun stop(name: String, lat: Double) = GeoCandidate(name, "", lat, 8.345, isStop = true)
        fun street(name: String) = GeoCandidate(name, "", 51.673, 8.345, isStreet = true)
        val stops = listOf(
            stop("Lippstadt, Erwitter Str.", 51.675), stop("U Hermannplatz (Berlin)", 51.674),
            stop("Rixbeck, Kirche", 51.695), stop("Lippstadt, Rathausstraße", 51.673)
        )
        assertEquals(stops[0], GeoRanking.sameNameStop(street("Erwitter Straße"), stops))
        assertEquals(stops[1], GeoRanking.sameNameStop(street("Hermannplatz"), stops))
        val detail = listOf(stop("Paderborn (Maspernplatz west)", 51.673))
        assertEquals(null, GeoRanking.sameNameStop(GeoCandidate("Paderborn", "", 51.673, 8.345), detail))
        assertEquals(null, GeoRanking.sameNameStop(GeoCandidate("Kirche", "", 51.673, 8.345), stops))
        assertEquals(null, GeoRanking.sameNameStop(GeoCandidate("Rathaus", "", 51.673, 8.345), stops))
    }

    @Test
    fun townBeatsCompanyWithTownInName() {
        val town = GeoCandidate("Potsdam", "14467 Potsdam, Historische Innenstadt", 52.401, 13.059, isTown = true)
        val company = GeoCandidate("Grimm's Berlin-Potsdam", "14513 Potsdam-Mittelmark, Teltow", 52.396, 13.268)
        val usa = GeoCandidate("Potsdam", "Town of Potsdam, Village of Potsdam", 44.669, -74.986, isStop = true)
        for ((lat, lon) in listOf(52.525 to 13.505, 52.466 to 13.379, 51.6736 to 8.3447)) {
            assertEquals(town, GeoRanking.rank(listOf(usa, company, town), "Potsdam", lat, lon).first())
        }
    }

    @Test
    fun bestKnownTownWins() {
        // Berlins Bezirkslabel enthält "Berlin" nicht.
        val berlin = GeoCandidate("Berlin", "10117 Mitte", 52.517, 13.395, isTown = true)
        val usa = GeoCandidate("Berlin", "Coös County, Berlin", 44.47, -71.18, isTown = true)
        assertEquals(berlin, GeoRanking.rank(listOf(berlin, usa), "Berlin", 51.6736, 8.3447).first())
    }

    @Test
    fun localStreetBeatsFarTown() {
        val farTown = GeoCandidate("Berg", "82335 Berg", 47.97, 11.35, isTown = true)
        val street = GeoCandidate("Am Berg", "59555 Lippstadt", 51.675, 8.345, isStreet = true)
        assertEquals(street, GeoRanking.rank(listOf(farTown, street), "Berg", 51.6736, 8.3447).first())
    }
}
