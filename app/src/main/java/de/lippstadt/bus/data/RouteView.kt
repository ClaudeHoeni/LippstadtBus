package de.lippstadt.bus.data

import kotlin.math.cos
import kotlin.math.sin

/** Kartenausschnitt für einen Weg: Mitte, Drehung und Maßstab. */
data class RouteView(val lat: Double, val lon: Double, val bearing: Float, val metersPerPixel: Double)

private const val METERS_PER_DEGREE = 111_195.0

/**
 * Richtung, in die man zuerst gehen muss. Gemessen wird erst nach 50 m, weil der Weg oft mit einem
 * winzigen Haken aus dem Haus beginnt.
 */
private fun firstBearing(path: List<Pair<Double, Double>>): Float? {
    val (lat0, lon0) = path.firstOrNull() ?: return null
    val ahead = path.firstOrNull { distanceMeters(lat0, lon0, it.first, it.second) >= 50.0 } ?: path.last()
    return bearingDegrees(lat0, lon0, ahead.first, ahead.second)
}

private val DIRECTIONS =
    listOf("Norden", "Nordosten", "Osten", "Südosten", "Süden", "Südwesten", "Westen", "Nordwesten")

/** Schriftzug zur Karte: wohin man zuerst gehen (oder womit man zuerst fahren) muss. */
fun firstStepText(legs: List<RouteLegInfo>): String? {
    val first = legs.firstOrNull() ?: return null
    if (!first.isWalk) return "Hier einsteigen: ${first.lineName} → ${first.direction}"
    val direction = firstBearing(first.path)?.let { "Richtung ${DIRECTIONS[Math.round(it / 45f) % 8]} " }.orEmpty()
    return "Zuerst ${direction}gehen: ${formatDistance(first.distanceMeters)} bis ${first.toStop}"
}

/**
 * Ausschnitt, in dem [path] ganz auf [widthPx] × [heightPx] passt und die Richtung oben liegt,
 * in die man zuerst gehen muss.
 */
fun headingUpView(path: List<Pair<Double, Double>>, widthPx: Int, heightPx: Int): RouteView? {
    val (lat0, lon0) = path.firstOrNull() ?: return null
    val bearing = firstBearing(path) ?: return null

    // Punkte in Metern um den Start, so gedreht, dass "bearing" nach oben (+y) zeigt
    val rad = Math.toRadians(bearing.toDouble())
    val lonScale = METERS_PER_DEGREE * cos(Math.toRadians(lat0))
    val rotated = path.map { (lat, lon) ->
        val e = (lon - lon0) * lonScale
        val n = (lat - lat0) * METERS_PER_DEGREE
        (e * cos(rad) - n * sin(rad)) to (e * sin(rad) + n * cos(rad))
    }
    val minX = rotated.minOf { it.first }
    val maxX = rotated.maxOf { it.first }
    val minY = rotated.minOf { it.second }
    val maxY = rotated.maxOf { it.second }
    val cx = (minX + maxX) / 2
    val cy = (minY + maxY) / 2
    return RouteView(
        lat = lat0 + (cy * cos(rad) - cx * sin(rad)) / METERS_PER_DEGREE,
        lon = lon0 + (cx * cos(rad) + cy * sin(rad)) / lonScale,
        bearing = bearing,
        metersPerPixel = maxOf((maxX - minX) / maxOf(1, widthPx), (maxY - minY) / maxOf(1, heightPx))
    )
}
