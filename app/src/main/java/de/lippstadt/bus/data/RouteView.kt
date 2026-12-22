package de.lippstadt.bus.data

import kotlin.math.cos
import kotlin.math.sin

/** Kartenausschnitt für einen Weg: Mitte, Drehung und Maßstab. */
data class RouteView(val lat: Double, val lon: Double, val bearing: Float, val metersPerPixel: Double)

private const val METERS_PER_DEGREE = 111_195.0

/**
 * Ausschnitt, in dem [path] ganz auf [widthPx] × [heightPx] passt und die Richtung oben liegt,
 * in die man zuerst gehen muss. Gemessen wird erst nach [headingMeters], weil der Weg oft mit einem
 * winzigen Haken aus dem Haus beginnt.
 */
fun headingUpView(path: List<Pair<Double, Double>>, widthPx: Int, heightPx: Int, headingMeters: Double = 50.0): RouteView? {
    val (lat0, lon0) = path.firstOrNull() ?: return null
    val ahead = path.firstOrNull { distanceMeters(lat0, lon0, it.first, it.second) >= headingMeters } ?: path.last()
    val bearing = bearingDegrees(lat0, lon0, ahead.first, ahead.second)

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
