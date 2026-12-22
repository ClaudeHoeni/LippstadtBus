package de.lippstadt.bus

import de.lippstadt.bus.data.headingUpView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteViewTest {
    @Test
    fun firstWalkingDirectionPointsUp() {
        // 5 m Haken nach Norden, dann rund 680 m nach Osten: Osten muss oben liegen
        val path = listOf(52.0 to 13.0, 52.00005 to 13.0, 52.00005 to 13.001, 52.0 to 13.01)
        val v = headingUpView(path, widthPx = 400, heightPx = 200)!!
        assertEquals(90f, v.bearing, 6f)
        assertEquals(52.0, v.lat, 1e-3)
        assertEquals(13.005, v.lon, 1e-4)
        // Die lange Seite des Weges liegt jetzt in der Höhe (200 px)
        assertEquals(685.0 / 200, v.metersPerPixel, 0.05)
    }

    @Test
    fun laterTurnDoesNotChangeHeading() {
        // Erst 110 m nach Süden, danach weit nach Westen
        val v = headingUpView(listOf(52.0 to 13.0, 51.999 to 13.0, 51.999 to 12.9), 400, 200)!!
        assertEquals(180f, v.bearing, 1f)
        assertEquals(12.95, v.lon, 1e-4)
    }

    @Test
    fun emptyPathHasNoView() = assertNull(headingUpView(emptyList(), 400, 200))
}
