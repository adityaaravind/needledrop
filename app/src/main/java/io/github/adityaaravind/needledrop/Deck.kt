package io.github.adityaaravind.needledrop

import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.flow.StateFlow

data class Track(val uri: String, val title: String, val artist: String, val durationMs: Long)

/** One record: every track of the album, in order. */
data class Album(
    val uri: String,
    val title: String,
    val artist: String,
    val year: String,
    val coverUrl: String?,
    val tracks: List<Track>,
)

/** One sleeve in the crate. [track] is null when the sleeve stands for the whole album. */
data class Sleeve(
    val albumUri: String,
    val albumTitle: String,
    val artist: String,
    val coverUrl: String?,
    val track: Track?,
)

/** What Spotify is playing. The position was true at [asOf] on the elapsed-realtime clock. */
data class Playback(
    val album: Album,
    val trackIndex: Int,
    val positionMs: Long,
    val playing: Boolean,
    val asOf: Long = SystemClock.elapsedRealtime(),
) {
    val track get() = album.tracks[trackIndex]

    fun positionNow(): Long =
        if (!playing) positionMs
        else (positionMs + SystemClock.elapsedRealtime() - asOf).coerceAtMost(track.durationMs)
}

enum class Link { Connecting, Ready, SignIn, SpotifyMissing, SpotifyLoggedOut, Lost }

/** Carries a message that is written for the person at the turntable. */
class DeckException(message: String) : Exception(message)

/** Everything the screens need from Spotify. Call from the main thread; suspend functions move themselves to IO. */
interface Deck {
    val link: StateFlow<Link>
    val playback: StateFlow<Playback?>

    /** Why the last sign-in or connection failed, in words for the person at the tablet. */
    val problem: StateFlow<String?>

    fun start(activity: Activity)
    fun stop()
    fun signIn(activity: Activity)
    fun onSignInReturn(uri: Uri)

    /** The owner's own records, shown before anyone searches. */
    suspend fun crate(): List<Sleeve>
    suspend fun search(query: String, albums: Boolean): List<Sleeve>
    suspend fun album(uri: String): Album
    suspend fun cover(url: String): Bitmap?

    fun play(album: Album, trackIndex: Int, positionMs: Long = 0)
    fun queue(track: Track)
    fun resume()
    fun pause()
    fun next()
    fun previous()
}
