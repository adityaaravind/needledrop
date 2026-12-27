package io.github.adityaaravind.needledrop.ui

import android.os.SystemClock
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.adityaaravind.needledrop.cats.Cat
import io.github.adityaaravind.needledrop.cats.CatView
import io.github.adityaaravind.needledrop.cats.Eyes
import io.github.adityaaravind.needledrop.cats.Kitten
import io.github.adityaaravind.needledrop.cats.Scene
import io.github.adityaaravind.needledrop.cats.Troupe
import io.github.adityaaravind.needledrop.cats.asleep
import io.github.adityaaravind.needledrop.cats.dance
import io.github.adityaaravind.needledrop.cats.peeking
import io.github.adityaaravind.needledrop.cats.riding
import io.github.adityaaravind.needledrop.cats.staring
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

private const val LEFT = 285f
private const val TOP = 205f
private const val BOTTOM = 575f

/** Springs from 0 to 1 with a little overshoot, and back. */
private class Pop {
    var value = 0f
    private var speed = 0f
    fun step(target: Float, seconds: Float): Float {
        val dt = seconds.coerceAtMost(.033f)
        speed += ((target - value) * 210 - speed * 15) * dt
        value = (value + speed * dt).coerceAtLeast(0f)
        return value
    }
}

/** Three cats that use the song title as their stage, and a kitten that rides on the label. */
class Dancers(private val stage: Stage, private val width: Float) {
    /** Height of the top of the title: the cats stand on it. */
    @Volatile var floor = 540f
    private var ground = 540f
    private var time = 0f
    private var beat = 0f
    private var energy = 0f
    private var stare = 0f
    private var riderEnergy = 0f
    private var idle = 0
    private val pops = Array(3) { Pop() }
    private val riderPop = Pop()
    private val poked = LongArray(3) { -10_000L }

    fun x(cat: Int) = width - 322 + cat * 126

    fun poke(at: Float) {
        val cat = (0..2).minBy { abs(x(it) - at) }
        if (SystemClock.uptimeMillis() - poked[cat] > 900) poked[cat] = SystemClock.uptimeMillis()
    }

    /** Called on the cats' own thread. */
    fun direct(seconds: Float): Scene? {
        time += seconds
        fun ease(now: Float, goal: Float, slowness: Float) = now + (goal - now) * (1 - exp(-seconds / slowness))
        val held = stage.held
        // One turn of the record is three beats: 33⅓ turns a minute make 100. The dance slows down with the platter.
        beat += seconds * stage.speed / 120
        energy = ease(energy, if (stage.speed > 40 && held == null) 1f else 0f, .32f)
        riderEnergy = ease(riderEnergy, (stage.speed / 200).coerceIn(0f, 1f), .3f)
        stare = ease(stare, if (held != null) 1f else 0f, .09f)
        ground = ease(ground, floor, .12f)

        val show = !stage.changing
        val before = pops.sumOf { it.value.toDouble() }
        pops.forEachIndexed { i, pop -> if (show || i == 0 || pops[i - 1].value < .7f) pop.step(if (show && (i == 0 || pops[i - 1].value > .55f)) 1f else 0f, seconds) }
        val seated = stage.disc != null && stage.record.value == 0f && show
        riderPop.step(if (seated) 1f else 0f, seconds)
        val moving = energy > .01f || stare > .01f || stage.speed > 0 || abs(pops.sumOf { it.value.toDouble() } - before) > .0005 ||
            poked.any { SystemClock.uptimeMillis() - it < 900 }
        // Sleeping cats only breathe: a third of the frames is plenty and keeps the tablet cool.
        if (!moving && idle++ % 3 != 0) return null

        val size = ((ground - 268) / 1.16f).coerceIn(96f, 172f)
        val song = stage.playback?.track?.uri?.hashCode()?.let(::abs)?.rem(97) ?: 0
        val needle = Arm.point(stage.armRadius)
        val cats = (0..2).map { i ->
            val since = ((SystemClock.uptimeMillis() - poked[i]) / 780f).coerceIn(0f, 1f)
            val flip = if (since < 1) since * since * (3 - 2 * since) * 360 else 0f
            val pose = asleep(time, i).mix(dance(beat, i, song), energy).mix(staring(needle.x - x(i), needle.y - ground + size * .7f), stare)
            Cat(
                Troupe[i], x(i), ground + 5 - sin(since * PI.toFloat()) * size * .42f, size, pose,
                when { stare > .5f -> Eyes.Open; energy < .4f && since == 1f -> Eyes.Asleep; (beat / 8).toInt() % 3 == i -> Eyes.Open; else -> Eyes.Happy },
                time + i * 1.7f, pops[i].value, flip,
            )
        }
        val spin = stage.spin
        val turn = spin * PI.toFloat() / 180
        val rider = Cat(
            Kitten, SPINDLE.x - sin(turn) * 58, SPINDLE.y + cos(turn) * 58, 104f, riding(beat, riderEnergy),
            if (riderEnergy > .3f) Eyes.Open else Eyes.Asleep, time, riderPop.value, above = spin,
        )
        return Scene(cats + rider, LEFT, TOP, stage.look.plinth.toArgb(), stage.look.paper.toArgb())
    }
}

@Composable
fun CatStage(dancers: Dancers, unit: Float, width: Float) {
    Box(Modifier.offset(LEFT.dp, TOP.dp).width((width - LEFT).dp).height((BOTTOM - TOP).dp)) {
        AndroidView({ CatView(it, unit, dancers::direct) }, Modifier.matchParentSize())
    }
    Box(
        Modifier.offset((width - 380).dp, 290.dp).width(380.dp).height(240.dp)
            .pointerInput(dancers) { detectTapGestures { dancers.poke(width - 380 + it.x / unit) } },
    )
}

/** The cat behind the crate. It watches the sleeves go by and ducks a little when they move. */
@Composable
fun CrateCat(top: () -> Float, look: Look, unit: Float, width: Float, modifier: Modifier) {
    val currentTop by rememberUpdatedState(top) // the view below keeps its first lambda for life
    val currentLook by rememberUpdatedState(look)
    val state = remember {
        object {
            var time = 0f
            var edge = 300f
            var busy = 0f
            val pop = Pop()
        }
    }
    AndroidView(
        { context ->
            CatView(context, unit) { seconds ->
                with(state) {
                    time += seconds
                    val goal = currentTop()
                    busy += ((abs(goal - edge) / 14).coerceAtMost(1f) - busy) * (1 - exp(-seconds / .16f))
                    edge += (goal - edge) * (1 - exp(-seconds / .1f))
                    pop.step(1f, seconds)
                    val cat = Cat(Troupe[0], width * .56f, edge + 88 + busy * 16 + (1 - pop.value) * 150, 178f, peeking(time, busy), Eyes.Open, time)
                    Scene(listOf(cat), 0f, 0f, currentLook.paper.toArgb(), currentLook.plinth.toArgb())
                }
            }
        },
        modifier,
    )
}
