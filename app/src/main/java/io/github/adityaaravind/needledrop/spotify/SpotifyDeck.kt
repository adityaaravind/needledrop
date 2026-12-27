package io.github.adityaaravind.needledrop.spotify

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.CouldNotFindSpotifyApp
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.types.PlayerState
import com.spotify.protocol.types.Track as RemoteTrack
import io.github.adityaaravind.needledrop.Album
import io.github.adityaaravind.needledrop.BuildConfig
import io.github.adityaaravind.needledrop.Deck
import io.github.adityaaravind.needledrop.DeckException
import io.github.adityaaravind.needledrop.Link
import io.github.adityaaravind.needledrop.Playback
import io.github.adityaaravind.needledrop.Sleeve
import io.github.adityaaravind.needledrop.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import kotlin.math.abs

class SpotifyDeck(context: Context, private val scope: CoroutineScope) : Deck {
    private val auth = Auth(context)
    private val api = WebApi(auth)

    private val _link = MutableStateFlow(Link.Connecting)
    private val _playback = MutableStateFlow<Playback?>(null)
    override val problem = MutableStateFlow<String?>(null)
    override val link: StateFlow<Link> = _link.asStateFlow()
    override val playback: StateFlow<Playback?> = _playback.asStateFlow()

    private var remote: SpotifyAppRemote? = null
    // Bumped by start and stop, so a connect that finishes after stop() is dropped.
    private var attempt = 0
    private var activityRef: WeakReference<Activity>? = null
    private var handling: Job? = null
    private var pendingSeek: Pair<Track, Long>? = null
    private var crateCache: List<Sleeve>? = null
    private val searchCache = lru<Pair<String, Boolean>, List<Sleeve>>()
    private val albumCache = lru<String, Album>()
    private val covers = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    override fun start(activity: Activity) {
        activityRef = WeakReference(activity)
        if (!auth.signedIn) {
            _link.value = Link.SignIn
            return
        }
        if (!SpotifyAppRemote.isSpotifyInstalled(activity)) {
            _link.value = Link.SpotifyMissing
            return
        }
        dropRemote()
        val id = ++attempt
        _link.value = Link.Connecting
        val params = ConnectionParams.Builder(BuildConfig.SPOTIFY_CLIENT_ID)
            .setRedirectUri(REDIRECT_URI)
            .showAuthView(true)
            .build()
        SpotifyAppRemote.connect(activity, params, object : Connector.ConnectionListener {
            override fun onConnected(connected: SpotifyAppRemote) {
                if (id != attempt) {
                    SpotifyAppRemote.disconnect(connected)
                    return
                }
                remote = connected
                problem.value = null
                _link.value = Link.Ready
                connected.playerApi.subscribeToPlayerState().setEventCallback { onState(it) }
            }

            override fun onFailure(error: Throwable) {
                if (id != attempt) return
                val dropped = remote != null
                remote = null
                handling?.cancel()
                _playback.value = null
                if (error is AuthenticationFailedException) {
                    problem.value = "Spotify did not recognise this app. Check the package name and SHA-1 on the Spotify dashboard."
                }
                // Nobody watches a tablet on a turntable: if a working connection drops, try once more unasked.
                if (dropped) scope.launch {
                    delay(2_000)
                    if (id == attempt) activityRef?.get()?.let(::start)
                }
                _link.value = when (error) {
                    is CouldNotFindSpotifyApp -> Link.SpotifyMissing
                    is NotLoggedInException -> Link.SpotifyLoggedOut
                    is UserNotAuthorizedException, is AuthenticationFailedException -> Link.SignIn
                    else -> Link.Lost
                }
            }
        })
    }

    override fun stop() {
        attempt++
        dropRemote()
    }

    private fun dropRemote() {
        remote?.let { SpotifyAppRemote.disconnect(it) }
        remote = null
    }

    override fun signIn(activity: Activity) {
        activityRef = WeakReference(activity)
        problem.value = null
        try {
            auth.begin(activity)
        } catch (e: DeckException) {
            problem.value = e.message
        }
    }

    override fun onSignInReturn(uri: Uri) {
        scope.launch {
            try {
                auth.finish(uri)
                problem.value = null
            } catch (e: DeckException) {
                problem.value = e.message
                _link.value = Link.SignIn
                return@launch
            }
            activityRef?.get()?.let { start(it) }
        }
    }

    override suspend fun crate(): List<Sleeve> {
        crateCache?.let { return it }
        return signedIn { api.savedAlbums().ifEmpty { api.savedTracks() } }
            .also { if (it.isNotEmpty()) crateCache = it }
    }

    override suspend fun search(query: String, albums: Boolean): List<Sleeve> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val key = q.lowercase() to albums
        searchCache[key]?.let { return it }
        return signedIn { api.search(q, albums) }.also { searchCache[key] = it }
    }

    override suspend fun album(uri: String): Album = signedIn { fetchAlbum(uri) }

    override suspend fun cover(url: String): Bitmap? {
        covers.get(url)?.let { return it }
        return api.image(url)?.also { covers.put(url, it) }
    }

    override fun play(album: Album, trackIndex: Int, positionMs: Long) {
        pendingSeek = null
        val r = remote ?: return
        val target = album.tracks[trackIndex]
        if (_playback.value?.track?.uri == target.uri) {
            r.playerApi.seekTo(positionMs)
            r.playerApi.resume()
            return
        }
        r.playerApi.setShuffle(false) // a needle follows the groove in order
        if (album.uri.startsWith("spotify:album:")) r.playerApi.skipToIndex(album.uri, trackIndex)
        else r.playerApi.play(target.uri)
        if (positionMs > 0) pendingSeek = target to positionMs
    }

    override fun queue(track: Track) {
        remote?.playerApi?.queue(track.uri)
    }

    override fun resume() {
        remote?.playerApi?.resume()
    }

    override fun pause() {
        remote?.playerApi?.pause()
    }

    override fun next() {
        pendingSeek = null
        remote?.playerApi?.skipNext()
    }

    override fun previous() {
        pendingSeek = null
        remote?.playerApi?.skipPrevious()
    }

    private fun onState(state: PlayerState) {
        val track = state.track ?: return
        val asOf = SystemClock.elapsedRealtime()
        val mine = Track(track.uri.orEmpty(), track.name.orEmpty(), track.artist?.name.orEmpty(), track.duration)
        pendingSeek?.let { (seekTrack, ms) ->
            if (seekTrack.uri == mine.uri) {
                remote?.playerApi?.seekTo(ms)
                pendingSeek = null
            }
        }
        handling?.cancel()
        handling = scope.launch {
            try {
                val (album, index) = locate(track, mine)
                _playback.value = Playback(album, index, state.playbackPosition, !state.isPaused, asOf)
            } catch (e: SignedOutException) {
                _link.value = Link.SignIn
            }
        }
    }

    /** The album holding [mine], or a one-track stand-in built from the remote track. */
    private suspend fun locate(remoteTrack: RemoteTrack, mine: Track): Pair<Album, Int> {
        val albumUri = remoteTrack.album?.uri.orEmpty()
        if (albumUri.startsWith("spotify:album:")) {
            val loaded = try {
                fetchAlbum(albumUri)
            } catch (e: DeckException) {
                null
            }
            val index = loaded?.let { indexOf(it, mine) } ?: -1
            if (loaded != null && index >= 0) return loaded to index
        }
        return oneTrack(remoteTrack, mine) to 0
    }

    private suspend fun fetchAlbum(uri: String): Album {
        val id = uri.substringAfterLast(':')
        albumCache[id]?.let { return it }
        return api.album(id).also { albumCache[id] = it }
    }

    private suspend fun <T> signedIn(block: suspend () -> T): T = try {
        block()
    } catch (e: SignedOutException) {
        _link.value = Link.SignIn
        throw DeckException("Please sign in to Spotify again.")
    }

    private fun indexOf(album: Album, mine: Track): Int {
        val byUri = album.tracks.indexOfFirst { it.uri == mine.uri }
        if (byUri >= 0) return byUri
        // Spotify can swap a track for a regional copy with another uri.
        return album.tracks.indexOfFirst {
            it.title == mine.title && abs(it.durationMs - mine.durationMs) <= 2_000
        }
    }

    /** Uri is the track's own, so play() knows it is not an album. */
    private fun oneTrack(remoteTrack: RemoteTrack, mine: Track): Album {
        val raw = remoteTrack.imageUri?.raw?.takeIf { it.isNotBlank() }
        val cover = raw?.let { "https://i.scdn.co/image/" + it.substringAfterLast(':') }
        return Album(
            uri = mine.uri,
            title = mine.title,
            artist = mine.artist,
            year = "",
            coverUrl = cover,
            tracks = listOf(mine),
        )
    }
}

private fun <K, V> lru() = object : LinkedHashMap<K, V>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > 50
}
