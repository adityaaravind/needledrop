package io.github.adityaaravind.needledrop.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.adityaaravind.needledrop.Album
import io.github.adityaaravind.needledrop.Deck
import io.github.adityaaravind.needledrop.DeckException
import io.github.adityaaravind.needledrop.Sleeve
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Flip through sleeves on the left, read and choose on the right. Both always show the same record. */
@Composable
fun Crate(deck: Deck, look: Look, settled: Boolean, onPlay: (Album, Int) -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    var albums by remember { mutableStateOf(false) }
    var sleeves by remember { mutableStateOf(emptyList<Sleeve>()) }
    var note by remember { mutableStateOf<String?>("Opening the crate") }
    var busy by remember { mutableStateOf(false) }
    var queued by remember { mutableStateOf<Sleeve?>(null) }
    val position = remember { Animatable(0f) }
    val front by remember { derivedStateOf { position.value.roundToInt().coerceIn(0, (sleeves.size - 1).coerceAtLeast(0)) } }
    val list = rememberLazyListState()

    LaunchedEffect(query, albums) {
        if (query.isNotBlank()) delay(450) // wait for a pause in typing: Spotify counts every search
        try {
            val found = if (query.isBlank()) deck.crate() else deck.search(query, albums)
            sleeves = found
            position.snapTo(0f)
            list.scrollToItem(0)
            note = when {
                found.isNotEmpty() -> null
                query.isBlank() -> "No saved albums yet. Search for any song above."
                else -> "Nothing found for “${query.trim()}”."
            }
        } catch (e: DeckException) {
            note = e.message
        }
    }
    LaunchedEffect(front) { if (sleeves.isNotEmpty()) list.animateScrollToItem((front - 1).coerceAtLeast(0)) }

    fun choose(sleeve: Sleeve) {
        if (busy) return
        busy = true
        focus.clearFocus()
        scope.launch {
            try {
                val album = deck.album(sleeve.albumUri)
                val track = sleeve.track
                val index = album.tracks.indexOfFirst { it.uri == track?.uri }
                    .let { if (it < 0) album.tracks.indexOfFirst { t -> t.title == track?.title } else it }
                onPlay(album, index.coerceAtLeast(0))
            } catch (e: DeckException) {
                note = e.message
            } finally {
                busy = false
            }
        }
    }

    Row(modifier.background(look.paper)) {
        Flipper(deck, sleeves, position, look, settled, Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.width(560.dp).fillMaxHeight().padding(top = 40.dp, end = 44.dp).imePadding()) {
            SearchField(query, look, onChange = { query = it }, onDone = { focus.clearFocus() })
            Row(Modifier.padding(top = 14.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (query.isBlank()) BasicText("Your records", Modifier.padding(vertical = 12.dp), strong(look.paperInk, 22.sp))
                else {
                    Choice("Songs", !albums, look) { albums = false }
                    Choice("Albums", albums, look) { albums = true }
                }
            }
            note?.let { BasicText(it, Modifier.padding(vertical = 16.dp), body(look.paperInk, 24.sp)) }
            LazyColumn(Modifier.weight(1f), list, PaddingValues(bottom = 40.dp)) {
                itemsIndexed(sleeves) { i, sleeve ->
                    Entry(
                        sleeve, i == front, look, busy, queued == sleeve,
                        onSelect = { focus.clearFocus(); scope.launch { position.animateTo(i.toFloat(), spring(.82f, 140f)) } },
                        onPlay = { choose(sleeve) },
                        onQueue = sleeve.track?.let { track -> { deck.queue(track); queued = sleeve } },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, look: Look, onChange: (String) -> Unit, onDone: () -> Unit) {
    BasicTextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        textStyle = strong(look.paperInk, 40.sp),
        cursorBrush = SolidColor(look.paperInk),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search for a song, artist or album" },
        decorationBox = { field ->
            Row(
                Modifier.height(76.dp).drawBehind {
                    drawLine(look.paperInk, Offset(0f, size.height), Offset(size.width, size.height), 4.dp.toPx())
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) BasicText("Song or artist", style = strong(look.paperInk.copy(alpha = .62f), 40.sp))
                    field()
                }
                if (query.isNotEmpty()) BasicText(
                    "Clear",
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onChange("") }.padding(14.dp),
                    strong(look.paperInk, 20.sp),
                )
            }
        },
    )
}

@Composable
private fun Choice(text: String, on: Boolean, look: Look, onClick: () -> Unit) {
    BasicText(
        text,
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (on) look.paperInk else look.paperInk.copy(alpha = .1f))
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { selected = on }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        strong(if (on) look.paper else look.paperInk, 20.sp),
    )
}

@Composable
private fun Entry(sleeve: Sleeve, open: Boolean, look: Look, busy: Boolean, added: Boolean, onSelect: () -> Unit, onPlay: () -> Unit, onQueue: (() -> Unit)?) {
    Column(
        Modifier.fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = if (open) onPlay else onSelect)
            .semantics { selected = open }
            .drawBehind { drawLine(look.paperInk.copy(alpha = .22f), Offset(0f, size.height), Offset(size.width, size.height), 1.5.dp.toPx()) }
            .padding(vertical = 13.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                BasicText(sleeve.track?.title ?: sleeve.albumTitle, style = strong(look.paperInk, if (open) 32.sp else 25.sp), maxLines = if (open) 3 else 1, overflow = TextOverflow.Ellipsis)
                BasicText(sleeve.artist, Modifier.padding(top = 3.dp), body(look.paperInk.copy(alpha = .82f), 20.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            sleeve.track?.let { BasicText(clock(it.durationMs), Modifier.padding(start = 16.dp, top = 4.dp), body(look.paperInk.copy(alpha = .82f), 20.sp)) }
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Row(Modifier.padding(top = 14.dp, bottom = 4.dp), Arrangement.spacedBy(12.dp)) {
                Pad(if (busy) "Finding it" else "Play now", look.paperInk, look.paper, onPlay)
                if (onQueue != null) Pad(if (added) "Added to queue" else "Add to queue", look.paperInk.copy(alpha = .12f), look.paperInk) { if (!added) onQueue() }
            }
        }
    }
}

/** Sleeves standing in a crate. Pull down to tip the front one towards you and see the next. */
@Composable
private fun Flipper(deck: Deck, sleeves: List<Sleeve>, position: Animatable<Float, *>, look: Look, settled: Boolean, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val side = 392.dp
    val step = 170f // finger travel, in design units, that flips one sleeve
    val last = (sleeves.size - 1).coerceAtLeast(0).toFloat()
    val decay = exponentialDecay<Float>(frictionMultiplier = 1.6f)

    Box(
        modifier.clipToBounds().draggable(
            rememberDraggableState { delta -> scope.launch { position.snapTo((position.value + delta / (step * SCREEN / 800)).coerceIn(-.3f, last + .3f)) } },
            Orientation.Vertical,
            onDragStopped = { velocity ->
                val end = decay.calculateTargetValue(position.value, velocity / step).coerceIn(position.value - 4, position.value + 4)
                position.animateTo(end.roundToInt().toFloat().coerceIn(0f, last), spring(.86f, Spring.StiffnessLow))
            },
        ),
    ) {
        val visible by remember(sleeves) { derivedStateOf { position.value.toInt().let { (it - 2).coerceAtLeast(0)..(it + 6).coerceAtMost(sleeves.lastIndex) } } }
        val density = LocalDensity.current.density
        // Starting a 3D view takes a few frames, so the cat waits until the crate has stopped moving.
        if (settled) BoxWithConstraints(Modifier.matchParentSize()) {
            // Height of the top edge of the sleeve furthest back, which is what the cat holds on to.
            CrateCat(
                { ((last - position.value).coerceIn(0f, 6f)).let { depth -> 278 - depth * 46 * (1 - depth * .045f) } },
                look, density, maxWidth.value, Modifier.width(maxWidth).height(400.dp),
            )
        }
        for (i in visible) androidx.compose.runtime.key(sleeves[i], i) {
            val sleeve = sleeves[i]
            val cover = rememberCover(deck, sleeve.coverUrl)
            Box(
                Modifier.align(Alignment.Center).offset(y = 74.dp).zIndex(1000f - i).size(side)
                    .graphicsLayer {
                        val depth = i - position.value
                        cameraDistance = 14f
                        if (depth >= 0) {
                            translationY = -depth * 46.dp.toPx() * (1 - depth * .045f)
                            scaleX = 1 - depth * .055f
                            scaleY = scaleX
                            transformOrigin = TransformOrigin(.5f, 0f)
                            alpha = (7 - depth).coerceIn(0f, 1f)
                        } else {
                            // Tips over its bottom edge, towards the person flipping.
                            transformOrigin = TransformOrigin(.5f, 1f)
                            rotationX = depth * 96f
                            translationY = -depth * 34.dp.toPx()
                            alpha = ((.9f + depth) * 4).coerceIn(0f, 1f)
                        }
                        shadowElevation = 16.dp.toPx()
                        shape = RoundedCornerShape(8.dp)
                        clip = true
                    }
                    .drawWithContent {
                        drawContent()
                        val depth = i - position.value
                        if (depth > 0) drawRect(Color.Black.copy(alpha = (depth * .13f).coerceAtMost(.6f)))
                    }
                    .background(look.plinth.shade(-.2f)),
            ) {
                cover?.let { Image(it.asImageBitmap(), "Cover of ${sleeve.albumTitle}", Modifier.fillMaxSize()) }
            }
        }
    }
}

@Composable
fun rememberCover(deck: Deck, url: String?): Bitmap? =
    produceState<Bitmap?>(null, url) { value = url?.let { deck.cover(it) } }.value
