package io.github.adityaaravind.needledrop.cats

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Joint angles in degrees, lengths in cat units (a cat is 2 tall). */
class Pose(
    val hop: Float = 0f,
    val squash: Float = 1f,
    val yaw: Float = 0f,
    val lean: Float = 0f,
    val shift: Float = 0f,
    val headYaw: Float = 0f,
    val headPitch: Float = 0f,
    val headRoll: Float = 0f,
    val armL: Float = 0f,
    val armR: Float = 0f,
    val outL: Float = 14f,
    val outR: Float = 14f,
    val legL: Float = 0f,
    val legR: Float = 0f,
    val spread: Float = 4f,
    val sit: Float = 0f,
) {
    fun mix(o: Pose, t: Float): Pose {
        if (t <= 0f) return this
        if (t >= 1f) return o
        fun m(a: Float, b: Float) = a + (b - a) * t
        return Pose(
            m(hop, o.hop), m(squash, o.squash), m(yaw, o.yaw), m(lean, o.lean), m(shift, o.shift), m(headYaw, o.headYaw),
            m(headPitch, o.headPitch), m(headRoll, o.headRoll), m(armL, o.armL), m(armR, o.armR), m(outL, o.outL), m(outR, o.outR),
            m(legL, o.legL), m(legR, o.legR), m(spread, o.spread), m(sit, o.sit),
        )
    }
}

enum class Eyes { Open, Happy, Asleep }

/** [pattern]: 0 plain, 1 tabby stripes, 2 white chest, muzzle and paws, 3 patches. */
class Coat(val base: Int, val second: Int, val pattern: Int, val extra: Extra)
enum class Extra { Phones, Shades, Bow, None }

val Troupe = listOf(
    Coat(0xFF26232B.toInt(), 0xFFF7F1E8.toInt(), 2, Extra.Phones),
    Coat(0xFFEE9A45.toInt(), 0xFFC9661F.toInt(), 1, Extra.Shades),
    Coat(0xFFFBF3E6.toInt(), 0xFF8C5A3C.toInt(), 3, Extra.Bow),
)
val Kitten = Coat(0xFFB4B9C4.toInt(), 0xFF7D8494.toInt(), 1, Extra.None)

/** One cat on screen. [x] and [y] say where its feet are, in design units. */
class Cat(
    val coat: Coat,
    val x: Float,
    val y: Float,
    val size: Float,
    val pose: Pose,
    val eyes: Eyes,
    val time: Float,
    val pop: Float = 1f,
    val flip: Float = 0f,
    /** Seen from straight above, turned by this many degrees. Null means seen from the front. */
    val above: Float? = null,
)

private const val TAU = (2 * PI).toFloat()
private fun wave(beats: Float) = sin(beats * TAU)

/** 0 on the beat, 1 between beats: the shape of a bounce. */
private fun bounce(beat: Float) = abs(sin(beat * PI.toFloat()))
private fun smooth(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

private val moves: List<(Float) -> Pose> = listOf(
    { b -> // paw pump
        val up = bounce(b)
        val side = wave(b / 2)
        Pose(hop = up * .16f, squash = .9f + up * .14f, headRoll = side * 10, headPitch = -6f + up * 10, armL = 95 + side * 70, armR = 95 - side * 70, outL = 20f, outR = 20f, legL = up * 10, legR = up * 10)
    },
    { b -> // sway with both paws in the air
        val s = wave(b / 2)
        Pose(squash = .95f + bounce(b) * .07f, lean = s * 13, shift = s * .1f, headRoll = -s * 16, outL = 138 - s * 24, outR = 138 + s * 24, spread = 9f)
    },
    { b -> // twirl: one full turn in four beats, then face the front again
        val turn = smooth((b % 4) / 2.6f)
        Pose(hop = bounce(b) * .1f, squash = .94f + bounce(b) * .1f, yaw = turn * 360, armL = 60f, armR = 60f, outL = 70f, outR = 70f, headPitch = -8f)
    },
    { b -> // kick line
        val left = b % 2 < 1
        val k = sin((b % 1) * PI.toFloat()) * 78
        Pose(hop = bounce(b) * .1f, squash = .95f + bounce(b) * .08f, legL = if (left) k else 0f, legR = if (left) 0f else k, outL = 66f, outR = 66f, armL = 20f, armR = 20f, headRoll = if (left) -8f else 8f, lean = if (left) 5f else -5f)
    },
    { b -> // the robot-ish groove: hips one way, head the other
        val s = wave(b / 2)
        Pose(squash = .93f + bounce(b) * .09f, yaw = s * 28, headYaw = -s * 40, shift = -s * .07f, armL = 80 + s * 35, armR = 80 - s * 35, outL = 30f, outR = 30f, headPitch = bounce(b) * 9)
    },
    { b -> // head bang
        val nod = bounce(b)
        Pose(squash = .9f + nod * .1f, headPitch = 26 - nod * 38, lean = wave(b / 4) * 5, armL = 70 + nod * 20, armR = 70 + nod * 20, outL = 34f, outR = 34f, spread = 10f)
    },
)

/** Eight beats per move. Every other phrase all cats do the same thing, one after another like a wave. */
fun dance(beat: Float, cat: Int, song: Int): Pose {
    val together = (beat / 8).toInt() % 2 == 1
    val own = beat - if (together) cat * .25f else 0f
    fun move(phrase: Int): (Float) -> Pose {
        val who = if (phrase % 2 == 1) 0 else cat * 2
        return moves[Math.floorMod(phrase * 7 + who + song, moves.size)]
    }
    val phrase = (own.coerceAtLeast(0f) / 8).toInt()
    val inside = own.coerceAtLeast(0f) - phrase * 8
    return move(phrase)(inside).mix(move(phrase + 1)(inside - 8), smooth((inside - 7.4f) / .6f))
}

fun asleep(time: Float, cat: Int): Pose {
    val breath = sin(time * 1.7f + cat * 1.3f)
    val side = if (cat % 2 == 0) 1 else -1
    return Pose(squash = .97f + breath * .022f, headPitch = 20 + breath * 2, headRoll = side * 15f, lean = side * -2f, armL = 26f, armR = 26f, outL = 6f, outR = 6f, legL = 82f, legR = 82f, spread = 16f, sit = 1f)
}

/** Every cat drops what it is doing and stares at the needle. */
fun staring(dx: Float, dy: Float): Pose =
    Pose(squash = 1.03f, headYaw = (dx * .12f).coerceIn(-62f, 62f), headPitch = (dy * .1f).coerceIn(-26f, 30f), armL = 34f, armR = 34f, outL = 8f, outR = 8f)

/** Sits on the label and looks up at whoever looks down. */
fun riding(beat: Float, awake: Float): Pose {
    val s = wave(beat / 2) * awake
    return Pose(headPitch = -76f + (1 - awake) * 12, headRoll = s * 11, headYaw = s * 6, squash = 1f, armL = 60 + wave(beat) * 26 * awake, armR = 60 - wave(beat) * 26 * awake, outL = 46f, outR = 46f, legL = 78f, legR = 78f, spread = 34f, sit = 1f)
}

/** Peeks over the sleeves in the crate, paws on the edge. */
fun peeking(time: Float, down: Float): Pose =
    Pose(headPitch = 6 + down * 26, headRoll = sin(time * 1.1f) * 7, headYaw = sin(time * .63f) * 16 * (1 - down), armL = 128f, armR = 128f, outL = 22f, outR = 22f, squash = 1 + sin(time * 2) * .008f)

/** Points along the tail, from its root, as x, y, z. */
fun tail(cat: Cat, points: Int): FloatArray {
    val out = FloatArray(points * 3)
    var x = 0f; var y = .3f - cat.pose.sit * .02f; var z = -.26f
    var up = if (cat.above != null) -.2f else -.15f
    for (i in 0 until points) {
        out[i * 3] = x; out[i * 3 + 1] = y; out[i * 3 + 2] = z
        val t = i / (points - 1f)
        val lively = 1 - cat.pose.sit * .75f
        val swing = sin(cat.time * (2.2f + 3 * lively) - t * 2.6f) * (.25f + .75f * t) * (.35f + .75f * lively) + if (cat.above != null) 1.1f * t else .35f
        up += if (cat.above != null) 0f else .2f * (1 - t) + .02f
        val step = .098f
        x += sin(swing) * step * (.55f + t * .5f)
        y += sin(up) * step
        z -= cos(up) * step * cos(swing)
    }
    return out
}
