package io.github.adityaaravind.needledrop.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import io.github.adityaaravind.needledrop.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// Declared first: every Look reads these while it is being created.
private val Black = Color(0xFF15100D)
private val White = Color(0xFFFFFBF4)

/** The two colours a record brings with it: [plinth] for the turntable, [paper] for its label and the crate. */
data class Look(val plinth: Color, val paper: Color) {
    val ink = inkOn(plinth)
    val paperInk = inkOn(paper)
}

val HouseLook = Look(plinth = Color(0xFFC9462B), paper = Color(0xFFF2C14B))

private fun inkOn(color: Color): Color {
    fun contrast(a: Color, b: Color) =
        (max(a.luminance(), b.luminance()) + .05f) / (min(a.luminance(), b.luminance()) + .05f)
    return if (contrast(color, Black) >= contrast(color, White)) Black else White
}

/** Picks the strongest colour of a cover for the plinth, and the colour that differs most from it for the paper. */
fun lookFrom(cover: Bitmap): Look {
    val swatches = Palette.from(cover).maximumColorCount(20).clearFilters().generate().swatches
    if (swatches.isEmpty()) return HouseLook
    val pixels = swatches.sumOf { it.population }.toFloat()

    fun chroma(hsl: FloatArray) = hsl[1] * (1 - abs(2 * hsl[2] - 1))
    // Prefer a colour that can be used nearly as it is: a pale pink pushed down to mid-tone is no longer that pink.
    fun natural(hsl: FloatArray) = 1 - 1.5f * abs(hsl[2] - hsl[2].coerceIn(.24f, .62f))
    val main = swatches.maxBy { (it.population / pixels).pow(.55f) * (.06f + chroma(it.hsl)) * natural(it.hsl) }.hsl
    val plinth =
        if (chroma(main) < .1f) floatArrayOf(main[0], main[1] * .6f, main[2].coerceIn(.2f, .8f))
        else floatArrayOf(main[0], main[1].coerceIn(.3f, .74f), main[2].coerceIn(.28f, .56f))

    fun distance(hsl: FloatArray): Float {
        val hue = abs(hsl[0] - plinth[0]).let { min(it, 360 - it) } / 180f
        return hue * min(chroma(hsl), chroma(plinth)) * 2.2f + abs(hsl[2] - plinth[2])
    }
    // The label sits on black vinyl, so it always has to be a light or a bright colour.
    // A cover colour that already is one beats a dark colour that would have to be bleached.
    fun suits(hsl: FloatArray) = 1 - 2.6f * abs(hsl[2] - hsl[2].coerceIn(.5f, .9f))
    val other = swatches.maxBy {
        (it.population / pixels).pow(.25f) * (.05f + distance(it.hsl)) * (.35f + chroma(it.hsl)) * suits(it.hsl)
    }.hsl
    val paper = floatArrayOf(other[0], other[1].coerceAtMost(.82f), other[2].coerceIn(.55f, .88f))
    if (abs(paper[2] - plinth[2]) < .14f) paper[2] = if (plinth[2] < .5f) .8f else .9f

    return Look(Color(ColorUtils.HSLToColor(plinth)), Color(ColorUtils.HSLToColor(paper)))
}

fun Color.shade(amount: Float) = if (amount < 0) lerp(this, Color.Black, -amount) else lerp(this, Color.White, amount)

// --- Type: one variable typeface, whose width axis does the work that font sizes usually do. ---

@OptIn(ExperimentalTextApi::class)
private fun family(width: Float, weight: Int) = FontFamily(
    Font(
        R.font.anybody,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.width(width), FontVariation.weight(weight)),
    ),
)

private val Regular = family(92f, 520)
private val Strong = family(100f, 720)
private val Wide = family(140f, 760)

fun body(color: Color, size: TextUnit = 21.sp) = TextStyle(color = color, fontSize = size, fontFamily = Regular, fontWeight = FontWeight(520), lineHeight = size * 1.28f)
fun strong(color: Color, size: TextUnit = 24.sp) = TextStyle(color = color, fontSize = size, fontFamily = Strong, fontWeight = FontWeight(720), lineHeight = size * 1.15f)
fun wide(color: Color, size: TextUnit = 17.sp) = TextStyle(color = color, fontSize = size, fontFamily = Wide, fontWeight = FontWeight(760), lineHeight = size * 1.2f)

/** Typeface instances are slow to create, so widths move in steps of 5 and each one is kept. */
object Letters {
    private val faces = HashMap<Pair<Int, Int>, Typeface>()

    fun paint(context: Context, width: Float, weight: Int, size: Float, color: Color): Paint {
        val step = (width / 5).roundToInt().coerceIn(10, 30) * 5
        val face = synchronized(faces) {
            faces.getOrPut(step to weight) {
                Paint().apply {
                    typeface = context.resources.getFont(R.font.anybody)
                    fontVariationSettings = "'wdth' $step, 'wght' $weight"
                }.typeface
            }
        }
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = face
            textSize = size
            this.color = color.toArgb()
        }
    }

    class Line(val text: String, val width: Float, val size: Float)

    /** Breaks [text] into up to [maxLines] lines and gives each the letter width that makes it fill [space]. */
    fun fit(context: Context, text: String, space: Float, size: Float, maxLines: Int, weight: Int): List<Line> {
        val words = text.trim().split(Regex("\\s+"))
        fun measure(line: String, width: Float) = paint(context, width, weight, size, Black).measureText(line)

        fun widthFor(line: String): Float {
            var last = measure(line, 50f)
            if (last >= space) return 50f
            for (w in 60..150 step 10) {
                val now = measure(line, w.toFloat())
                if (now >= space) return w - 10 + 10 * (space - last) / (now - last)
                last = now
            }
            return 150f
        }

        fun split(count: Int): List<String> {
            if (count == 1) return listOf(words.joinToString(" "))
            val target = text.length.toFloat() / count
            val lines = mutableListOf<String>()
            var line = ""
            words.forEachIndexed { i, word ->
                val longer = if (line.isEmpty()) word else "$line $word"
                val mustBreak = words.size - i <= count - 1 - lines.size
                if (line.isNotEmpty() && lines.size < count - 1 && (mustBreak || abs(longer.length - target) > abs(line.length - target))) {
                    lines += line
                    line = word
                } else line = longer
            }
            return lines + line
        }

        val best = (1..min(maxLines, words.size)).map(::split).minBy { lines ->
            lines.sumOf { line ->
                val overflow = (measure(line, 50f) / space - 1).coerceAtLeast(0f)
                (abs(widthFor(line) - 96) + overflow * 900).toDouble()
            } / lines.size
        }
        return best.map { line ->
            val width = widthFor(line)
            // Too long even at the narrowest letters: shrink. Very short at the widest: grow.
            Line(line, width, (size * space / measure(line, width)).coerceIn(size * .4f, size * 1.35f))
        }
    }
}

/** A song title set like the front of an LP: every line fills the column. It unfolds from narrow to wide when it changes. */
@Composable
fun SleeveTitle(text: String, color: Color, width: Dp, size: Float = 62f, maxLines: Int = 3, instant: Boolean = false, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lines = remember(text, width) { Letters.fit(context, text, width.value, size, maxLines, 740) }
    val unfold = remember(text) { Animatable(if (instant) 1f else 0f) }
    LaunchedEffect(text) { unfold.animateTo(1f, tween(620, easing = FastOutSlowInEasing)) }
    val height = lines.sumOf { (it.size * .96f).toDouble() }.toFloat()

    Canvas(modifier.size(width, height.dp).semantics { contentDescription = text }) {
        val unit = 1.dp.toPx()
        var y = 0f
        drawIntoCanvas { canvas ->
            lines.forEachIndexed { i, line ->
                val t = ((unfold.value * (1 + .18f * lines.lastIndex)) - .18f * i).coerceIn(0f, 1f)
                val paint = Letters.paint(context, 50 + (line.width - 50) * t, 740, line.size * unit, color)
                paint.alpha = (255 * t.coerceAtMost(1f)).roundToInt()
                y += line.size * .96f
                canvas.nativeCanvas.drawText(line.text, 0f, (y - line.size * .2f) * unit, paint)
            }
        }
    }
}

fun clock(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
