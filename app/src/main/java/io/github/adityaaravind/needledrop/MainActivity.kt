package io.github.adityaaravind.needledrop

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import io.github.adityaaravind.needledrop.spotify.SpotifyDeck
import io.github.adityaaravind.needledrop.ui.Needledrop

class MainActivity : ComponentActivity() {
    private lateinit var deck: Deck

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        deck = if (BuildConfig.SPOTIFY_CLIENT_ID.isBlank()) DemoDeck(lifecycleScope) else SpotifyDeck(applicationContext, lifecycleScope)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent { Needledrop(deck, this) }
        returnFromSignIn(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        returnFromSignIn(intent)
    }

    private fun returnFromSignIn(intent: Intent) {
        intent.data?.takeIf { it.scheme == "needledrop" }?.let(deck::onSignInReturn)
        intent.data = null // a rotated or restored activity must not replay an old sign-in
    }

    override fun onStart() {
        super.onStart()
        deck.start(this)
    }

    override fun onStop() {
        super.onStop()
        deck.stop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}
