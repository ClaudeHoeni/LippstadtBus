package de.lippstadt.bus.data

import kotlin.math.abs
import kotlin.math.exp

/** Kürzester Weg von [a] nach [b] in Grad (-180..180). */
fun angleDiff(a: Float, b: Float): Float = ((b - a + 540f) % 360f) - 180f

/**
 * Beruhigt die Kompassrichtung. Der Sensor schwankt auch in ruhiger Hand um mehrere Grad, was am Rand der
 * großen Karte viele Pixel sind. Erst glätten, dann erst ab [SLACK_DEG] Abweichung sanft nachziehen.
 */
class CompassFilter {
    private var smooth = 0f
    private var shown: Float? = null
    private var lastNanos = 0L

    fun update(degrees: Float, nanos: Long): Float {
        val prev = shown
        if (prev == null) {
            smooth = degrees
        } else {
            val seconds = (nanos - lastNanos) / 1e9f
            smooth = (smooth + angleDiff(smooth, degrees) * (1 - exp(-seconds / SMOOTH_SECONDS)) + 360f) % 360f
        }
        lastNanos = nanos
        val off = angleDiff(prev ?: smooth, smooth)
        val next = when {
            prev == null -> smooth
            abs(off) <= SLACK_DEG -> prev
            // Nur den Überschuss nachziehen: kein Sprung, sobald die Schwelle erreicht ist
            else -> (prev + off - (if (off > 0) SLACK_DEG else -SLACK_DEG) + 360f) % 360f
        }
        shown = next
        return next
    }

    private companion object {
        const val SMOOTH_SECONDS = 0.4f
        const val SLACK_DEG = 4f
    }
}
