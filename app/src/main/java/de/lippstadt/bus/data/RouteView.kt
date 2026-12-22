package de.lippstadt.bus.data

import kotlin.math.cos
import kotlin.math.hypot

/** Kartenausschnitt für einen Weg: Mitte und Maßstab. */
data class RouteView(val lat: Double, val lon: Double, val metersPerPixel: Double)

private const val METERS_PER_DEGREE = 111_195.0

private val DIRECTIONS =
    listOf("Norden", "Nordosten", "Osten", "Südosten", "Süden", "Südwesten", "Westen", "Nordwesten")

fun directionName(bearing: Float): String = DIRECTIONS[Math.round(bearing / 45f) % 8]

/**
 * Richtung (0° = Norden), in die man jetzt gehen muss: vom Standort, sonst vom Start, zu einem Punkt des
 * ersten Fußwegs rund 50 m voraus. Näher gemessen würde ein kleiner Haken am Start die Richtung verfälschen.
 * null, wenn die Verbindung nicht mit einem Fußweg beginnt. Alle Pfeile der App nutzen diesen einen Wert.
 */
fun firstWalkBearing(legs: List<RouteLegInfo>, userLat: Double?, userLon: Double?): Float? {
    val path = legs.firstOrNull()?.takeIf { it.isWalk }?.path?.takeIf { it.size > 1 } ?: return null
    val lat = if (userLat != null && userLon != null) userLat else path.first().first
    val lon = if (userLat != null && userLon != null) userLon else path.first().second

    // Punkte in Metern um den Standort; das nächstgelegene Wegstück bestimmt, was noch vor einem liegt
    val lonScale = METERS_PER_DEGREE * cos(Math.toRadians(lat))
    val local = path.map { (la, lo) -> (lo - lon) * lonScale to (la - lat) * METERS_PER_DEGREE }
    val nearest = (0 until local.lastIndex).minByOrNull { i ->
        val (ax, ay) = local[i]
        val dx = local[i + 1].first - ax
        val dy = local[i + 1].second - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
        hypot(ax + t * dx, ay + t * dy)
    } ?: return null
    val ahead = (nearest + 1..local.lastIndex).firstOrNull { hypot(local[it].first, local[it].second) >= 50.0 }
        ?: local.lastIndex
    return bearingDegrees(lat, lon, path[ahead].first, path[ahead].second)
}

/** Schriftzug zur Karte: wohin man zuerst gehen (oder womit man zuerst fahren) muss. */
fun firstStepText(legs: List<RouteLegInfo>, walkBearing: Float?): String? {
    val first = legs.firstOrNull() ?: return null
    if (!first.isWalk) return "Hier einsteigen: ${first.lineName} → ${first.direction}"
    val direction = walkBearing?.let { "Richtung ${directionName(it)} " }.orEmpty()
    return "Zuerst ${direction}gehen: ${formatDistance(first.distanceMeters)} bis ${first.toStop}"
}

/** Ausschnitt, in dem [path] bei jeder Drehung der Karte ganz in ein Quadrat mit [sizePx] Kantenlänge passt. */
fun routeView(path: List<Pair<Double, Double>>, sizePx: Int): RouteView? {
    if (path.isEmpty()) return null
    val lat = (path.minOf { it.first } + path.maxOf { it.first }) / 2
    val lon = (path.minOf { it.second } + path.maxOf { it.second }) / 2
    val radius = path.maxOf { distanceMeters(lat, lon, it.first, it.second) }
    return RouteView(lat, lon, 2 * radius / maxOf(1, sizePx))
}
