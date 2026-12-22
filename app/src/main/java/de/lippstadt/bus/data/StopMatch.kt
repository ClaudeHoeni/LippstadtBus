package de.lippstadt.bus.data

/** Findet Haltestellen und Orte trotz Tipp- und Spracherkennungsfehlern (ohne Netzwerk, testbar). */
object StopMatch {

    private const val MIN_SCORE = 0.78
    /** Nur Treffer, die fast so gut sind wie der beste. */
    private const val TIE = 0.03

    /** true, wenn alle eingegebenen Wörter genau so in einem Treffer stehen – dann ist nichts zu korrigieren. */
    fun isKnown(candidates: List<GeoCandidate>, query: String): Boolean {
        val q = GeoRanking.tokens(query)
        return candidates.any { (GeoRanking.tokens(it.name) + GeoRanking.tokens(it.areaLabel)).containsAll(q) }
    }

    /** Beste Treffer aus [pool], bester zuerst; leer, wenn nichts ähnlich genug klingt. */
    fun best(pool: List<GeoCandidate>, query: String, city: String, lat: Double, lon: Double): List<GeoCandidate> {
        val words = GeoRanking.tokens(query)
        val cityKey = key(city)
        fun isCity(word: String) = cityKey.isNotEmpty() && similarity(key(word), cityKey) >= 0.8
        val withoutCity = words.filterNot(::isCity)
        val cityNamed = withoutCity.size < words.size
        val queries = setOf(words, withoutCity).map { key(it.joinToString(" ")) }.filter { it.length >= 4 }
        if (queries.isEmpty()) return emptyList()

        val scored = pool.map { c ->
            val textScore = queries.maxOf { score(c.name, it) }
            // Bei gleichem Namen gewinnen Haltestelle und Nähe; "Lipstadt Bahnhof" darf nicht "Erwitte, Bahnhof" werden.
            val wrongCity = cityNamed && GeoRanking.tokens("${c.name} ${c.areaLabel}").none(::isCity)
            Triple(
                c, textScore,
                textScore + (if (c.isStop) 0.01 else 0.0) - (if (wrongCity) 0.1 else 0.0) -
                    distanceMeters(lat, lon, c.lat, c.lon) / 250_000
            )
        }.filter { it.second >= MIN_SCORE }.sortedByDescending { it.third }

        val out = mutableListOf<GeoCandidate>()
        for ((c, _, total) in scored) {
            if (total < scored.first().third - TIE) break
            val sameName = out.any {
                key(GeoRanking.nameCore(it.name)) == key(GeoRanking.nameCore(c.name)) &&
                    distanceMeters(it.lat, it.lon, c.lat, c.lon) < 1_000
            }
            if (!sameName) out += c
        }
        return out
    }

    /** Vergleicht mit dem ganzen Namen und mit Teilen davon ("S Südkreuz Bhf" -> "Südkreuz"). */
    private fun score(name: String, query: String): Double {
        val plain = name.replace(Regex("\\(.*?\\)"), "")
        val whole = maxOf(similarity(key(plain), query), similarity(key(GeoRanking.nameCore(name)), query))
        val words = GeoRanking.tokens(plain)
        val part = words.indices.maxOfOrNull { from ->
            (from + 1..words.size).maxOf { to -> similarity(key(words.subList(from, to).joinToString(" ")), query) }
        } ?: 0.0
        return maxOf(whole, part - 0.05)
    }

    private fun similarity(a: String, b: String): Double =
        if (a.isEmpty() || b.isEmpty()) 0.0
        else 1.0 - StreetMatch.levenshtein(a, b).toDouble() / maxOf(a.length, b.length)

    /** Gleich klingende Schreibweisen vereinheitlichen: "Berlinicke-Platz" = "Berlinike Plaz". */
    private fun key(s: String): String = GeoRanking.tokens(s).joinToString("") { StreetMatch.normalize(it) }
        .replace("ck", "k").replace("ph", "f").replace("th", "t").replace("dt", "t").replace("tz", "z")
        .replace("ie", "i").replace("ae", "e").replace('y', 'i').replace('v', 'f')
        .replace(Regex("c(?!h)"), "k")
        .replace(Regex("([aeiou])h"), "$1")
        .replace(Regex("(.)\\1+"), "$1")
}
