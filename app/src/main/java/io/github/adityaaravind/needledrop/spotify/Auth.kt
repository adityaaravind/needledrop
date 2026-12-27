package io.github.adityaaravind.needledrop.spotify

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.adityaaravind.needledrop.BuildConfig
import io.github.adityaaravind.needledrop.DeckException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

const val REDIRECT_URI = "needledrop://signed-in"

internal const val OFFLINE_MESSAGE = "Can't reach Spotify. Check the Wi-Fi."
private const val SCOPES = "app-remote-control user-library-read"
private const val TOKEN_URL = "https://accounts.spotify.com/api/token"
private const val TIMEOUT_MS = 10_000

internal class SignedOutException : Exception()

/** PKCE: the challenge is SHA-256 of the verifier, base64url without padding. */
internal fun challengeFor(verifier: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
}

internal class Auth(context: Context) {
    private val prefs = context.getSharedPreferences("spotify", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val random = SecureRandom()

    // Set on every store, so a caller waiting on the lock can tell someone else already refreshed.
    @Volatile private var refreshedAt = 0L

    val signedIn: Boolean get() = prefs.getString("refresh", null) != null

    fun begin(activity: Activity) {
        val verifier = randomToken(64)
        val state = randomToken(16)
        // commit, not apply: the verifier must be on disk before the browser can return.
        prefs.edit().putString("verifier", verifier).putString("state", state).commit()
        val uri = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", BuildConfig.SPOTIFY_CLIENT_ID)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("state", state)
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challengeFor(verifier))
            .build()
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            throw DeckException("This tablet has no web browser to sign in with.")
        }
    }

    suspend fun finish(uri: Uri) {
        val state = prefs.getString("state", null)
        if (state == null || uri.getQueryParameter("state") != state) {
            throw DeckException("Sign-in did not match. Please try again.")
        }
        if (uri.getQueryParameter("error") != null) throw DeckException("Spotify sign-in was cancelled.")
        val code = uri.getQueryParameter("code")
        val verifier = prefs.getString("verifier", null)
        if (code == null || verifier == null) throw DeckException("Sign-in did not match. Please try again.")
        val reply = post(
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to REDIRECT_URI,
            "client_id" to BuildConfig.SPOTIFY_CLIENT_ID,
            "code_verifier" to verifier,
        )
        if (reply.code !in 200..299) throw DeckException("Spotify sign-in did not work. Please try again.")
        store(JSONObject(reply.body))
        prefs.edit().remove("verifier").remove("state").apply()
    }

    suspend fun token(forceRefresh: Boolean = false): String {
        val asked = System.currentTimeMillis()
        if (!forceRefresh) valid()?.let { return it }
        return lock.withLock {
            if (refreshedAt >= asked) valid()?.let { return@withLock it }
            refresh()
        }
    }

    private fun valid(): String? {
        val fresh = prefs.getLong("expiry", 0) - System.currentTimeMillis() >= 60_000
        return if (fresh) prefs.getString("access", null) else null
    }

    private suspend fun refresh(): String {
        val refresh = prefs.getString("refresh", null) ?: throw SignedOutException()
        val reply = post(
            "grant_type" to "refresh_token",
            "refresh_token" to refresh,
            "client_id" to BuildConfig.SPOTIFY_CLIENT_ID,
        )
        if (reply.code in 200..299) return store(JSONObject(reply.body))
        if (errorOf(reply.body) == "invalid_grant") {
            prefs.edit().remove("access").remove("refresh").remove("expiry").apply()
            throw SignedOutException()
        }
        throw DeckException(OFFLINE_MESSAGE)
    }

    private fun store(json: JSONObject): String {
        val access = json.getString("access_token")
        val edit = prefs.edit()
            .putString("access", access)
            .putLong("expiry", System.currentTimeMillis() + json.getLong("expires_in") * 1000)
        // Spotify only sends a new refresh token sometimes; keep the old one otherwise.
        json.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { edit.putString("refresh", it) }
        edit.apply()
        refreshedAt = System.currentTimeMillis()
        return access
    }

    private fun randomToken(bytes: Int): String {
        val buf = ByteArray(bytes).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf)
    }

    private class TokenReply(val code: Int, val body: String)

    private suspend fun post(vararg form: Pair<String, String>): TokenReply = withContext(Dispatchers.IO) {
        val conn = URL(TOKEN_URL).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            val body = form.joinToString("&") { (k, v) ->
                URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
            }
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            TokenReply(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } catch (e: IOException) {
            throw DeckException(OFFLINE_MESSAGE)
        } finally {
            conn.disconnect()
        }
    }

    private fun errorOf(body: String): String =
        runCatching { JSONObject(body).optString("error") }.getOrDefault("")
}
