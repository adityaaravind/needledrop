package io.github.adityaaravind.needledrop.ui

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

// Every length here is in design units: the screen is always 800 units tall, whatever the tablet.
const val SCREEN = 800f
const val RECORD = 362f
const val PLATTER = 386f
const val ARM_REST = 452f
val SPINDLE = Offset(410f, 400f)
val PIVOT = Offset(925f, 128f)

/** Where an LP keeps things, as a share of its radius (measured from a real 12-inch pressing). */
const val LABEL_EDGE = 0.335f
const val GROOVE_END = 0.42f
const val GROOVE_START = 0.965f

/** Maps an album's playing time onto the record: the needle travels inwards as the album plays. */
class Grooves(private val durations: List<Long>) {
    private val total = durations.sum().coerceAtLeast(1)

    /** Radius, as a share of the record, for a moment in a track. */
    fun radiusAt(track: Int, positionMs: Long): Float {
        val before = durations.take(track).sum()
        val played = (before + positionMs.coerceIn(0, durations[track])).toFloat() / total
        return GROOVE_START - played * (GROOVE_START - GROOVE_END)
    }

    /** The track and moment under a needle at [radius]. Near the start of a band it snaps to the start. */
    fun spotAt(radius: Float): Pair<Int, Long> {
        val played = ((GROOVE_START - radius) / (GROOVE_START - GROOVE_END)).coerceIn(0f, 0.999f)
        var left = (played * total).toLong()
        durations.forEachIndexed { i, length ->
            if (left < length) return i to if (left < length * 0.12f) 0 else left
            left -= length
        }
        return durations.lastIndex to 0
    }

    /** Radii of the silent gaps between tracks. */
    val gaps: List<Float> = (1 until durations.size).map { radiusAt(it, 0) }
}

/** A real tonearm: fixed pivot, fixed length, so the needle can only move along an arc. */
object Arm {
    private val toSpindle = SPINDLE - PIVOT
    private val length = toSpindle.getDistance()
    private val spindleAngle = atan2(toSpindle.y, toSpindle.x)
    val reach = length

    /** Angle of the arm, in radians, that puts the needle [radius] away from the spindle. */
    fun angleFor(radius: Float): Float =
        spindleAngle - acos((1 - radius * radius / (2 * length * length)).coerceIn(-1f, 1f))

    fun radiusFor(angle: Float): Float {
        val turn = (spindleAngle - angle).coerceIn(0f, (PI / 2).toFloat())
        return 2 * length * sin(turn / 2)
    }

    fun angleTo(point: Offset): Float = atan2(point.y - PIVOT.y, point.x - PIVOT.x)

    fun point(radius: Float, along: Float = 1f): Offset {
        val a = angleFor(radius)
        return PIVOT + Offset(cos(a), sin(a)) * (length * along)
    }
}
