package me.jhot.swiftcurrent.ui.design

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

private const val SCRIM_ALPHA = 0.6f
private val SHEET_MAX_HEIGHT = 640.dp

/** How much of the subtitle fits in the room below the title; anything taller takes height of its own. */
private val SUBTITLE_ROOM = 20.dp

/** How long an opened item's size has to hold still before the list is scrolled to it again, and for how long. */
private const val REVEAL_SETTLE_MILLIS = 80L
private const val REVEAL_WATCH_MILLIS = 1_000L

/** The list item to bring to the top of an expanded sheet: its lazy [key] and where it is now. */
data class SheetReveal(val key: String, val index: Int)

/**
 * Bottom sheet with a scrim: large top radius, large light title, content below. Tapping the
 * scrim or pressing back calls [onDismiss], so closing always lands on the screen underneath.
 * The handle and title stay in place and only [content] scrolls, whatever its length.
 */
@Composable
fun SheetScaffold(
    title: String,
    onDismiss: () -> Unit,
    /** A control at the end of the title row, such as an add button. */
    action: (@Composable () -> Unit)? = null,
    /** A dim line under the title. It sits in the space already there, so nothing below moves. */
    subtitle: String? = null,
    /** Stays put between the title and the content, such as a search field. */
    header: (@Composable ColumnScope.() -> Unit)? = null,
    /**
     * For a long list that gets filtered: the sheet may reach the status bar, and never gets shorter while open,
     * so what is pinned at its top does not move as the list narrows.
     */
    tall: Boolean = false,
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    SheetFrame(title, onDismiss, action, subtitle, tall) {
        header?.invoke(this)
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/**
 * A [SheetScaffold] whose body is a lazy list, for a sheet with so many rows that composing them all when it opens
 * drops frames. Only the rows in view are composed. The body is capped like the scrolling one and the handle and
 * title stay in place.
 */
@Composable
fun LazySheetScaffold(
    title: String,
    onDismiss: () -> Unit,
    action: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    listState: LazyListState = rememberLazyListState(),
    listModifier: Modifier = Modifier,
    /**
     * Null for a sheet that never expands. True fills the window below the status bar, past the usual height cap and
     * over the pushed-up clock; the change is animated.
     */
    expanded: Boolean? = null,
    reveal: SheetReveal? = null,
    /** An item to leave wholly in view as the sheet gets shorter again. */
    keep: SheetReveal? = null,
    /** What Back does instead of [onDismiss]. */
    onBack: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    // How tall each opened item was before it opened, which is how tall it will be once closed again.
    val closedSizes = remember { mutableMapOf<String, Int>() }
    Reveal(reveal, listState, closedSizes)
    KeepInView(keep, listState, closedSizes)
    SheetFrame(title, onDismiss, action, subtitle, expanded = expanded, onBack = onBack) {
        LazyColumn(
            listModifier.weight(1f, fill = false),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/**
 * Takes [reveal] to the top of the list as it opens. Each frame puts the item itself a little nearer the top, rather
 * than scrolling by a distance, so whatever is collapsing above it cannot add to the movement and carry it past. The
 * spring is the one a row resizes with, so closing, opening and scrolling read as one motion. An item that grows late,
 * as a graph that was still loading does, is scrolled to again.
 */
@Composable
private fun Reveal(reveal: SheetReveal?, listState: LazyListState, closedSizes: MutableMap<String, Int>) {
    // Keyed on the item alone: a refresh that moves it must not scroll again, but the scroll uses where it is now.
    val current by rememberUpdatedState(reveal)
    LaunchedEffect(reveal?.key) {
        val key = current?.key ?: return@LaunchedEffect
        // Read before the item has been measured open.
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        if (item == null) {
            listState.animateScrollToItem(current?.index ?: return@LaunchedEffect)
        } else {
            closedSizes[key] = item.size
            listState.glide(item.offset, 0) { current?.index }
        }
        withTimeoutOrNull(REVEAL_WATCH_MILLIS) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.size }
                .distinctUntilChanged()
                .collectLatest {
                    delay(REVEAL_SETTLE_MILLIS)
                    current?.let { listState.animateScrollToItem(it.index) }
                }
        }
    }
}

/**
 * Leaves all of [keep] in view as it closes and the sheet gets shorter again: it glides to where its closed size fits,
 * in step with both.
 */
@Composable
private fun KeepInView(keep: SheetReveal?, listState: LazyListState, closedSizes: Map<String, Int>) {
    val current by rememberUpdatedState(keep)
    LaunchedEffect(keep?.key) {
        val key = current?.key ?: return@LaunchedEffect
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        val from = item?.offset
        // The list takes its new height on the next frame, ahead of the sheet's surface, which animates to it.
        withFrameNanos {}
        if (from == null) {
            listState.animateScrollToItem(current?.index ?: return@LaunchedEffect)
        } else {
            val room = listState.layoutInfo.viewportSize.height - (closedSizes[key] ?: item.size)
            val to = from.coerceIn(0, room.coerceAtLeast(0))
            if (to != from) listState.glide(from, to) { current?.index }
        }
    }
}

/**
 * Puts the item at [index] at [from] and then a little nearer [to] on each frame, with the spring a row resizes with.
 * A finger on the list takes over.
 */
private suspend fun LazyListState.glide(from: Int, to: Int, index: () -> Int?) {
    animate(from.toFloat(), to.toFloat(), animationSpec = spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 1f)) { top, _ ->
        if (isScrollInProgress) throw CancellationException()
        index()?.let { requestScrollToItem(it, -top.roundToInt()) }
    }
}

/** The scrim, the sheet's surface, the drag handle and the title; [body] fills what is below them. */
@Composable
private fun SheetFrame(
    title: String,
    onDismiss: () -> Unit,
    action: (@Composable () -> Unit)?,
    subtitle: String?,
    tall: Boolean = false,
    expanded: Boolean? = null,
    onBack: (() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack ?: onDismiss)
    val drag = rememberSheetDrag(onDismiss)
    // Under a pushed-up clock the sheet may not reach as high. Taken from the whole window, not from the room
    // left here, so the keyboard still lifts the sheet rather than shrinking it.
    val push = LocalSheetPush.current
    val ceiling = push?.ceilingPx ?: 0f
    val cap = if (tall) Dp.Infinity else SHEET_MAX_HEIGHT
    val tallest = if (push == null || ceiling <= 0f) {
        cap
    } else {
        with(LocalDensity.current) { minOf(cap, (push.windowHeightPx - ceiling).toDp()) }
    }
    // The most a tall sheet has measured, in pixels; the keyboard can still squeeze it below this.
    var held by remember { mutableIntStateOf(0) }
    val shortest = with(LocalDensity.current) { held.toDp() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = SCRIM_ALPHA * drag.scrimAlpha))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .then(if (tall || expanded == true) Modifier.windowInsetsPadding(SteadyInsets.statusBars) else Modifier)
            // The keyboard shortens the room the sheet has, outside its own height cap, so a tall keyboard lifts the
            // whole sheet instead of eating the sheet's height. The scrim above stays full screen. It comes before the
            // navigation bar padding below, which then only pads what the keyboard has not already covered.
            .imePadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .sheetOffset(drag)
                .reportSheetTop(drag)
                .testTag("sheet-surface")
                .onSizeChanged {
                    drag.height = it.height.toFloat()
                    if (tall) held = maxOf(held, it.height)
                }
                // Swallow taps so touches on the sheet itself never reach the scrim.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .background(Tokens.sheet, Tokens.sheetShape)
                // After the background, so the sheet's fill follows the animated height.
                .then(if (expanded != null) Modifier.animateContentSize() else Modifier)
                .then(if (expanded == true) Modifier.fillMaxHeight() else Modifier.heightIn(minOf(shortest, tallest), tallest))
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Dragging the handle or the title down closes the sheet, as a bottom sheet is expected to.
            Column(Modifier.dragSheet(drag)) {
                SheetHandle()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    AppText(title, AppType.title, Modifier.weight(1f).padding(top = 20.dp, bottom = 12.dp, start = 4.dp))
                    action?.invoke()
                }
                if (subtitle != null) {
                    // Drawn up into the title's bottom padding and the gap below, taking height only for what overflows.
                    Box(
                        Modifier.layout { measurable, constraints ->
                            val text = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                            val overflow = (text.height - SUBTITLE_ROOM.roundToPx()).coerceAtLeast(0)
                            layout(text.width, overflow) { text.place(0, 0) }
                        },
                    ) {
                        AppText(subtitle, AppType.label, Modifier.offset(y = (-12).dp).padding(start = 4.dp), color = Tokens.dimText)
                    }
                }
            }
            body()
        }
    }
}

/** The small bar at the top of every bottom sheet: it says "this is a sheet" and that a drag down closes it. */
@Composable
fun SheetHandle(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(width = 40.dp, height = 4.dp).testTag("sheet-handle")
                .background(Tokens.dimText.copy(alpha = 0.5f), CircleShape),
        )
    }
}

/** A sheet row: dark-grey rounded card with a circular grey icon chip. */
@Composable
fun SheetCard(
    icon: (@Composable () -> Unit)?,
    title: String,
    description: String? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** Right-hand control, such as a switch. */
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Tokens.card, Tokens.cardShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (icon != null) {
            Box(
                Modifier.size(44.dp).background(Tokens.dimText.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { icon() }
        }
        Column(Modifier.weight(1f)) {
            AppText(title, AppType.body)
            if (description != null) AppText(description, AppType.label, color = Tokens.dimText)
        }
        if (trailing != null) trailing()
    }
}
