package io.github.adityaaravind.needledrop.cats

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Triangles ready for the GPU: x, y, z, normal x, y, z per vertex. */
class Shape(val vertices: FloatArray, val indices: ShortArray)

private typealias Clay = (Float, Float, Float) -> Float // distance to the surface, negative inside

private fun length(x: Float, y: Float, z: Float) = sqrt(x * x + y * y + z * z)

private fun ball(x: Float, y: Float, z: Float, rx: Float, ry: Float = rx, rz: Float = rx): Float =
    (length(x / rx, y / ry, z / rz) - 1) * min(rx, min(ry, rz))

/** A stick from a to b that is [r1] thick at one end and [r2] at the other. */
private fun stick(x: Float, y: Float, z: Float, ax: Float, ay: Float, bx: Float, by: Float, r1: Float, r2: Float): Float {
    val dx = bx - ax
    val dy = by - ay
    val t = (((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
    return length(x - ax - dx * t, y - ay - dy * t, z) - (r1 + (r2 - r1) * t)
}

/** Joins two pieces of clay with a thumbed-over seam. */
private fun join(a: Float, b: Float, soft: Float): Float {
    val h = max(soft - abs(a - b), 0f) / soft
    return min(a, b) - h * h * soft * .25f
}

private fun ring(x: Float, y: Float, z: Float, radius: Float, thick: Float): Float {
    val q = sqrt(x * x + y * y) - radius
    return sqrt(q * q + z * z) - thick
}

private fun box(x: Float, y: Float, z: Float, hx: Float, hy: Float, hz: Float, round: Float): Float {
    val dx = max(abs(x) - hx + round, 0f)
    val dy = max(abs(y) - hy + round, 0f)
    val dz = max(abs(z) - hz + round, 0f)
    return length(dx, dy, dz) - round
}

/** All parts of a cat, around their own joints. A whole cat is 2 units tall. Takes a moment: call off the main thread. */
object Parts {
    val head = carve(40, 0f, .1f, 0f, .74f) { x, y, z ->
        val m = abs(x)
        var d = ball(x, y, z, .54f, .43f, .43f)
        d = join(d, ball(m - .2f, y + .13f, z - .17f, .25f, .22f, .23f), .1f)
        d = join(d, stick(m, y, z * 1.4f, .31f, .26f, .4f, .57f, .19f, .062f), .07f)
        join(d, ball(x, y + .15f, z - .37f, .17f, .105f, .1f), .06f)
    }
    val body = carve(26, 0f, 0f, 0f, .52f) { x, y, z -> join(ball(x, y + .1f, z, .36f, .35f, .33f), ball(x, y - .2f, z, .25f), .22f) }
    val limb = carve(20, 0f, -.24f, 0f, .36f) { x, y, z -> join(stick(x, y, z, 0f, 0f, 0f, -.34f, .1f, .1f), ball(x, y + .38f, z - .045f, .135f, .115f, .15f), .08f) }
    val bead = carve(14, 0f, 0f, 0f, 1.15f) { x, y, z -> length(x, y, z) - 1 }
    val phones = carve(44, 0f, .1f, 0f, .78f) { x, y, z ->
        val band = max(ring(x, y - .02f, z, .6f, .058f), -(y + .02f))
        min(band, box(abs(x) - .56f, y + .02f, z, .09f, .19f, .18f, .07f))
    }
    val shades = carve(30, 0f, 0f, 0f, .5f) { x, y, z ->
        val lens = box(abs(x) - .2f, y + .012f * abs(x), z - abs(x) * -.12f, .165f, .115f, .05f, .05f)
        min(lens, box(x, y - .05f, z, .34f, .028f, .03f, .02f))
    }
    val bow = carve(24, 0f, 0f, 0f, .32f) { x, y, z ->
        val wing = stick(abs(x), y, z * 1.5f, .02f, 0f, .19f, 0f, .035f, .105f)
        min(wing, ball(x, y, z, .055f))
    }

    /** Turns clay into triangles ("surface nets"): one vertex per grid cell that the surface passes through. */
    private fun carve(cells: Int, cx: Float, cy: Float, cz: Float, half: Float, clay: Clay): Shape {
        val n = cells + 1
        val step = 2 * half / cells
        fun at(i: Int, c: Float) = c - half + i * step
        val field = FloatArray(n * n * n) { clay(at(it % n, cx), at(it / n % n, cy), at(it / n / n, cz)) }
        fun f(x: Int, y: Int, z: Int) = field[x + n * (y + n * z)]

        val index = IntArray(n * n * n) { -1 }
        val vertices = ArrayList<Float>()
        for (z in 0 until cells) for (y in 0 until cells) for (x in 0 until cells) {
            var count = 0
            var sx = 0f; var sy = 0f; var sz = 0f
            for (corner in 0 until 8) for (axis in 0..2) {
                if (corner shr axis and 1 == 1) continue
                val other = corner or (1 shl axis)
                val a = f(x + (corner and 1), y + (corner shr 1 and 1), z + (corner shr 2))
                val b = f(x + (other and 1), y + (other shr 1 and 1), z + (other shr 2))
                if ((a < 0) == (b < 0)) continue
                val t = a / (a - b)
                count++
                sx += (corner and 1) + if (axis == 0) t else 0f
                sy += (corner shr 1 and 1) + if (axis == 1) t else 0f
                sz += (corner shr 2) + if (axis == 2) t else 0f
            }
            if (count == 0) continue
            index[x + n * (y + n * z)] = vertices.size / 6
            val px = at(x, cx) + sx / count * step
            val py = at(y, cy) + sy / count * step
            val pz = at(z, cz) + sz / count * step
            val e = step * .35f
            val nx = clay(px + e, py, pz) - clay(px - e, py, pz)
            val ny = clay(px, py + e, pz) - clay(px, py - e, pz)
            val nz = clay(px, py, pz + e) - clay(px, py, pz - e)
            val l = length(nx, ny, nz).coerceAtLeast(1e-6f)
            vertices.addAll(listOf(px, py, pz, nx / l, ny / l, nz / l))
        }

        val triangles = ArrayList<Short>()
        for (z in 1 until cells) for (y in 1 until cells) for (x in 1 until cells) for (axis in 0..2) {
            val here = f(x, y, z)
            val next = f(x + if (axis == 0) 1 else 0, y + if (axis == 1) 1 else 0, z + if (axis == 2) 1 else 0)
            if ((here < 0) == (next < 0)) continue
            fun cell(u: Int, v: Int) = when (axis) {
                0 -> index[x + n * (y - u + n * (z - v))]
                1 -> index[x - v + n * (y + n * (z - u))]
                else -> index[x - u + n * (y - v + n * z)]
            }
            val quad = listOf(cell(0, 0), cell(1, 0), cell(1, 1), cell(0, 1)).let { if (here < 0) it.reversed() else it }
            for (i in listOf(0, 1, 2, 0, 2, 3)) triangles += quad[i].toShort()
        }
        return Shape(vertices.toFloatArray(), triangles.toShortArray())
    }
}
