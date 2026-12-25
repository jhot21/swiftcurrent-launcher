package me.jhot.swiftcurrent.ui.design

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val SCRIM_ALPHA = 0.6f
private val SHEET_MAX_HEIGHT = 640.dp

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
    content: LazyListScope.() -> Unit,
) {
    SheetFrame(title, onDismiss, action, subtitle) {
        LazyColumn(
            listModifier.weight(1f, fill = false),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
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
    body: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onDismiss)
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
            .then(if (tall) Modifier.windowInsetsPadding(SteadyInsets.statusBars) else Modifier)
            // The keyboard shortens the room the sheet has, outside its own height cap, so a tall keyboard lifts the
            // whole sheet instead of eating the sheet's height. The scrim above stays full screen. It comes before the
            // navigation bar padding below, which then only pads what the keyboard has not already covered.
            .imePadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = minOf(shortest, tallest), max = tallest)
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
                    // No height of its own: it is drawn up into the title's bottom padding and the gap below.
                    Box(Modifier.height(0.dp).wrapContentHeight(Alignment.Top, unbounded = true)) {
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
