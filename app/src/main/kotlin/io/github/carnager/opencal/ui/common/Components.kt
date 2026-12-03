package io.github.carnager.opencal.ui.common

import androidx.compose.foundation.background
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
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

/**
 * Calls [onUp] or [onDown] for a clearly vertical swipe of one finger. Sideways swipes are left to
 * the pager below; once a swipe has fired, the rest of it is kept from the views below so it
 * can't also tap or turn a page.
 */
@Composable
fun Modifier.verticalSwipe(enabled: Boolean, onUp: () -> Unit, onDown: () -> Unit): Modifier {
    if (!enabled) return this
    val up by rememberUpdatedState(onUp)
    val down by rememberUpdatedState(onDown)
    return this.then(Modifier.pointerInput(Unit) {
        val distance = 56.dp.toPx()
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var fired = false
            var multi = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.filter { it.pressed }
                if (pressed.size > 1) multi = true
                if (!fired && !multi) {
                    val change = event.changes.firstOrNull { it.id == first.id }
                    if (change != null) {
                        val d = change.position - first.position
                        // Mostly up or down, and far enough to be meant.
                        if (abs(d.y) > distance && abs(d.y) > 2f * abs(d.x)) {
                            fired = true
                            if (d.y < 0) up() else down()
                        }
                    }
                }
                if (fired) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    })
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
