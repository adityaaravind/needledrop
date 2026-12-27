package io.github.adityaaravind.needledrop.spotify

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.adityaaravind.needledrop.Album
import io.github.adityaaravind.needledrop.DeckException
import io.github.adityaaravind.needledrop.Sleeve
import io.github.adityaaravind.needledrop.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private const val BASE = "https://api.spotify.com/v1"
private const val PROBLEM = "Spotify had a problem. Try again."
private const val TIMEOUT_MS = 10_000

internal class WebApi(private val auth: Auth) {

    suspend fun search(query: String, albums: Boolean): List<Sleeve> {
        val type = if (albums) "album" else "track"
        val q = URLEncoder.encode(query, "UTF-8")
        return get("/search?q=$q&type=$type&limit=10") { parseSearch(it, albums) }
    }

    suspend fun savedAlbums(): List<Sleeve> = get("/me/albums?limit=50", ::parseSavedAlbums)

    suspend fun savedTracks(): List<Sleeve> = get("/me/tracks?limit=50", ::parseSavedTracks)

    suspend fun album(id: String): Album = get("/albums/$id") { first ->
        val album = parseAlbum(first)
        val total = first.getJSONObject("tracks").getInt("total")
        var offset = first.getJSONObject("tracks").getJSONArray("items").length()
        val tracks = album.tracks.toMutableList()
        while (offset < total) {
            val items = get("/albums/$id/tracks?limit=50&offset=$offset") { it.getJSONArray("items") }
            if (items.length() == 0) break
            tracks += parseTracks(items)
            offset += items.length()
        }
        album.copy(tracks = tracks)
    }

    suspend fun image(url: String): Bitmap? = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.inputStream.use { BitmapFactory.decodeStream(it) }
        } catch (e: IOException) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun <T> get(path: String, parse: suspend (JSONObject) -> T): T = withContext(Dispatchers.IO) {
        var token = auth.token()
        var retried = false
        var waits = 0
        while (true) {
            val reply = request("$BASE$path", token)
            when (reply.code) {
                in 200..299 -> return@withContext try {
                    parse(JSONObject(reply.body))
                } catch (e: JSONException) {
                    throw DeckException(PROBLEM)
                }
                401 -> {
                    if (retried) throw SignedOutException()
                    retried = true
                    token = auth.token(forceRefresh = true)
                }
                429 -> {
                    if (reasonOf(reply.body) == "QUOTA_EXCEEDED") {
                        throw DeckException("Spotify has paused searches for this app. Try again later.")
                    }
                    if (waits == 2 || reply.retryAfter > 5) throw DeckException("Too many searches at once. Wait a moment.")
                    waits++
                    delay(reply.retryAfter * 1000)
                }
                403 -> throw DeckException("This Spotify account isn't allowed to use the app yet.")
                else -> throw DeckException(PROBLEM)
            }
        }
        throw IllegalStateException("unreachable")
    }

    private class WebReply(val code: Int, val body: String, val retryAfter: Long)

    /** Blocking; call only from the IO dispatcher. */
    private fun request(url: String, token: String): WebReply {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("Authorization", "Bearer $token")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return WebReply(code, body, conn.getHeaderField("Retry-After")?.toLongOrNull() ?: 1L)
        } catch (e: IOException) {
            throw DeckException(OFFLINE_MESSAGE)
        } finally {
            conn.disconnect()
        }
    }

    private fun reasonOf(body: String): String =
        runCatching { JSONObject(body).getJSONObject("error").getString("reason") }.getOrDefault("")
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

private fun artists(json: JSONObject): String =
    json.optJSONArray("artists")?.objects()?.joinToString(", ") { it.optString("name") }.orEmpty()

/** Largest image; a missing width counts as 0. */
private fun cover(json: JSONObject): String? =
    json.optJSONArray("images")?.objects()
        ?.maxByOrNull { it.optInt("width", 0) }
        ?.optString("url")?.takeIf { it.isNotEmpty() }

private fun trackOf(t: JSONObject) = Track(t.optString("uri"), t.optString("name"), artists(t), t.optLong("duration_ms"))

private fun albumSleeve(a: JSONObject) = Sleeve(
    albumUri = a.optString("uri"),
    albumTitle = a.optString("name"),
    artist = artists(a),
    coverUrl = cover(a),
    track = null,
)

/** Null for local files, which Spotify cannot play from the library. */
private fun trackSleeve(t: JSONObject): Sleeve? {
    val album = t.optJSONObject("album") ?: return null
    if (t.optBoolean("is_local") || album.optString("uri").isEmpty()) return null
    return Sleeve(album.optString("uri"), album.optString("name"), artists(t), cover(album), trackOf(t))
}

internal fun parseSearch(json: JSONObject, albums: Boolean): List<Sleeve> {
    val items = json.getJSONObject(if (albums) "albums" else "tracks").getJSONArray("items")
    return if (albums) items.objects().map(::albumSleeve) else items.objects().mapNotNull(::trackSleeve)
}

internal fun parseSavedAlbums(json: JSONObject): List<Sleeve> =
    json.getJSONArray("items").objects().mapNotNull { it.optJSONObject("album") }.map(::albumSleeve)

internal fun parseSavedTracks(json: JSONObject): List<Sleeve> =
    json.getJSONArray("items").objects().mapNotNull { it.optJSONObject("track")?.let(::trackSleeve) }

internal fun parseAlbum(json: JSONObject): Album = Album(
    uri = json.optString("uri"),
    title = json.optString("name"),
    artist = artists(json),
    year = json.optString("release_date").take(4),
    coverUrl = cover(json),
    tracks = parseTracks(json.getJSONObject("tracks").getJSONArray("items")),
)

internal fun parseTracks(items: JSONArray): List<Track> = items.objects().map(::trackOf)
