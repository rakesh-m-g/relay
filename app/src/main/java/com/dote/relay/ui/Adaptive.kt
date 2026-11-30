package com.dote.relay.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How much room the app has: a small phone, a normal phone, a phone on its side, a foldable or a
 * tablet. Measured from the window rather than the screen, so split screen and free-form windows
 * get the layout that fits them.
 */
@Immutable
data class WindowLayout(val width: Dp, val height: Dp) {
    /** Under 600dp wide: phones held upright. */
    val compact: Boolean get() = width < 600.dp
    /** 840dp and wider: tablets in landscape, unfolded foldables on their side. */
    val expanded: Boolean get() = width >= 840.dp
    /** Wider than tall. */
    val landscape: Boolean get() = width > height
    /** A phone on its side: little height, so controls go beside the content rather than above and below. */
    val short: Boolean get() = height < 500.dp

    /** The tabs move from the bottom to a rail down the left side. */
    val sideTabs: Boolean get() = expanded || (landscape && short)

    /** Now Playing puts the cover beside the controls. */
    val sideBySide: Boolean get() = width >= 600.dp && landscape

    /** Columns for Home's shortcut tiles and Search's browse tiles. */
    val tileColumns: Int get() = when {
        width >= 1100.dp -> 4
        width >= 600.dp -> 3
        else -> 2
    }

    /** Cards in horizontal shelves: a little smaller on narrow phones, larger on tablets. */
    val cardSize: Dp get() = when {
        width < 360.dp -> 130.dp
        width >= 840.dp -> 180.dp
        width >= 600.dp -> 165.dp
        else -> 150.dp
    }

    /** The big cover at the top of a playlist, artist or mix. Never more than a share of the height. */
    val headerCover: Dp get() = minOf(220.dp, width * 0.6f, height * 0.38f).coerceAtLeast(120.dp)

    /** The widest text and lists read comfortably at. */
    val readable: Dp get() = 760.dp
}

val LocalWindow = staticCompositionLocalOf { WindowLayout(400.dp, 800.dp) }

/** Measures the window and makes it known to everything inside. */
@Composable
fun ProvideWindow(content: @Composable () -> Unit) {
    BoxWithConstraints {
        val layout = remember(maxWidth, maxHeight) { WindowLayout(maxWidth, maxHeight) }
        CompositionLocalProvider(LocalWindow provides layout) { content() }
    }
}

/** Keeps a column of text or rows from stretching across a tablet: centred, at most [max] wide. */
fun Modifier.readableWidth(max: Dp = 760.dp): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = max)
