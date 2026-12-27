package io.github.adityaaravind.needledrop.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

const val SLEEVE_HOME = 204f
private const val SLEEVE_FULL = 744f // same scale as the record, so the record really fits inside

/** Draws the plinth, platter, record and arm. Drag the arm to play, tap the record to stop and start. */
@Composable
fun Turntable(stage: Stage, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val grain = remember { Paint().apply { shader = BitmapShader(grain(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) } }
    val shadow = remember { softShadow() }
    val square = remember { softSquare() }
    val smooth = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }

    LaunchedEffect(stage) {
        // "Remove animations" in the tablet's accessibility settings also stops the spinning.
        val still = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        var last = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            stage.step(((now - last) / 1e9f).coerceAtMost(.1f), still)
            last = now
        }
    }

    Canvas(
        modifier
            .semantics {
                contentDescription = "Record player"
                onClick("Stop or start the record") { stage.toggle(); true }
            }
            .pointerInput(stage) {
                val unit = size.height / SCREEN
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = down.position / unit
                    if (nearArm(start, stage.armRadius)) {
                        down.consume()
                        val offset = Arm.angleFor(stage.armRadius) - Arm.angleTo(start)
                        fun radius(at: Offset) = Arm.radiusFor(Arm.angleTo(at / unit) + offset)
                            .coerceIn(GROOVE_END * RECORD, ARM_REST)
                        stage.grab(stage.armRadius)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            stage.grab(radius(change.position))
                        }
                        stage.release()
                    } else if ((start - SPINDLE).getDistance() < RECORD) {
                        var tap = true
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if ((change.position / unit - start).getDistance() > 24) tap = false
                            if (!change.pressed) break
                        }
                        if (tap) stage.toggle()
                    }
                }
            },
    ) {
        stage.frame // read here so that a new frame redraws without recomposing
        val unit = size.height / SCREEN
        scale(unit, unit, Offset.Zero) {
            val width = size.width / unit
            plinth(stage, width, grain)
            platter(stage, shadow, smooth)
            val disc = stage.disc
            if (disc != null && stage.record.value in -.999f..0f) record(stage, disc, width, shadow, smooth)
            arm(stage, shadow, smooth)
            // On its way out of the sleeve the record passes above the arm, and the sleeve lies above the record.
            if (disc != null && stage.record.value > 0f) record(stage, disc, width, shadow, smooth)
            if (disc?.cover != null) sleeve(stage, disc.cover, width, square, smooth)
        }
    }
}

private fun nearArm(point: Offset, radius: Float): Boolean {
    val tip = Arm.point(radius)
    val from = Arm.point(radius, .5f)
    val line = tip - from
    val along = (((point - from).x * line.x + (point - from).y * line.y) / line.getDistanceSquared()).coerceIn(0f, 1.12f)
    return (point - (from + line * along)).getDistance() < 58
}

private fun DrawScope.bitmap(image: Bitmap, centre: Offset, width: Float, paint: Paint, turn: Float = 0f, height: Float = width) =
    drawIntoCanvas {
        val c = it.nativeCanvas
        c.save()
        c.rotate(turn, centre.x, centre.y)
        c.drawBitmap(image, null, RectF(centre.x - width / 2, centre.y - height / 2, centre.x + width / 2, centre.y + height / 2), paint)
        c.restore()
    }

private fun DrawScope.shadow(image: Bitmap, centre: Offset, width: Float, strength: Float, paint: Paint) {
    paint.alpha = (strength * 255).toInt()
    bitmap(image, centre, width, paint)
    paint.alpha = 255
}

private fun DrawScope.plinth(stage: Stage, width: Float, grain: Paint) {
    val area = Size(width, SCREEN)
    val t = stage.reveal.value
    if (t < 1f) drawRect(stage.oldLook.plinth, size = area)
    // The new colour spreads from where the sleeve comes in.
    if (t < 1f) drawCircle(stage.look.plinth, t * width * 1.25f, Offset(width, 400f)) else drawRect(stage.look.plinth, size = area)
    // One lamp, up and to the right. Every highlight and shadow on screen agrees with it.
    drawRect(
        Brush.radialGradient(
            0f to Color.White.copy(alpha = .2f), .4f to Color.White.copy(alpha = .05f), .62f to Color.Transparent, 1f to Color.Black.copy(alpha = .26f),
            center = Offset(width * .78f, 40f), radius = 1240f,
        ),
        size = area,
    )
    drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, width, SCREEN, grain) }
}

private fun DrawScope.platter(stage: Stage, shadow: Bitmap, paint: Paint) {
    val look = stage.look
    shadow(shadow, SPINDLE + Offset(-14f, 18f), PLATTER * 2 * 1.19f, .5f, paint)
    drawCircle(Color(0xFF1B1A19), PLATTER, SPINDLE)
    drawCircle(
        Brush.sweepGradient(
            0f to Color(0xFF6E6B67), .1f to Color(0xFF2B2A29), .3f to Color(0xFF4A4846), .42f to Color(0xFF1F1E1D),
            .62f to Color(0xFF3A3836), .86f to Color(0xFFDAD6CF), .9f to Color(0xFF9B9791), 1f to Color(0xFF6E6B67), center = SPINDLE,
        ),
        PLATTER - 1, SPINDLE,
    )
    drawCircle(Color(0xFF161514), RECORD + 4, SPINDLE)

    // Strobe dots, as on a studio turntable. 108 dots at 33⅓ rpm advance by one dot per 60 Hz frame:
    // they drift while the platter speeds up and stand still once the speed is right.
    val middle = (PLATTER + RECORD + 4) / 2
    rotate(stage.spin, SPINDLE) {
        for (i in 0 until 108) {
            val a = (i * 2 * PI / 108).toFloat()
            drawCircle(Color(0xFFF3EFE7), 3.1f, SPINDLE + Offset(cos(a), sin(a)) * middle)
        }
    }

    // Felt slipmat, seen while no record is on.
    if (stage.record.value != 0f) {
        drawCircle(look.plinth.shade(-.62f), RECORD - 3, SPINDLE)
        rotate(stage.spin, SPINDLE) {
            drawPath(slipmat, look.paper)
            drawCircle(look.plinth.shade(-.62f), 350f, SPINDLE, style = Stroke(22f)) // rounds off the blade ends
            drawCircle(look.plinth, 118f, SPINDLE)
            drawCircle(look.plinth.shade(-.62f), 46f, SPINDLE)
        }
        spindle()
    }
}

/** A pinwheel: turning is obvious at a glance, and in which direction. */
private val slipmat = Path().apply {
    val blades = 14
    for (i in 0 until blades) {
        fun at(turn: Float, radius: Float): Offset {
            val a = ((i + turn) * 2 * PI / blades).toFloat()
            return SPINDLE + Offset(cos(a), sin(a)) * radius
        }
        val (a, b, c, d) = listOf(at(0f, 136f), at(1.5f, 353f), at(2f, 353f), at(.5f, 136f))
        val (ab, cd) = at(.35f, 260f) to at(.85f, 260f)
        moveTo(a.x, a.y)
        quadraticBezierTo(ab.x, ab.y, b.x, b.y)
        lineTo(c.x, c.y)
        quadraticBezierTo(cd.x, cd.y, d.x, d.y)
        close()
    }
}

private fun DrawScope.spindle() {
    drawCircle(Color.Black.copy(alpha = .35f), 8f, SPINDLE + Offset(-3f, 4f))
    drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFB9B5AE), Color(0xFF6B6863)), SPINDLE + Offset(2f, -2.5f), 9f), 7f, SPINDLE)
}

private fun DrawScope.record(stage: Stage, disc: Disc, width: Float, shadow: Bitmap, paint: Paint) {
    val at = stage.record.value
    val inSleeve = Offset(width - SLEEVE_FULL * .42f, 400f)
    val centre = if (at >= 0) lerpOffset(SPINDLE, inSleeve, at) else SPINDLE + Offset(at * 860f, -at * 60f)
    val height = if (at == 0f) 0f else sin((kotlin.math.abs(at).coerceAtMost(1f)) * PI.toFloat()).coerceAtLeast(.25f)
    if (at > .96f) return // still hidden by the sleeve
    val size = RECORD * 2 * (1 + .035f * height)

    shadow(shadow, centre + Offset(-4f - 34f * height, 6f + 44f * height), size * (1.17f + .06f * height), .55f - .2f * height, paint)
    // A record is never perfectly flat: the reflection rocks a little with every turn.
    val warp = .7f * sin(stage.spin * PI.toFloat() / 180f)
    bitmap(disc.wax, centre, size, paint, warp)
    bitmap(disc.label, centre, size * LABEL_EDGE, paint, stage.spin)

    if (at == 0f) {
        val playing = stage.playback
        val index = stage.cue?.first ?: playing?.trackIndex
        if (index != null && index < disc.album.tracks.size) {
            // The band being played (or aimed at) is tinted with the label colour.
            val outer = disc.grooves.radiusAt(index, 0) * RECORD
            val inner = disc.grooves.radiusAt(index, Long.MAX_VALUE) * RECORD
            val strength = if (stage.held != null) .34f else .15f
            drawCircle(disc.look.paper.copy(alpha = strength), (outer + inner) / 2, SPINDLE, style = Stroke((outer - inner - 1.5f).coerceAtLeast(1f)))
        }
        spindle()
    }
}

private fun lerpOffset(a: Offset, b: Offset, t: Float) = a + (b - a) * t

private fun DrawScope.sleeve(stage: Stage, cover: Bitmap, width: Float, shadow: Bitmap, paint: Paint) {
    val at = stage.sleeve.value
    if (at == 0f || at >= 3f) return
    val home = Offset(width - 40 - SLEEVE_HOME / 2, 40 + SLEEVE_HOME / 2)
    val open = Offset(width - SLEEVE_FULL * .42f, 400f)
    val centre: Offset
    val side: Float
    when {
        at < 1 -> { centre = lerpOffset(Offset(width + SLEEVE_FULL * .6f, 430f), open, at); side = SLEEVE_FULL }
        at < 2 -> { centre = lerpOffset(open, home, at - 1); side = SLEEVE_FULL + (SLEEVE_HOME - SLEEVE_FULL) * (at - 1) }
        else -> { centre = home + Offset(0f, -(at - 2) * 330f); side = SLEEVE_HOME }
    }
    val drop = side * .02f + 5
    shadow(shadow, centre + Offset(-drop, drop * 1.3f), side * 1.2f + 14, .5f, paint)
    val corner = 8f
    val matrix = Matrix().apply {
        setScale(side / cover.width, side / cover.height)
        postTranslate(centre.x - side / 2, centre.y - side / 2)
    }
    val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
    }
    drawIntoCanvas {
        it.nativeCanvas.drawRoundRect(RectF(centre.x - side / 2, centre.y - side / 2, centre.x + side / 2, centre.y + side / 2), corner, corner, image)
    }
}

private fun DrawScope.arm(stage: Stage, shadow: Bitmap, paint: Paint) {
    val look = stage.look
    val lift = stage.lift
    val degrees = Arm.angleFor(stage.armRadius) * 180 / PI.toFloat()

    // Base: bolted to the plinth, so it takes the plinth's colour.
    shadow(shadow, PIVOT + Offset(-8f, 11f), 168f, .5f, paint)
    drawCircle(Brush.linearGradient(listOf(look.plinth.shade(.3f), look.plinth.shade(-.2f)), PIVOT + Offset(40f, -50f), PIVOT + Offset(-40f, 50f)), 66f, PIVOT)
    drawCircle(look.plinth.shade(-.06f), 61f, PIVOT)
    for (i in 0..18) {
        val a = ((150 + i * 10) * PI / 180).toFloat()
        val d = Offset(cos(a), sin(a))
        drawLine(look.ink.copy(alpha = .7f), PIVOT + d * if (i % 3 == 0) 45f else 50f, PIVOT + d * 56f, 1.8f)
    }

    fun shape(drop: Offset, body: DrawScope.() -> Unit) = translate(drop.x, drop.y) { rotate(degrees, PIVOT) { translate(PIVOT.x, PIVOT.y, body) } }

    // Cradle that holds the arm when it rests.
    rotate(Arm.angleFor(ARM_REST) * 180 / PI.toFloat(), PIVOT) {
        val at = PIVOT + Offset(Arm.reach * .5f, -19f)
        drawRoundRect(Color.Black.copy(alpha = .28f), at + Offset(-5f, -13f), Size(26f, 42f), CornerRadius(8f))
        drawRoundRect(look.plinth.shade(-.5f), at + Offset(-10f, -21f), Size(26f, 42f), CornerRadius(8f))
        drawRoundRect(look.plinth.shade(-.3f), at + Offset(-10f, -21f), Size(26f, 42f), CornerRadius(8f), style = Stroke(1.5f))
    }

    val reach = Arm.reach
    val turn = 21f * PI.toFloat() / 180f // cartridge points along the groove, not along the arm
    val nose = Offset(cos(turn), sin(turn))
    val neck = Offset(reach, 0f) - nose * 66f
    val bend = neck - nose * 130f
    val tube = Path().apply {
        moveTo(-30f, 0f)
        lineTo(20f, 0f)
        cubicTo(reach * .42f, 0f, bend.x, bend.y, neck.x, neck.y)
    }

    // The higher the arm, the further its shadow falls.
    val drop = Offset(-7f - 15f * lift, 9f + 20f * lift)
    shape(drop) {
        for (w in listOf(24f, 18f, 12f)) drawPath(tube, Color.Black.copy(alpha = .1f), style = Stroke(w + lift * 5, cap = StrokeCap.Round))
        rotate(turn * 180 / PI.toFloat(), neck) {
            drawRoundRect(Color.Black.copy(alpha = .26f), neck - Offset(6f, 19f), Size(82f, 38f), CornerRadius(9f))
        }
        drawRoundRect(Color.Black.copy(alpha = .24f), Offset(-104f, -27f), Size(66f, 54f), CornerRadius(12f))
    }

    val steel = Color(0xFFD9D5CD)
    shape(Offset.Zero) {
        // Counterweight.
        drawLine(Color(0xFF8B8781), Offset(-60f, 0f), Offset(0f, 0f), 12f)
        drawRoundRect(
            Brush.verticalGradient(0f to Color(0xFF55524E), .3f to Color(0xFFF1EDE6), .5f to Color(0xFFA6A29B), 1f to Color(0xFF35332F), startY = -26f, endY = 26f),
            Offset(-104f, -26f), Size(58f, 52f), CornerRadius(8f),
        )
        for (i in 0..4) drawLine(Color.Black.copy(alpha = .28f), Offset(-98f + i * 5, -26f), Offset(-98f + i * 5, 26f), 1.4f)
        drawRect(look.paper, Offset(-62f, -26f), Size(6f, 52f))

        // Tube.
        drawPath(tube, Color(0xFF5C5954), style = Stroke(13f, cap = StrokeCap.Round))
        drawPath(tube, steel, style = Stroke(10.5f, cap = StrokeCap.Round))
        translate(-.5f, 1.8f) { drawPath(tube, Color.White.copy(alpha = .85f), style = Stroke(3f, cap = StrokeCap.Round)) }
        drawPath(tube, Color(0xFF6B6863).copy(alpha = .35f), style = Stroke(1.4f))

        // Headshell, in the label colour: it is the part you are meant to touch.
        rotate(turn * 180 / PI.toFloat(), neck) {
            drawRoundRect(Color(0xFF8E8A84), neck - Offset(16f, 9f), Size(26f, 18f), CornerRadius(4f))
            val shell = Path().apply {
                moveTo(neck.x + 2, neck.y - 13)
                lineTo(neck.x + 22, neck.y - 19)
                lineTo(neck.x + 68, neck.y - 19)
                quadraticBezierTo(neck.x + 76, neck.y - 19, neck.x + 76, neck.y - 11)
                lineTo(neck.x + 76, neck.y + 11)
                quadraticBezierTo(neck.x + 76, neck.y + 19, neck.x + 68, neck.y + 19)
                lineTo(neck.x + 22, neck.y + 19)
                lineTo(neck.x + 2, neck.y + 13)
                close()
            }
            drawPath(shell, look.paper)
            drawPath(shell, Brush.verticalGradient(listOf(Color.Black.copy(alpha = .22f), Color.Transparent, Color.White.copy(alpha = .3f)), neck.y - 19, neck.y + 19))
            for (i in 0..2) drawCircle(look.paperInk.copy(alpha = .55f), 2.6f, neck + Offset(28f + i * 13, 0f))
            // Finger lift.
            drawLine(steel, neck + Offset(56f, -18f), neck + Offset(66f, -36f), 5f, StrokeCap.Round)
        }
    }

    // Pivot housing sits above the tube.
    drawCircle(Color.Black.copy(alpha = .3f), 27f, PIVOT + Offset(-3f, 4f))
    drawCircle(Brush.linearGradient(listOf(Color(0xFFF6F3ED), Color(0xFF85817A)), PIVOT + Offset(18f, -20f), PIVOT + Offset(-18f, 20f)), 26f, PIVOT)
    drawCircle(lerp(steel, Color.Black, .25f), 15f, PIVOT)
    drawCircle(Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0xFF9A968F)), PIVOT + Offset(8f, -9f), PIVOT + Offset(-8f, 9f)), 12f, PIVOT)
}
