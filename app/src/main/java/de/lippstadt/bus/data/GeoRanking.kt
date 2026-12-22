package de.lippstadt.bus.data

import java.util.Locale

/** Sortiert Geocoding-Treffer nach Textübereinstimmung UND Nähe (ohne Netzwerk, testbar). */
object GeoRanking {

    private const val REGION_RADIUS_M = 30_000.0
    private const val MAX_LOCAL_M = 5_000.0
    private const val EXACT_MAX_M = 15_000.0

    private val GENERIC_NAMES = setOf(
        "friedhof", "rathaus", "bahnhof", "hauptbahnhof", "kirche", "schule", "markt", "marktplatz", "post",
        "krankenhaus", "kino", "schwimmbad", "freibad", "hallenbad", "stadion", "sportplatz", "park", "zentrum",
        "dorfplatz", "kirchplatz", "schulstraße", "hauptstraße", "bahnhofstraße", "kirchstraße", "gartenstraße",
        "lindenstraße", "dorfstraße", "busbahnhof", "polizei", "feuerwehr", "museum", "bibliothek", "theater"
    )

    fun rank(
        raw: List<GeoCandidate>,
        query: String,
        biasLat: Double,
        biasLon: Double,
        city: String = "",
        /** Suchradius: Standard 5 km, vom Nutzer erweiterbar auf 10 bzw. 15 km. */
        maxLocalMeters: Double = MAX_LOCAL_M
    ): List<GeoCandidate> {
        val maxLocal = maxLocalMeters
        val exactMax = maxOf(EXACT_MAX_M, maxLocalMeters)
        if (raw.isEmpty()) return raw
        val lowerQuery = query.lowercase(Locale.GERMANY).trim().replace(RAIL_PREFIX, "")
        fun dist(c: GeoCandidate) = distanceMeters(biasLat, biasLon, c.lat, c.lon)

        val queryTokens = tokens(lowerQuery)

        fun isExact(c: GeoCandidate): Boolean =
            tokens(c.name) == queryTokens || tokens(plainName(c.name)) == queryTokens

        fun score(c: GeoCandidate): Int {
            // Nur ganze Wörter zählen: "Erwitte" darf nicht "Erwitter Straße" treffen.
            val nameTokens = tokens(c.name)
            val fullTokens = nameTokens + tokens(c.areaLabel)
            val exact = when {
                // Der Bahnhof "S Friedrichsfelde Ost (Berlin)" zählt vor dem gleichnamigen Ortsteil.
                c.isStop && isExact(c) -> 50
                isExact(c) -> 40
                nameTokens.containsAll(queryTokens) -> 25
                else -> 0
            }
            // Entfernung kostet Punkte: 1 Punkt je 3 km, max. 30 – so gewinnt der Treffer vor Ort.
            val distancePenalty = minOf(30, (dist(c) / 3_000).toInt())
            return exact + queryTokens.count { it in nameTokens } * 15 + queryTokens.count { it in fullTokens } * 8 +
                (if (c.isStop) 5 else if (c.isStreet) 2 else 0) - distancePenalty
        }

        val sorted = raw.sortedWith(compareByDescending<GeoCandidate> { score(it) }.thenBy { dist(it) })
        // Gibt es einen passenden Treffer in der Region, fliegen alle weit entfernten raus
        // (vorher: "Tivoli" in Lippstadt -> Metz 323 km). Nur ohne lokalen Treffer gelten Fernziele.
        // Nur Treffer bis 5 km – außer Städte/Orte bzw. Ziele in einer genannten Stadt
        // ("Erwitte", "Paderborn Hbf", "Hamburg"): deren Ortsname steht in der Eingabe.
        fun cityMatch(c: GeoCandidate): Boolean {
            val area = tokens(c.areaLabel)
            return queryTokens.any { it in area }
        }
        // Exakter Name (z. B. "Berlinickeplatz (Berlin)", "Lippstadt, Tivoli") bleibt bis 15 km erhalten –
        // sonst verschwand ein eindeutiges Ziel, sobald man > 5 km entfernt war.
        // Nur eindeutige Namen: Allerweltsnamen ("Friedhof", "Rathaus") gibt es in jedem Ort, und wenn
        // mehrere weit verstreute exakte Treffer existieren, ist der Name ebenfalls nicht eindeutig.
        val exactAll = sorted.filter { tokens(nameCore(it.name)) == queryTokens }
        val exactSpread = exactAll.any { a -> exactAll.any { b -> distanceMeters(a.lat, a.lon, b.lat, b.lon) > 20_000 } }
        val genericQuery = queryTokens.size == 1 && queryTokens.first() in GENERIC_NAMES
        fun exactCore(c: GeoCandidate): Boolean =
            !genericQuery && !exactSpread && tokens(nameCore(c.name)) == queryTokens
        val candidates = sorted.filter {
            dist(it) <= maxLocal || cityMatch(it) || (exactCore(it) && dist(it) <= exactMax)
        }

        val local = candidates.filter { c ->
            dist(c) <= REGION_RADIUS_M && (tokens(c.name) + tokens(c.areaLabel)).containsAll(queryTokens)
        }
        // "Potsdam" meint die Stadt, auch wenn näher eine Firma "Berlin-Potsdam" liegt. Haltestellen und Straßen
        // vor Ort ("Am Berg") sowie gleichnamige Orte in der Region gehen weiter vor.
        fun inNamedPlace(c: GeoCandidate) = tokens(c.areaLabel).containsAll(queryTokens)
        // Reihenfolge der Textsuche: die bekannteste Stadt steht vorn ("Berlin" vor Berlin in New Hampshire).
        val town = raw.firstOrNull { it.isTown && isExact(it) }
        val localWins = local.any {
            isExact(it) || ((it.isStop || it.isStreet) && dist(it) <= maxLocal && !inNamedPlace(it))
        }
        if (town != null && !localWins) return listOf(town) + candidates.filter { it != town && dist(it) > maxLocal }
        if (local.isNotEmpty()) {
            // In der Region zählt Nähe stark: 4 Punkte je km (max. 30), Bonus für die eigene Stadt.
            val cityLower = city.lowercase(Locale.GERMANY)
            fun localScore(c: GeoCandidate): Double {
                val inCity = cityLower.isNotBlank() && cityLower in (tokens(c.name) + tokens(c.areaLabel))
                val exactName = isExact(c)
                // Exakter Name (z. B. Ort "Erwitte") schlägt Teiltreffer ("Erwitte - Verl"); Nähe max. 30 Punkte.
                return score(c) + (if (exactName) 30 else 0) + (if (inCity) 10 else 0) -
                    minOf(30.0, dist(c) / 250.0)
            }
            return local.sortedByDescending { localScore(it) }
        }
        return candidates
    }

    const val SAME_NAME_RADIUS_M = 3_000

    /**
     * Haltestelle, die genauso heißt wie der Ort, Platz oder die Straße [place]. Straßen und "Dorf, Kirche"
     * gibt es in jedem Ort, dort muss die Haltestelle näher liegen.
     */
    fun sameNameStop(place: GeoCandidate, stops: List<GeoCandidate>): GeoCandidate? {
        val key = StreetMatch.normalize(plainName(place.name))
        fun dist(s: GeoCandidate) = distanceMeters(place.lat, place.lon, s.lat, s.lon)
        return stops.filter { s ->
            val fullName = StreetMatch.normalize(plainName(s.name)) == key
            (fullName || StreetMatch.normalize(nameCore(s.name)) == key) &&
                dist(s) <= if (fullName && !place.isStreet) SAME_NAME_RADIUS_M else SAME_NAME_RADIUS_M / 2
        }.minByOrNull { dist(it) }
    }

    private val RAIL_PREFIX = Regex("^(S\\+U|S|U)\\s+", RegexOption.IGNORE_CASE)

    /** "S Südkreuz Bhf (Berlin)" -> "Südkreuz", aber "Paderborn (Maspernplatz west)" bleibt. */
    internal fun plainName(name: String): String =
        name.replace(Regex("\\(\\S*\\)"), "").trim().replace(RAIL_PREFIX, "").replace(Regex("\\s+Bhf$"), "")

    /** "Berlinickeplatz (Berlin)" -> "Berlinickeplatz", "Lippstadt, Tivoli" -> "Tivoli". */
    internal fun nameCore(name: String): String =
        plainName(name).let { if (it.contains(", ")) it.substringAfter(", ") else it }.trim()

    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

    internal fun tokens(s: String): List<String> =
        s.lowercase(Locale.GERMANY).split(NON_WORD).filter { it.isNotBlank() }
}
