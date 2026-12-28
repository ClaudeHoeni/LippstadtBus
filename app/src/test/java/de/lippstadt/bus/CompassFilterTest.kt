package de.lippstadt.bus

import de.lippstadt.bus.data.CompassFilter
import de.lippstadt.bus.data.angleDiff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class CompassFilterTest {

    private val stepNanos = 60_000_000L

    @Test
    fun staysStillWhileSensorIsNoisyAroundNorth() {
        val filter = CompassFilter()
        val random = Random(1)
        filter.update(0f, 0)
        val shown = (1L..1000L).map {
            filter.update((random.nextGaussian().toFloat() * 4f + 360f) % 360f, it * stepNanos)
        }
        assertEquals(setOf(0f), shown.toSet())
    }

    @Test
    fun followsRealTurnWithoutJumps() {
        val filter = CompassFilter()
        var last = filter.update(300f, 0)
        for (i in 1L..60L) {
            // Vierteldrehung über Norden in einer Sekunde, danach still halten
            val next = filter.update((300f + minOf(90f, i * 5.4f)) % 360f, i * stepNanos)
            assertTrue(abs(angleDiff(last, next)) < 6f)
            last = next
        }
        assertTrue(abs(angleDiff(last, 30f)) < 4.5f)
    }
}
