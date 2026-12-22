package de.lippstadt.bus

import de.lippstadt.bus.data.RouteLegInfo
import de.lippstadt.bus.data.directionName
import de.lippstadt.bus.data.distanceMeters
import de.lippstadt.bus.data.firstStepText
import de.lippstadt.bus.data.firstWalkBearing
import de.lippstadt.bus.data.routeView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteViewTest {
    private fun walk(vararg points: Pair<Double, Double>) = RouteLegInfo(
        isWalk = true, isTransfer = false, lineName = "Fußweg", direction = "",
        fromStop = "Aktueller Standort", toStop = "S Tempelhof",
        fromLat = null, fromLon = null, toLat = null, toLon = null,
        startTime = "08:00", endTime = "08:04", delayMinutes = 0, durationMinutes = 4, distanceMeters = 320,
        points = points.toList()
    )

    // 5 m Haken nach Norden, 340 m nach Osten, dann 1,1 km nach Süden
    private val route = listOf(walk(52.0 to 13.0, 52.00005 to 13.0, 52.00005 to 13.005, 51.99 to 13.005))

    @Test
    fun bearingIgnoresHookAtStart() {
        assertEquals(90f, firstWalkBearing(route, null, null)!!, 2f)
        assertEquals(90f, firstWalkBearing(route, 52.0, 13.0)!!, 2f)
    }

    @Test
    fun bearingFollowsUserAlongTheWay() {
        // Mitten auf dem langen Stück nach Osten: weiter voraus, nicht zurück zum Start
        assertEquals(90f, firstWalkBearing(route, 52.00005, 13.002)!!, 2f)
        // Hinter der Ecke geht es nach Süden
        assertEquals(180f, firstWalkBearing(route, 51.999, 13.005)!!, 2f)
    }

    @Test
    fun noWalkBearingWhenBoardingRightAway() {
        assertNull(firstWalkBearing(listOf(route[0].copy(isWalk = false)), 52.0, 13.0))
        assertNull(firstWalkBearing(emptyList(), 52.0, 13.0))
    }

    @Test
    fun directionNames() {
        assertEquals("Osten", directionName(90f))
        assertEquals("Südwesten", directionName(225f))
        // 350° rundet auf Norden, nicht über das Listenende hinaus
        assertEquals("Norden", directionName(350f))
    }

    @Test
    fun firstStepNamesDirectionAndStop() {
        assertEquals("Zuerst Richtung Süden gehen: 320 m bis S Tempelhof", firstStepText(route, 180f))
        val train = route[0].copy(isWalk = false, lineName = "S41", direction = "Ringbahn")
        assertEquals("Hier einsteigen: S41 → Ringbahn", firstStepText(listOf(train), null))
        assertNull(firstStepText(emptyList(), null))
    }

    @Test
    fun routeFitsAtAnyRotation() {
        val path = route[0].path
        val v = routeView(path, 200)!!
        assertTrue(path.all { distanceMeters(v.lat, v.lon, it.first, it.second) <= 100 * v.metersPerPixel + 0.01 })
        assertNull(routeView(emptyList(), 200))
    }
}
