package io.github.carnager.opencal.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.ui.theme.LocalCalColors
import io.github.carnager.opencal.ui.theme.eventFill
import io.github.carnager.opencal.ui.theme.onFill
import java.time.LocalDate
import kotlin.math.hypot
import androidx.compose.ui.res.stringResource
import io.github.carnager.opencal.R

/** Pagers are "endless": they start in the middle of a very long run of pages. */
const val PAGE_COUNT = 20_000
const val CENTER_PAGE = PAGE_COUNT / 2

val PagerState.offsetFromCenter: Int get() = settledPage - CENTER_PAGE

/**
 * Lays out as many of [items] as fit, top to bottom, and puts [more] with the number left out at
 * the end when not all do. Items past the first that doesn't fit are never composed. Slots are
 * keyed by [key] and hold their own item, so a shrinking list can't leave one pointing past the end.
 */
@Composable
fun <T> FitColumn(
    items: List<T>,
    key: (T) -> Any,
    modifier: Modifier = Modifier,
    spacing: Dp = 2.dp,
    more: @Composable (hidden: Int) -> Unit,
    item: @Composable (T) -> Unit,
) {
    val count = items.size
    SubcomposeLayout(modifier) { constraints ->
        val gap = spacing.roundToPx()
        val max = constraints.maxHeight
        val child = Constraints(maxWidth = constraints.maxWidth)
        val placed = ArrayList<Placeable>(minOf(count, 12))
        var used = 0
        var overflow = false
        for (i in 0 until count) {
            val value = items[i]
            val p = subcompose(key(value)) { item(value) }.first().measure(child)
            val needed = used + (if (placed.isEmpty()) 0 else gap) + p.height
            if (needed > max) { overflow = true; break }
            placed += p
            used = needed
        }
        var morePlaceable: Placeable? = null
        if (overflow) {
            fun heightOf(n: Int): Int {
                var h = 0
                for (k in 0 until n) h += placed[k].height + if (k > 0) gap else 0
                return h
            }
            var shown = placed.size
            while (true) {
                val m = subcompose("more$shown") { more(count - shown) }.first().measure(child)
                val total = heightOf(shown) + (if (shown > 0) gap else 0) + m.height
                if (total <= max || shown == 0) { morePlaceable = m; break }
                shown--
            }
            while (placed.size > shown) placed.removeAt(placed.lastIndex)
        }
        layout(constraints.maxWidth, if (constraints.hasBoundedHeight) max else used) {
            var y = 0
            for (p in placed) { p.place(0, y); y += p.height + gap }
            morePlaceable?.place(0, y)
        }
    }
}

/** "+3", in the quiet colour, as the last line of a full day. */
@Composable
fun MoreLabel(hidden: Int, style: TextStyle, modifier: Modifier = Modifier) {
    Text(
        "+$hidden", style = style, color = LocalCalColors.current.muted, maxLines = 1,
        modifier = modifier.padding(start = 2.dp),
    )
}

/**
 * Steps between views. Pinching out, or swiping down, goes into a closer view; pinching in, or
 * swiping up, goes back out. Only clearly vertical swipes count, so the pager keeps the sideways
 * ones; once a gesture has fired, the rest of it is taken from the views below so it can't also
 * tap or turn a page.
 */
fun Modifier.viewSteps(onZoomIn: (start: Offset) -> Unit, onZoomOut: () -> Unit, vertical: Boolean): Modifier {
    // Where the area sits on screen, so a gesture's start can be matched against the day tiles.
    var origin = Offset.Zero
    return this.then(Modifier.onGloballyPositioned { origin = it.positionInRoot() }).then(Modifier.pointerInput(vertical) {
        val swipe = 56.dp.toPx()
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var startSpan = 0f
            var fired = false
            var pinching = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val down = event.changes.filter { it.pressed }
                if (down.size >= 2) {
                    pinching = true
                    val span = distance(down[0].position, down[1].position)
                    if (startSpan == 0f) startSpan = span.coerceAtLeast(1f)
                    else if (!fired) {
                        val ratio = span / startSpan
                        if (ratio > 1.3f) { fired = true; onZoomIn(origin + (down[0].position + down[1].position) / 2f) }
                        else if (ratio < 0.77f) { fired = true; onZoomOut() }
                    }
                    event.changes.forEach { it.consume() }
                } else if (vertical && !pinching && !fired && down.size == 1) {
                    val change = down[0]
                    if (change.id == first.id) {
                        val d = change.position - first.position
                        // Mostly up or down, and far enough to be meant.
                        if (kotlin.math.abs(d.y) > swipe && kotlin.math.abs(d.y) > 2f * kotlin.math.abs(d.x)) {
                            fired = true
                            if (d.y > 0) onZoomIn(origin + first.position) else onZoomOut()
                        }
                    }
                }
                if (fired) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    })
}

private fun distance(a: Offset, b: Offset) = hypot(a.x - b.x, a.y - b.y)

@Composable
fun rememberViewSteps(onZoomIn: (start: Offset) -> Unit, onZoomOut: () -> Unit, vertical: Boolean): Modifier {
    val zoomIn by rememberUpdatedState(onZoomIn)
    val zoomOut by rememberUpdatedState(onZoomOut)
    return remember(vertical) { Modifier.viewSteps({ zoomIn(it) }, { zoomOut() }, vertical) }
}

/**
 * Where each visible day sits on screen, so a gesture can tell which day it started on. Tiles
 * register themselves with [dayTarget]; the same day can be on two pages at once (a month's
 * leading days are the last month's trailing ones), so entries are kept per tile.
 */
class DayTargets {
    private val tiles = HashMap<Any, Pair<LocalDate, Rect>>()

    fun put(tile: Any, day: LocalDate, bounds: Rect) { tiles[tile] = day to bounds }
    fun remove(tile: Any) { tiles.remove(tile) }
    fun at(point: Offset): LocalDate? = tiles.values.firstOrNull { it.second.contains(point) }?.first
}

val LocalDayTargets = staticCompositionLocalOf { DayTargets() }

/** Registers this tile as [day] with the screen's [DayTargets]. */
@Composable
fun Modifier.dayTarget(day: LocalDate): Modifier {
    val targets = LocalDayTargets.current
    val tile = remember { Any() }
    DisposableEffect(tile) { onDispose { targets.remove(tile) } }
    return this.then(Modifier.onGloballyPositioned { targets.put(tile, day, it.boundsInRoot()) })
}

/**
 * One event as a line of text: filled with its colour when it lasts all day (or several), with a
 * coloured mark and its start time otherwise. Multi-day bars lose their rounded ends where they
 * carry on into the neighbouring day, so they read as one bar across the week.
 */
@Composable
fun EventLine(
    e: EventInstance,
    day: LocalDate,
    style: TextStyle,
    modifier: Modifier = Modifier,
    showTime: Boolean = true,
    maxLines: Int = 1,
    compact: Boolean = false,
) {
    val cal = LocalCalColors.current
    val fill = eventFill(e.color, cal.dark)
    val alpha = if (e.declined) 0.5f else 1f
    val title = e.title.ifEmpty { stringResource(R.string.untitled) }
    if (e.allDay || e.multiDay) {
        val continuesLeft = e.firstDay < day
        val continuesRight = e.lastDay > day
        val r = if (compact) 3.dp else 5.dp
        val shape: Shape = RoundedCornerShape(
            topStart = if (continuesLeft) 0.dp else r, bottomStart = if (continuesLeft) 0.dp else r,
            topEnd = if (continuesRight) 0.dp else r, bottomEnd = if (continuesRight) 0.dp else r,
        )
        val label = if (!e.allDay && !continuesLeft && showTime) "${Fmt.minutes(e.startMinute)} $title" else title
        Text(
            label,
            style = style.copy(fontWeight = FontWeight.Bold),
            color = onFill(fill),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            textDecoration = if (e.declined) TextDecoration.LineThrough else null,
            modifier = modifier
                .alpha(alpha)
                .clip(shape)
                .background(if (e.tentative) fill.copy(alpha = 0.55f) else fill)
                .padding(horizontal = if (compact) 3.dp else 5.dp, vertical = if (compact) 0.dp else 1.dp),
        )
    } else {
        Row(modifier.alpha(alpha), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .padding(top = 2.dp)
                    .width(if (compact) 2.5.dp else 3.dp)
                    .height(with(LocalDensity.current) { style.lineHeight.toDp() } - 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (e.tentative) fill.copy(alpha = 0.45f) else fill)
            )
            Spacer(Modifier.width(if (compact) 3.dp else 5.dp))
            val text = if (showTime) "${Fmt.minutes(e.startMinute)}  $title" else title
            Text(
                text,
                style = style,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (e.declined) TextDecoration.LineThrough else null,
            )
        }
    }
}

/** A small filled dot, e.g. for a calendar's colour. */
@Composable
fun ColorDot(color: Color, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}
