package io.github.adityaaravind.needledrop.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.adityaaravind.needledrop.Deck
import io.github.adityaaravind.needledrop.Link
import kotlinx.coroutines.delay

private val Pan = CubicBezierEasing(.3f, 0f, .1f, 1f)
private const val PEEK = 150f // strip of the turntable that stays visible beside the crate

@Composable
fun Needledrop(deck: Deck, activity: Activity) {
    // The keyboard can shrink the window. The turntable must not shrink with it, so keep the tallest height seen.
    var height by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().background(HouseLook.plinth).onSizeChanged { height = maxOf(height, it.height) }) {
        if (height > 0) CompositionLocalProvider(LocalDensity provides Density(height / SCREEN, 1f)) { Room(deck, activity, height / SCREEN) }
    }
}

@Composable
private fun Room(deck: Deck, activity: Activity, unit: Float) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val stage = remember { Stage(activity, deck) }
    val link by deck.link.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    val pan by animateFloatAsState(if (open) 1f else 0f, tween(620, easing = Pan), label = "pan")
    val width = maxWidth
    LaunchedEffect(stage) { stage.followRecords(unit) }
    LaunchedEffect(link) { if (link != Link.Ready) open = false }
    BackHandler(open) { open = false }

    // The crate stands to the right of the turntable. Opening it moves the view there; records come from that side too.
    Box(Modifier.width(width).height(SCREEN.dp).graphicsLayer { translationX = -285.dp.toPx() * pan }) {
        Turntable(stage, Modifier.fillMaxSize())
        val dancers = remember { Dancers(stage, width.value) }
        val onTitle = Modifier.onGloballyPositioned { dancers.floor = it.positionInRoot().y / unit }
        val theirs by deck.playback.collectAsStateWithLifecycle()
        if (stage.wanted != null || theirs != null) StartStop(stage, Modifier.offset(26.dp, 690.dp))
        Output(stage.look, Modifier.offset(28.dp, 26.dp))
        CatStage(dancers, unit, width.value)
        val clear by animateFloatAsState(if (stage.changing) 0f else 1f, tween(260), label = "clear")
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 34.dp).width(width - 900.dp).graphicsLayer { alpha = (1 - pan) * clear },
        ) {
            if (link == Link.Ready || link == Link.Connecting && stage.playback != null) NowPlaying(stage, deck, width - 900.dp, onTitle) { open = true }
            else Help(link, deck, activity, stage.look, width - 900.dp, onTitle)
        }
    }
    if (pan > 0f) {
        Box( // shade that the crate throws on the turntable
            Modifier.width(46.dp).fillMaxHeight().graphicsLayer { translationX = (PEEK - 46).dp.toPx() + (maxWidth.toPx() - PEEK.dp.toPx()) * (1 - pan) }
                .background(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .38f)))),
        )
        Crate(
            deck, stage.look, settled = pan == 1f,
            onPlay = { album, track -> open = false; stage.put(album, track) },
            Modifier.width(width - PEEK.dp).height(SCREEN.dp).graphicsLayer { translationX = PEEK.dp.toPx() + size.width * (1 - pan) },
        )
        if (open) Box(
            Modifier.width(PEEK.dp).fillMaxHeight()
                .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Back to the record", role = Role.Button) { open = false }
                .semantics { contentDescription = "Back to the record" },
        )
    }
}

@Composable
private fun NowPlaying(stage: Stage, deck: Deck, width: Dp, onTitle: Modifier, onFind: () -> Unit) {
    val theirs by deck.playback.collectAsStateWithLifecycle()
    val now = stage.wanted ?: theirs
    val look = stage.look
    val context = LocalContext.current
    if (now == null) {
        SleeveTitle("Pick a record", look.ink, width, 72f, modifier = onTitle)
        BasicText("Find any song, then watch the needle drop.", Modifier.padding(top = 10.dp, bottom = 26.dp), body(look.ink, 23.sp))
        Pad("Find a song", look.ink, look.plinth, onFind)
        return
    }
    val cue = stage.cue
    val index = cue?.first ?: now.trackIndex
    val track = now.album.tracks[index.coerceAtMost(now.album.tracks.lastIndex)]
    var position by remember { mutableLongStateOf(0L) }
    LaunchedEffect(now) { while (true) { position = now.positionNow(); delay(250) } }

    SleeveTitle(track.title, look.ink, width, instant = cue != null, modifier = onTitle)
    BasicText(track.artist, Modifier.padding(top = 10.dp), strong(look.ink, 25.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    BasicText(
        if (cue != null) "Let go to play from ${clock(cue.second)}" else "${clock(position)} of ${clock(track.durationMs)}",
        Modifier.padding(top = 5.dp, bottom = 24.dp), body(look.ink, 21.sp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Pad("Find a song", look.ink, look.plinth, onFind)
        Skip(false, look, "Previous song") { deck.previous() }
        Skip(true, look, "Next song") { deck.next() }
    }
    if (now.album.uri.startsWith("spotify:")) BasicText(
        "Open in Spotify",
        Modifier.padding(top = 12.dp).clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button) { context.open(Intent(Intent.ACTION_VIEW, Uri.parse(track.uri)).setPackage(SPOTIFY)) }.padding(vertical = 8.dp),
        body(look.ink, 18.sp),
    )
}

private const val SPOTIFY = "com.spotify.music"

private fun Context.open(vararg choices: Intent) {
    for (intent in choices) if (runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
}

@Composable
private fun Help(link: Link, deck: Deck, activity: Activity, look: Look, width: Dp, onTitle: Modifier) {
    val (title, text, button) = when (link) {
        Link.SignIn -> Triple("Sign in once", "Everyone here plays through one Spotify Premium account. Sign-in lasts six months.", "Sign in to Spotify")
        Link.SpotifyMissing -> Triple("Spotify is missing", "This app steers the Spotify app, so it has to be on this tablet too.", "Get Spotify")
        Link.SpotifyLoggedOut -> Triple("Log in to Spotify", "The Spotify app on this tablet is logged out. Log in there, then come back.", "Open Spotify")
        Link.Lost -> Triple("Lost Spotify", "The connection to the Spotify app dropped.", "Connect again")
        else -> Triple("Connecting", "Waking up Spotify on this tablet.", null)
    }
    val problem by deck.problem.collectAsStateWithLifecycle()
    SleeveTitle(title, look.ink, width, 66f, modifier = onTitle)
    BasicText(problem ?: text, Modifier.padding(top = 12.dp, bottom = 26.dp), body(look.ink, 23.sp))
    if (button != null) Pad(button, look.ink, look.plinth) {
        when (link) {
            Link.SignIn -> deck.signIn(activity)
            Link.SpotifyMissing -> activity.open(
                Intent(Intent.ACTION_VIEW, Uri.parse("amzn://apps/android?p=$SPOTIFY")),
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$SPOTIFY")),
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.spotify.com/download")),
            )
            Link.SpotifyLoggedOut -> activity.packageManager.getLaunchIntentForPackage(SPOTIFY)?.let { activity.open(it) }
            else -> deck.start(activity)
        }
    }
}

/** A push button: it sinks when pressed. */
@Composable
fun Pad(text: String, color: Color, textColor: Color, onClick: () -> Unit) = Key(color, onClick, Modifier.height(66.dp)) {
    BasicText(text, Modifier.padding(horizontal = 24.dp), strong(textColor, 23.sp), maxLines = 1)
}

@Composable
private fun Key(color: Color, onClick: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed) 1f else 0f, tween(if (pressed) 60 else 220), label = "press")
    Box(
        modifier.graphicsLayer { scaleX = 1 - .035f * sink; scaleY = scaleX; alpha = 1 - .12f * sink }
            .clip(RoundedCornerShape(12.dp)).background(color)
            .clickable(touch, null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun Skip(forward: Boolean, look: Look, name: String, onClick: () -> Unit) =
    Key(look.ink.copy(alpha = .14f), onClick, Modifier.size(66.dp).semantics { contentDescription = name }) {
        Canvas(Modifier.size(26.dp).graphicsLayer { scaleX = if (forward) 1f else -1f }) {
            drawPath(Path().apply { moveTo(0f, 0f); lineTo(size.width * .74f, size.height / 2); lineTo(0f, size.height); close() }, look.ink)
            drawRect(look.ink, Offset(size.width * .8f, 0f), Size(size.width * .2f, size.height))
        }
    }

/** The big square button every DJ turntable has in this corner. */
@Composable
private fun StartStop(stage: Stage, modifier: Modifier) {
    val look = stage.look
    stage.frame // follows the platter, so the label is right even while Spotify is still answering
    val playing = stage.playing
    Key(look.ink, stage::toggle, modifier.size(84.dp).semantics { contentDescription = if (playing) "Stop" else "Start" }) {
        Canvas(Modifier.size(28.dp)) {
            if (playing) {
                drawRect(look.plinth, Offset.Zero, Size(size.width * .34f, size.height))
                drawRect(look.plinth, Offset(size.width * .66f, 0f), Size(size.width * .34f, size.height))
            } else drawPath(Path().apply { moveTo(size.width * .1f, 0f); lineTo(size.width, size.height / 2); lineTo(size.width * .1f, size.height); close() }, look.plinth)
        }
    }
}

/** Says where the sound comes out, because a tablet that lost its Bluetooth link plays through its own tiny speaker. */
@Composable
private fun Output(look: Look, modifier: Modifier) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    var speaker by remember { mutableStateOf<String?>(null) }
    DisposableEffect(audio) {
        fun check() {
            speaker = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }?.productName?.toString()
        }
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = check()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = check()
        }
        audio.registerAudioDeviceCallback(callback, null)
        check()
        onDispose { audio.unregisterAudioDeviceCallback(callback) }
    }
    Row(
        modifier.width(152.dp).clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClickLabel = "Open Bluetooth settings") { context.open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
    ) {
        Box(Modifier.padding(top = 6.dp, end = 9.dp).size(11.dp).clip(CircleShape).background(if (speaker != null) look.paper else look.ink.copy(alpha = .4f)))
        Crossfade(speaker, label = "output") { name ->
            BasicText(name ?: "Not on Bluetooth", style = body(look.ink, 18.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
