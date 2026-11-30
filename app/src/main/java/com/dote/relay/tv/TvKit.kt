package com.dote.relay.tv

import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.ui.Accent
import com.dote.relay.ui.Cover
import com.dote.relay.ui.Glyph
import kotlinx.coroutines.delay

// The TV is watched from across the room: bigger text, generous spacing, and a clear glow on
// whatever the remote is pointing at, since there is no finger to show where you are.

val TvGround = Color(0xFF0B0B0D)
val TvRaised = Color(0xFF1C1C21)
val TvMuted = Color(0xFFA9A9B2)

/**
 * Clickable for the remote: OK presses it, a long press of OK opens [onLongClick], and the focused
 * item grows a little and gets a white outline.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.tvClick(
    shape: Shape = RoundedCornerShape(12.dp),
    grow: Float = 1.06f,
    focusRequester: FocusRequester? = null,
    onLongClick: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) grow else 1f, tween(140), label = "focus")
    val latest by rememberUpdatedState(onFocus)
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (focused) Modifier.border(3.dp, Color.White, shape) else Modifier)
        .clip(shape)
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        .onFocusChanged { if (it.hasFocus) latest?.invoke() }
        .combinedClickable(interactionSource = source, indication = null, onLongClick = onLongClick, onClick = onClick)
}

/**
 * Lets a background run under the slim menu to the screen's left edge, so the menu floats on the
 * picture instead of sitting in a strip of its own. The content inside keeps its place.
 */
fun Modifier.bleedLeft(by: androidx.compose.ui.unit.Dp) = layout { m, c ->
    val px = by.roundToPx()
    val p = m.measure(c.copy(minWidth = c.minWidth + px, maxWidth = if (c.hasBoundedWidth) c.maxWidth + px else c.maxWidth))
    layout((p.width - px).coerceAtLeast(0), p.height) { p.place(-px, 0) }
}

/** Gives the remote a starting point when a screen opens. */
@Composable
fun FocusFirst(requester: FocusRequester, key: Any? = Unit) {
    LaunchedEffect(key) {
        // The target may not be laid out on the first frame.
        repeat(10) {
            if (runCatching { requester.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(50)
        }
    }
}

/** A pill button: white when focused, so it reads as "this is where OK goes". */
@Composable
fun TvButton(
    label: String,
    icon: ImageVector? = null,
    primary: Boolean = false,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val bg = when {
        focused -> Color.White
        primary -> Accent
        else -> TvRaised
    }
    val fg = if (focused || primary) Color.Black else Color.White
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, tween(140), label = "button")
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(28.dp))
            .background(bg)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .combinedClickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) Glyph(icon, null, fg, Modifier.size(22.dp))
        Text(label, color = fg, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A round icon button for the player. */
@Composable
fun TvIconButton(
    icon: ImageVector,
    description: String,
    size: Dp = 56.dp,
    on: Boolean = false,
    big: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.12f else 1f, tween(140), label = "icon")
    val bg = when {
        focused -> Color.White
        big -> Accent
        else -> Color.White.copy(alpha = 0.08f)
    }
    val tint = when {
        focused || big -> Color.Black
        on -> Accent
        else -> Color.White
    }
    Box(
        Modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(bg)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .combinedClickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, description, tint, Modifier.size(size * 0.45f)) }
}

@Composable
fun RowTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = modifier.padding(start = 48.dp, top = 28.dp, bottom = 14.dp))

/** A horizontal shelf of cards that the remote scrolls through. */
@Composable
fun <T> Shelf(title: String, items: List<T>, key: (T) -> Any, card: @Composable (T) -> Unit) {
    if (items.isEmpty()) return
    Column {
        RowTitle(title)
        LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            items(items, key = key) { card(it) }
        }
    }
}

/** A square card for a song, playlist, mix or chat; round for an artist. */
@Composable
fun SquareCard(
    title: String,
    subtitle: String?,
    seed: String,
    mini: ByteArray?,
    fileId: Int?,
    round: Boolean = false,
    width: Dp = 180.dp,
    art: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val shape = if (round) CircleShape else RoundedCornerShape(12.dp)
    Column(Modifier.width(width)) {
        // Android TV's strongest focus scale (1.1×): easy to see from across the room.
        Box(Modifier.fillMaxWidth().aspectRatio(1f).tvClick(shape, grow = 1.1f, onLongClick = onLongClick, onFocus = onFocus, onClick = onClick)) {
            if (art != null) art() else Cover(seed, mini, fileId, Modifier.fillMaxWidth().aspectRatio(1f))
        }
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        if (subtitle != null) Text(subtitle, color = TvMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) =
    Text(text, color = TvMuted, fontSize = 18.sp, lineHeight = 26.sp, modifier = modifier.padding(horizontal = 48.dp, vertical = 16.dp))

/** A thin progress line, for songs and films. */
@Composable
fun ProgressLine(fraction: Float, color: Color = Accent, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).background(color))
    }
}
