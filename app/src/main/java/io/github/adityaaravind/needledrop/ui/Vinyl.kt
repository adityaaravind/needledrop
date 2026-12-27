package io.github.adityaaravind.needledrop.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.github.adityaaravind.needledrop.Album
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Everything needed to draw one record without doing any work per frame. */
class Disc(val album: Album, val cover: Bitmap?, val look: Look, val grooves: Grooves, val wax: Bitmap, val label: Bitmap)

/** Slow (tens of milliseconds): call off the main thread. [unit] is the number of pixels in one design unit. */
fun press(context: Context, album: Album, cover: Bitmap?, unit: Float): Disc {
    val look = cover?.let(::lookFrom) ?: HouseLook
    val grooves = Grooves(album.tracks.map { it.durationMs })
    return Disc(album, cover, look, grooves, wax(grooves, album.uri.hashCode(), look.plinth, unit), label(context, album, look, unit))
}

/**
 * Lights the vinyl pixel by pixel. Grooves are circles, so they reflect a lamp as a bow tie through the
 * spindle that stays put while the record turns. That is why this bitmap never has to rotate.
 */
private fun wax(grooves: Grooves, seed: Int, glow: Color, unit: Float): Bitmap {
    val size = (RECORD * 2 * unit).roundToInt()
    val half = size / 2f
    val random = Random(seed)

    // One value per ring: how rough the wax is there. Loud and quiet passages drift, single grooves flicker.
    val rings = half.toInt() + 2
    val body = FloatArray(rings)
    val gloss = FloatArray(rings)
    var loudness = .5f
    for (i in 0 until rings) {
        val r = i / half
        loudness = (loudness + (random.nextFloat() - .5f) * .16f).coerceIn(.15f, 1f)
        val flicker = random.nextFloat()
        when {
            r > .992f -> { body[i] = .16f; gloss[i] = .9f } // rounded lip
            r > GROOVE_START || r < GROOVE_END -> { body[i] = .035f; gloss[i] = .62f + .05f * flicker } // smooth lead-in and dead wax
            else -> { body[i] = .04f + .035f * loudness * flicker; gloss[i] = .28f + .5f * loudness * (.45f + .55f * flicker) }
        }
        val gap = grooves.gaps.minOfOrNull { kotlin.math.abs(it - r) * RECORD } ?: 9f
        if (gap < 1.7f) { body[i] = if (gap < .8f) .13f else .01f; gloss[i] = if (gap < .8f) 1f else .3f }
    }
    val runOut = (GROOVE_END + LABEL_EDGE) / 2

    // Red, green and blue catch the lamp at slightly different angles, which gives the faint rainbow of real wax.
    fun lamp(degrees: Float) = (degrees * PI / 180).toFloat().let { cos(it) to sin(it) }
    val (rx, ry) = lamp(-50f); val (gx, gy) = lamp(-47.5f); val (bx, by) = lamp(-45f)
    val (fx, fy) = lamp(28f)

    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        val dy = (y + .5f - half) / half
        for (x in 0 until size) {
            val dx = (x + .5f - half) / half
            val rr = dx * dx + dy * dy
            if (rr > 1f) continue
            val r = sqrt(rr)
            val ring = (r * half).toInt()
            val g = gloss[ring]
            val inv = 1 / (r + 1e-4f)

            fun streak(lx: Float, ly: Float): Float {
                val c = (dx * lx + dy * ly) * inv
                val c4 = c * c * c * c
                val c16 = c4 * c4 * c4 * c4
                return c4 * .07f + c16 * .17f + c16 * c16 * c16 * .34f
            }
            val fill = streak(fx, fy) * .34f * g
            val spiral = if (r < GROOVE_END && kotlin.math.abs(r - runOut) < .0022f) .05f else 0f
            val base = body[ring] + spiral + (random.nextFloat() - .5f) * .008f
            val red = base + streak(rx, ry) * g + fill * glow.red
            val green = base + streak(gx, gy) * g + fill * glow.green
            val blue = base + streak(bx, by) * g + fill * glow.blue + .004f
            val alpha = ((1 - r) * half).coerceIn(0f, 1f)
            pixels[y * size + x] =
                ((alpha * 255).toInt() shl 24) or (byte(red) shl 16) or (byte(green) shl 8) or byte(blue)
        }
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

private fun byte(v: Float) = (v * 255).toInt().coerceIn(0, 255)

/** The paper label: real album facts, set the way pressing plants did. */
private fun label(context: Context, album: Album, look: Look, unit: Float): Bitmap {
    val radius = RECORD * LABEL_EDGE
    val size = (radius * 2 * unit).roundToInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(unit, unit)
    canvas.translate(radius, radius)

    val ink = look.paperInk
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    fill.color = look.paper.toArgb()
    canvas.drawCircle(0f, 0f, radius - .5f, fill)

    // Lower half in the plinth colour: the seam makes the rotation easy to see from across the room.
    canvas.save()
    canvas.clipPath(Path().apply { addCircle(0f, 0f, radius - .5f, Path.Direction.CW) })
    fill.color = look.plinth.toArgb()
    canvas.drawRect(-radius, 26f, radius, radius, fill)
    canvas.restore()

    fun centred(text: String, y: Float, space: Float, size: Float, weight: Int, color: Color, maxWidth: Float = 150f) {
        val line = Letters.fit(context, text, space, size, 1, weight).single()
        val paint = Letters.paint(context, line.width.coerceAtMost(maxWidth), weight, line.size.coerceAtMost(size), color)
        while (paint.measureText(text) > space && paint.textSize > 5f) paint.textSize *= .95f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(text, 0f, y, paint)
    }
    centred(album.artist, -70f, 128f, 13f, 560, ink, 100f)
    centred(album.title, -34f, 196f, 30f, 780, ink)

    val lower = look.ink
    // The typeface has no ⅓, so it is built from small figures.
    var x = -24f
    for ((text, size, rise) in listOf(Triple("33", 25f, 0f), Triple("1", 12f, 8.5f), Triple("/", 17f, 1.5f), Triple("3", 12f, 0f))) {
        val paint = Letters.paint(context, 105f, 760, size, lower)
        canvas.drawText(text, x, 60f - rise, paint)
        x += paint.measureText(text) - if (size > 20f) -1f else 1.2f
    }
    val minutes = (album.tracks.sumOf { it.durationMs } / 60_000f).roundToInt()
    val songs = if (album.tracks.size == 1) "1 song" else "${album.tracks.size} songs"
    centred("$songs, $minutes min", 80f, 150f, 12.5f, 560, lower, 100f)
    if (album.year.isNotEmpty()) centred(album.year, 97f, 60f, 12.5f, 560, lower, 100f)

    // Pressed ring around the hole.
    fill.style = Paint.Style.STROKE
    fill.strokeWidth = 1f
    fill.color = ink.copy(alpha = .22f).toArgb()
    canvas.drawCircle(0f, 0f, 20f, fill)
    return bitmap
}

/** Soft round shadow, drawn once and stretched wherever something floats. */
fun softShadow(size: Int = 256): Bitmap {
    val pixels = IntArray(size * size)
    val half = size / 2f
    for (y in 0 until size) for (x in 0 until size) {
        val d = sqrt((x - half) * (x - half) + (y - half) * (y - half)) / half
        val a = 1 / (1 + exp((d - .84f) * 26f))
        pixels[y * size + x] = (a * 255).toInt().coerceIn(0, 255) shl 24
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

/** The same for square things. */
fun softSquare(size: Int = 256): Bitmap {
    val pixels = IntArray(size * size)
    val half = size / 2f
    val box = half * .72f
    for (y in 0 until size) for (x in 0 until size) {
        val dx = (kotlin.math.abs(x - half) - box).coerceAtLeast(0f)
        val dy = (kotlin.math.abs(y - half) - box).coerceAtLeast(0f)
        val a = (1 - sqrt(dx * dx + dy * dy) / (half - box)).coerceIn(0f, 1f)
        pixels[y * size + x] = (a * a * (3 - 2 * a) * 255).toInt() shl 24
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

/** Fine grain that hides colour banding on cheap tablet screens. */
fun grain(size: Int = 160): Bitmap {
    val random = Random(7)
    return Bitmap.createBitmap(
        IntArray(size * size) { (random.nextInt(0, 15) shl 24) or if (random.nextBoolean()) 0xFFFFFF else 0 },
        size, size, Bitmap.Config.ARGB_8888,
    )
}
