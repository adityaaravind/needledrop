package io.github.adityaaravind.needledrop.ui

import android.content.Context
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.adityaaravind.needledrop.Album
import io.github.adityaaravind.needledrop.Deck
import io.github.adityaaravind.needledrop.Playback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp

private const val SPEED = 200f // degrees per second: 33⅓ rpm
private val Glide = CubicBezierEasing(.2f, .8f, .2f, 1f)

/**
 * The moving parts. [step] runs once per frame and follows what Spotify is playing; it never waits for it.
 * Sound starts when the needle touches the record, so a request sits in [wanted] until the arm has landed.
 */
class Stage(private val context: Context, private val deck: Deck) {
    var disc by mutableStateOf<Disc?>(null)
        private set
    var look by mutableStateOf(HouseLook)
        private set
    var oldLook = HouseLook
        private set
    val reveal = Animatable(1f)

    /** Where the record is: 0 on the platter, 1 inside its sleeve, -1 gone. */
    val record = Animatable(-1f)

    /** Where the sleeve is: 0 off screen, 1 full size, 2 at home in the corner, 3 gone. */
    val sleeve = Animatable(0f)

    /** True while records are being swapped, when nothing else should sit on top of the sleeve. */
    var changing by mutableStateOf(false)
        private set

    /** Changes when something moved, which is what makes the canvas draw again. */
    var frame by mutableLongStateOf(0L)
        private set
    @Volatile var spin = 0f // the cats read these from their own thread
        private set
    @Volatile var speed = 0f
        private set
    @Volatile var armRadius = ARM_REST
        private set
    var lift = 0f
        private set

    var wanted by mutableStateOf<Playback?>(null)
        private set
    private var landed = true
    private var wantedUntil = 0L

    /** Radius under the finger while someone holds the arm. */
    var held by mutableStateOf<Float?>(null)
        private set
    var heldRadius by mutableFloatStateOf(ARM_REST)
        private set

    private var parked = true
    private var parkedAt = 0L

    val playback get() = wanted ?: deck.playback.value
    val playing get() = wanted != null || deck.playback.value?.playing == true

    /** Track and moment under the raised needle, or null when it is not over the grooves. */
    val cue: Pair<Int, Long>?
        get() = held?.let { r -> disc?.grooves?.takeIf { r < RECORD }?.spotAt(r / RECORD) }

    /** Puts a record on and drops the needle at [track]. */
    fun put(album: Album, track: Int, positionMs: Long = 0) {
        deck.pause()
        wanted = Playback(album, track, positionMs, playing = false)
        landed = false
        parked = false
    }

    fun toggle() {
        val now = playback ?: return
        when {
            playing -> { wanted = null; deck.pause() }
            parked -> put(now.album, now.trackIndex, now.positionNow())
            else -> deck.resume()
        }
    }

    fun grab(radius: Float) {
        if (held == null && playing) deck.pause()
        wanted = null
        held = radius
        heldRadius = radius
    }

    fun release() {
        val album = disc?.album
        val spot = cue
        held = null
        if (album != null && spot != null) put(album, spot.first, spot.second)
        else {
            parked = true
            parkedAt = SystemClock.elapsedRealtime()
        }
    }

    suspend fun followRecords(unit: Float) {
        snapshotFlow { wanted?.album }.let { wantedAlbum ->
            kotlinx.coroutines.flow.combine(wantedAlbum, deck.playback) { mine, theirs -> mine ?: theirs?.album }
        }.filterNotNull().distinctUntilChanged().collectLatest { change(it, unit) }
    }

    private suspend fun change(album: Album, unit: Float) = coroutineScope {
        val current = disc
        if (current?.album == album && record.value == 0f) return@coroutineScope
        val cover = album.coverUrl?.let { deck.cover(it) }
        val next = withContext(Dispatchers.Default) { press(context, album, cover, unit) }
        if (current?.album?.uri == album.uri && record.value == 0f) { // same record, better track list
            disc = next
            return@coroutineScope
        }

        changing = true
        if (current != null) {
            while (armRadius < ARM_REST - 12) delay(16)
            launch { sleeve.animateTo(3f, tween(420, easing = FastOutLinearInEasing)) }
            record.animateTo(-1f, tween(460, easing = FastOutLinearInEasing))
        }
        disc = next
        record.snapTo(1f)
        sleeve.snapTo(0f)
        oldLook = look
        reveal.snapTo(0f)
        look = next.look
        launch { reveal.animateTo(1f, tween(900, easing = Glide)) }
        sleeve.animateTo(1f, tween(620, easing = Glide))
        delay(120)
        launch {
            delay(300)
            launch { delay(430); changing = false }
            sleeve.animateTo(2f, tween(760, easing = CubicBezierEasing(.5f, 0f, .1f, 1f)))
        }
        record.animateTo(0f, tween(820, easing = CubicBezierEasing(.45f, 0f, .15f, 1f)))
    }

    fun step(seconds: Float, still: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val spotify = deck.playback.value
        wanted?.let {
            val arrived = spotify?.playing == true && spotify.album.uri == it.album.uri && spotify.trackIndex == it.trackIndex
            if (landed && (arrived || now > wantedUntil)) wanted = null
        }
        if (spotify?.playing == true && held == null && now > parkedAt + 1500) parked = false

        val pb = playback
        val record = disc?.takeIf { this.record.value == 0f && it.album.uri == pb?.album?.uri }
        val target = held
            ?: if (record != null && pb != null && !parked && pb.trackIndex < record.album.tracks.size)
                record.grooves.radiusAt(pb.trackIndex, pb.positionNow()) * RECORD
            else ARM_REST

        val before = Triple(armRadius, lift, speed)
        val travel = target - armRadius
        if (held != null || abs(travel) > 5f) {
            lift = (lift + seconds / .22f).coerceAtMost(1f)
            if (held != null || lift > .7f) armRadius += travel * (1 - exp(-seconds / if (held != null) .045f else .2f))
        } else {
            lift = (lift - seconds / .3f).coerceAtLeast(0f)
            armRadius += travel * (1 - exp(-seconds / .12f))
        }
        if (!landed && lift == 0f && record != null && armRadius < RECORD) {
            wanted?.let { deck.play(it.album, it.trackIndex, it.positionMs) }
            landed = true
            wantedUntil = now + 5000
        }

        // The platter takes a moment to reach speed and a longer one to stop, as a heavy one does.
        val goal = if (playing && !still) SPEED else 0f
        speed += (goal - speed) * (1 - exp(-seconds / if (goal > 0) .38f else .6f))
        if (abs(goal - speed) < .4f) speed = goal
        spin = (spin + speed * seconds) % 360f

        if (speed != 0f || before != Triple(armRadius, lift, speed)) frame++
    }
}
