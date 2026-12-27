package io.github.adityaaravind.needledrop

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Stands in for Spotify while no Client ID is set: made-up records, no sound, real behaviour. */
class DemoDeck(scope: CoroutineScope) : Deck {
    override val link = MutableStateFlow(Link.Ready)
    override val playback = MutableStateFlow<Playback?>(null)
    override val problem = MutableStateFlow<String?>(null)
    private val queued = ArrayDeque<Track>()

    init {
        scope.launch {
            while (true) {
                delay(250)
                playback.value?.let { if (it.playing && it.positionNow() >= it.track.durationMs) next() }
            }
        }
    }

    override fun start(activity: Activity) = Unit
    override fun stop() = Unit
    override fun signIn(activity: Activity) = Unit
    override fun onSignInReturn(uri: Uri) = Unit

    override suspend fun crate() = records.map { Sleeve(it.uri, it.title, it.artist, it.coverUrl, null) }

    override suspend fun search(query: String, albums: Boolean): List<Sleeve> {
        delay(150)
        fun hit(vararg text: String) = text.any { it.contains(query.trim(), ignoreCase = true) }
        return if (albums) records.filter { hit(it.title, it.artist) }.map { Sleeve(it.uri, it.title, it.artist, it.coverUrl, null) }
        else records.flatMap { a -> a.tracks.filter { hit(it.title, a.artist, a.title) }.map { Sleeve(a.uri, a.title, a.artist, a.coverUrl, it) } }.take(10)
    }

    override suspend fun album(uri: String) = records.first { it.uri == uri }

    override suspend fun cover(url: String): Bitmap? = withContext(Dispatchers.Default) { demoCover(url.toInt()) }

    override fun play(album: Album, trackIndex: Int, positionMs: Long) {
        playback.value = Playback(album, trackIndex, positionMs, playing = true)
    }

    override fun queue(track: Track) { queued += track }
    override fun resume() { playback.value = playback.value?.let { Playback(it.album, it.trackIndex, it.positionNow(), true) } }
    override fun pause() { playback.value = playback.value?.let { Playback(it.album, it.trackIndex, it.positionNow(), false) } }

    override fun next() {
        val now = playback.value ?: return
        val up = queued.removeFirstOrNull()
        val album = if (up == null) now.album else records.first { up in it.tracks }
        play(album, if (up == null) (now.trackIndex + 1) % album.tracks.size else album.tracks.indexOf(up))
    }

    override fun previous() {
        val now = playback.value ?: return
        play(now.album, if (now.positionNow() > 3000) now.trackIndex else (now.trackIndex - 1).coerceAtLeast(0))
    }

    private val records = listOf(
        record(0, "Night Ferry", "Coral Motel", "1978", "Harbour Lights" to 214, "Night Ferry" to 262, "Salt on the Radio" to 187, "Everyone You Know Is Dancing" to 301, "Lower Deck" to 144, "Port Side" to 233, "The Long Way Round" to 348, "Home by Seven" to 205),
        record(1, "Slow Weather", "Paper Satellites", "2019", "Pressure" to 241, "Drizzle" to 172, "Slow Weather" to 326, "A Break in the Clouds" to 268, "Barometer" to 195, "Tuesday" to 224, "Everything Dries Eventually" to 389),
        record(2, "Telephone Garden", "Mirabel & the Lines", "1984", "Hello Hello" to 176, "Party Line" to 203, "Telephone Garden" to 248, "Hold" to 122, "Engaged" to 214, "Long Distance" to 297, "Wrong Number" to 189, "Off the Hook" to 231, "Dial Tone" to 95, "Goodbye Goodbye" to 262),
        record(3, "Low Sun", "Tamarind Trio", "1966", "Low Sun" to 412, "Verandah" to 367, "Half Past Six" to 298, "Mango Wood" to 455, "Low Sun, Again" to 381),
        record(4, "Concrete Holiday", "The Understudies", "2003", "Check In" to 158, "Pool Closed" to 192, "Concrete Holiday" to 217, "Buffet" to 134, "Balcony 14" to 246, "Postcard I Never Sent" to 283, "Lobby Music" to 171, "Late Checkout" to 305, "Taxi" to 149),
        record(5, "Blue Hour Radio", "Lighthouse Club", "1991", "Sign On" to 88, "Blue Hour" to 276, "Requests" to 219, "The Weather Between Stations" to 334, "Static, Lovely Static" to 251, "Sign Off" to 193),
    )

    private fun record(id: Int, title: String, artist: String, year: String, vararg songs: Pair<String, Int>) =
        Album("demo:album:$id", title, artist, year, "$id", songs.mapIndexed { i, (name, seconds) -> Track("demo:track:$id:$i", name, artist, seconds * 1000L) })
}

private fun demoCover(id: Int): Bitmap {
    val size = 640
    val s = size.toFloat()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bitmap)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    fun ink(rgb: Long) = p.apply { color = (0xFF000000 or rgb).toInt(); style = Paint.Style.FILL }
    when (id) {
        0 -> { // moon over a striped sea
            c.drawColor(0xFF12304F.toInt())
            c.drawCircle(s * .64f, s * .36f, s * .22f, ink(0xF4C89A))
            for (i in 0..9) c.drawRect(0f, s * (.56f + i * .046f), s, s * (.56f + i * .046f + .008f + i * .0032f), ink(if (i % 3 == 0) 0xF4C89A else 0xE4572E))
            c.drawPath(Path().apply { moveTo(s * .1f, s * .56f); lineTo(s * .42f, s * .56f); lineTo(s * .37f, s * .5f); lineTo(s * .15f, s * .5f); close() }, ink(0xE4572E))
        }
        1 -> { // soft concentric fronts
            c.drawColor(0xFFDDE3DD.toInt())
            val tones = longArrayOf(0xB9CBC3, 0x8FB0A8, 0x5E9189, 0x2F6B66, 0xF0A58F)
            tones.forEachIndexed { i, t -> c.drawCircle(s * (.2f + i * .05f), s * (.95f - i * .07f), s * (.85f - i * .155f), ink(t)) }
        }
        2 -> { // flower made of dials
            c.drawColor(0xFFF25C8A.toInt())
            for (i in 0 until 10) {
                val a = i * PI / 5
                c.drawCircle(s / 2 + (cos(a) * s * .3f).toFloat(), s / 2 + (sin(a) * s * .3f).toFloat(), s * .105f, ink(if (i % 2 == 0) 0xFFE14D else 0xFFF6E9))
            }
            c.drawCircle(s / 2, s / 2, s * .15f, ink(0x2B2D7C))
        }
        3 -> { // hard-edged sun
            c.drawColor(0xFFE9A13B.toInt())
            c.drawCircle(s / 2, s * .62f, s * .34f, ink(0xC8371F))
            c.drawRect(0f, s * .62f, s, s, ink(0x3A1D16))
            for (i in 0..4) c.drawRect(s * (.18f + i * .14f), s * .08f, s * (.2f + i * .14f), s * .2f, ink(0x3A1D16))
        }
        4 -> { // hotel windows
            c.drawColor(0xFFCFC8BC.toInt())
            for (x in 0..5) for (y in 0..5) {
                val lit = (x * 7 + y * 3) % 11 == 0
                c.drawRect(s * (.08f + x * .145f), s * (.08f + y * .145f), s * (.18f + x * .145f), s * (.19f + y * .145f), ink(if (lit) 0xF2D13D else 0x4C4A48))
            }
        }
        else -> { // signal rings
            c.drawColor(0xFF2A2F8F.toInt())
            for (i in 8 downTo 1) c.drawArc(s * (.5f - i * .1f), s * (.86f - i * .1f), s * (.5f + i * .1f), s * (.86f + i * .1f), 180f, 180f, true, ink(if (i % 2 == 0) 0x2A2F8F else if (i > 4) 0x5B7BEA else 0x9FE0E6))
            c.drawRect(s * .485f, s * .86f, s * .515f, s, ink(0xFF7A59))
            c.drawCircle(s / 2, s * .86f, s * .05f, ink(0xFF7A59))
        }
    }
    return bitmap
}
