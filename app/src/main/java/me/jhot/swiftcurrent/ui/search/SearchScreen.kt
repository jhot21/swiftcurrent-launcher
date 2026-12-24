package me.jhot.swiftcurrent.ui.search

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import me.jhot.swiftcurrent.search.Action
import me.jhot.swiftcurrent.search.Extracted
import me.jhot.swiftcurrent.search.Kind
import me.jhot.swiftcurrent.search.LaunchGate
import me.jhot.swiftcurrent.search.Scope
import me.jhot.swiftcurrent.search.Scopes
import me.jhot.swiftcurrent.search.SearchEngine
import me.jhot.swiftcurrent.search.SearchIndex
import me.jhot.swiftcurrent.search.SearchResult
import me.jhot.swiftcurrent.shortcuts.ShortcutAccess
import me.jhot.swiftcurrent.ui.agenda.ItemGlyph
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.LocalHomeCover
import me.jhot.swiftcurrent.ui.design.RowBounds
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetDrag
import me.jhot.swiftcurrent.ui.design.SheetScaffold
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.gearGlyph
import me.jhot.swiftcurrent.ui.design.swipeRight
import kotlin.math.abs
import kotlin.math.ceil

private val CloseDragThreshold = 96.dp

/** Back plays the way search opens in reverse: a fade and a short drop. */
private val BACK_DROP = 32.dp
private const val BACK_MS = 180

/** The most of the search bar the scope pill may take; a longer name ends in an ellipsis. */
private const val SCOPE_PILL_SHARE = 0.4f

/** A delete key sooner than this after the last erasing is the same held press. Repeats come about every 50 ms. */
private const val KEY_REPEAT_MS = 300L

/**
 * Search over [engine]. Results arrive in the engine's rank order (apps, shortcuts, contacts).
 *
 * Closing: back, or a downward drag the page follows, fading over what is behind it. It is decided
 * on release: past [CloseDragThreshold] or flicked down closes, anything less springs back. The drag
 * counts either on the field area, or on the results only for the part the list could not scroll
 * itself (see [ListPull]), so scrolling through results never closes the screen.
 *
 * [Action.perform] is blocking IPC, so it runs on [dispatcher]; the outcome is handled on the
 * main thread: Launched reports the pick and closes, Failed shows the message here.
 */
@Composable
fun SearchScreen(
    engine: SearchEngine,
    access: ShortcutAccess,
    onClose: () -> Unit,
    contactsDenied: Boolean = false,
    refresh: () -> Unit = {},
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    onOpenSettings: () -> Unit = {},
    // Opens search's own settings page from a button beside the field. Null: no button.
    onSettings: (() -> Unit)? = null,
    // The snapshot test turns the blinking cursor off so the capture is deterministic.
    showCursor: Boolean = true,
    // A swipe to the right on an app result: show that app's menu. Null leaves results with only a tap.
    onResultMenu: ((SearchResult, Rect) -> Unit)? = null,
    // A launch from a result succeeded: the result that owns the action, the action that ran, and the query as typed.
    onPicked: (SearchResult, Action, String) -> Unit = { _, _, _ -> },
    // The owner confirmed hiding one way to reach a contact: the contact's result and the action; the list is asked again once it returns. Null: nothing can be hidden.
    onHideAction: (suspend (SearchResult, Action) -> Unit)? = null,
    // Indexes still loading, and those that failed with nothing to fall back on: their results are missing.
    loadingIndexes: List<SearchIndex> = emptyList(),
    failedIndexes: List<SearchIndex> = emptyList(),
    onRetryIndex: (SearchIndex) -> Unit = {},
    // Shared between openings so each starts on the next hint.
    hintCursor: HintCursor = remember { HintCursor() },
    // Milliseconds on a steady clock, for telling a held key from a new press.
    now: () -> Long = SystemClock::uptimeMillis,
    // Every scope there is, in menu order: the built-in ones and the owner's.
    scopes: List<Scope> = Scopes.all,
    // A swipe down just got far enough that letting go will close, or a shorter flick just closed.
    onCloseArmed: () -> Unit = {},
) {
    // The field holds its own text, so an edit to it (taking a bang out) is part of the keystroke that caused it and
    // the keyboard is never working from text the screen has since replaced.
    val field = rememberTextFieldState()
    // Held as its bang, which is saveable.
    var bang by rememberSaveable { mutableStateOf<String?>(null) }
    val query = field.text.toString()
    // A saved bang whose engine has since gone names nothing, and the search is unscoped.
    val searchScope = bang?.let { Scopes.byBang(it, scopes) }
    // For the callbacks made once, which must see the list as it is now.
    val known by rememberUpdatedState(scopes)
    fun asks(sourceName: String) = searchScope == null || sourceName in searchScope.sources
    // What the list shows, as plain values. Each answer from the engine is a fresh set of objects, equal
    // or not, so the rows are built from these instead: a row whose model is unchanged is skipped.
    var rows by remember { mutableStateOf(emptyList<RowModel>()) }
    // The engine's actual results, for running them. Not state: nothing draws from it.
    val latest = remember { LatestResults() }
    var error by remember { mutableStateOf<String?>(null) }
    // The contact method a long press asked about, until the owner answers; and a count that asks the engine again after a hide.
    var pendingHide by remember { mutableStateOf<Pair<SearchResult, Action>?>(null) }
    var hides by remember { mutableIntStateOf(0) }
    val close by rememberUpdatedState(onClose)
    val picked by rememberUpdatedState(onPicked)
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val threshold = with(LocalDensity.current) { CloseDragThreshold.toPx() }
    val flick = with(LocalDensity.current) { SheetDrag.FLICK.toPx() }
    val armed by rememberUpdatedState(onCloseArmed)
    val drag = remember(scope, threshold, flick) {
        SheetDrag(scope, flick, threshold, onArmed = { armed() }) {
            keyboard?.hide()
            close()
        }
    }
    val listPull = remember(drag) { ListPull(drag) }
    val leaving = remember { Animatable(0f) }
    val drop = with(LocalDensity.current) { BACK_DROP.toPx() }
    // Registered before the menu's and the hide sheet's, so back closes those first.
    BackHandler {
        // Not twice, and not on top of a swipe that is already taking the page away.
        if (drag.lock()) {
            keyboard?.hide()
            scope.launch {
                leaving.animateTo(1f, tween(BACK_MS))
                close()
            }
        }
    }

    var menuOpen by remember { mutableStateOf(false) }
    // Where the menu starts, in the window: what is left below it is the most it may take.
    var barBottom by remember { mutableIntStateOf(0) }
    // Saved, so a rotation shows the same hint rather than moving on as a new opening would.
    var hintIndex by rememberSaveable { mutableIntStateOf(hintCursor.next) }
    LaunchedEffect(hintIndex) { hintCursor.next = hintIndex + 1 }
    // Registered after the one above, so back closes the menu first.
    BackHandler(enabled = menuOpen) { menuOpen = false }

    LaunchedEffect(Unit) {
        refresh()
        focus.requestFocus()
        keyboard?.show()
    }
    // The keyboard would cover the sheet's buttons, so it steps aside while the owner is asked, then comes back.
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(pendingHide) {
        if (pendingHide != null) {
            asked = true
            keyboard?.hide()
        } else if (asked) {
            asked = false
            keyboard?.show()
        }
    }
    // A new keystroke restarts this effect, which cancels the previous collection.
    LaunchedEffect(query, searchScope, hides) {
        val asked = Asked(query, searchScope)
        try {
            engine.results(query, searchScope).collect { found ->
                latest.list = found
                latest.answered = asked
                latest.version++
                val next = found.mapIndexed { index, r -> RowModel.of(r, opensOnEnter = index == 0) }
                // An answer that looks the same as the last one (a source answering again, a keystroke that
                // changes nothing) leaves the list untouched.
                if (next != rows) rows = next
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            latest.list = emptyList()
            latest.answered = asked
            latest.version++
            rows = emptyList()
        }
    }

    val failedText = stringResource(R.string.search_launch_failed)
    // Read by the gate at each launch, which outlives the compositions that change them.
    val currentFailedText by rememberUpdatedState(failedText)
    val io by rememberUpdatedState(dispatcher)
    val gate = remember {
        // The detail is for the log: exception text is not written for the person holding the phone.
        LaunchGate(scope, { io }, { currentFailedText }, { error = it }) { e ->
            android.util.Log.w("SearchScreen", "launching a result failed", e)
        }
    }

    // What is on screen to be answered, read from state so a callback never works from an earlier composition's.
    fun asking() = Asked(field.text.toString(), bang?.let { Scopes.byBang(it, known) })

    // Takes the bang out of [this] and sets its scope.
    fun TextFieldBuffer.take(found: Extracted, onEnter: Boolean) {
        takeOut(found, onEnter)
        bang = found.scope.bang
        error = null
    }

    fun choose(chosen: Scope) {
        bang = chosen.bang
        menuOpen = false
        error = null
    }

    // When text was last erased, by the field or by the delete key. A held key goes on past the end of the text,
    // and must not take the scope with it: only a press after a pause does.
    val erased = remember { LastErase() }

    // Runs inside each edit the keyboard makes. A cursor move is not typing: a bang already in the text is left
    // alone by it.
    val onTyped = remember {
        InputTransformation {
            if (originalText.toString() != asCharSequence().toString()) {
                menuOpen = false
                error = null
                val found = Scopes.extract(asCharSequence().toString(), onEnter = false, known = known)
                if (found != null) take(found, onEnter = false) else if (length < originalText.length) erased.at = now()
            }
        }
    }

    // With text or a scope there, a long press belongs to the field: it selects and pastes.
    val holdOpensMenu = query.isEmpty() && searchScope == null
    val chooseScope = stringResource(R.string.search_scope_choose)

    // The hint only moves while it is on screen.
    if (query.isEmpty() && searchScope == null) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(HINT_MS)
                hintIndex++
            }
        }
    }

    fun clearScope() {
        bang = null
        error = null
    }

    // [owner] is the result whose row the action came from: for a shortcut folded onto a contact, the contact.
    fun run(owner: SearchResult, action: Action) {
        // The query as it stood at the tap.
        val typed = query
        gate.run({ picked(owner, action, typed); close() }) { action.perform() }
    }

    // One pair of callbacks for the life of the screen, so a row's parameters never change just because the
    // screen recomposed. They look the result up when tapped, so they always run the current one.
    val runNow by rememberUpdatedState<(SearchResult, Action) -> Unit>({ r, a -> run(r, a) })
    val onPrimary = remember { { id: String -> latest.list.firstOrNull { it.id == id }?.let { runNow(it, it.primary) }; Unit } }
    LaunchedEffect(latest.version) {
        if (latest.answered == asking()) {
            val pending = latest.pendingEnter
            latest.pendingEnter = null
            if (pending == asking()) latest.list.firstOrNull()?.let { runNow(it, it.primary) }
        }
    }
    val menuNow by rememberUpdatedState(onResultMenu)
    val onMenu = remember { { id: String, bounds: Rect -> latest.list.firstOrNull { it.id == id }?.let { menuNow?.invoke(it, bounds) }; Unit } }
    val onAction = remember {
        { id: String, index: Int ->
            latest.list.firstOrNull { it.id == id }?.let { r -> r.secondary.getOrNull(index)?.let { runNow(r, it) } }
            Unit
        }
    }

    val holdNow by rememberUpdatedState(onHideAction)
    val onHold = remember {
        { id: String, index: Int ->
            latest.list.firstOrNull { it.id == id }?.let { r ->
                // Only a way with its own id can be told apart later, so only that can be hidden.
                r.secondary.getOrNull(index)?.takeIf { it.recentId != null }?.let { pendingHide = r to it }
            }
            Unit
        }
    }

    LocalHomeCover.current.Report(remember { { pageAlpha(drag.offset, threshold, drag.height) * (1f - leaving.value) } })
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { drag.height = it.height.toFloat() }
            // Read here, in the layer, so a drag redraws without recomposing.
            .drawBehind {
                // As in the app list: over a wallpaper the dimming fades where it is while the page moves.
                if (Tokens.wallpaper != null) {
                    val shown = pageAlpha(drag.offset, threshold, drag.height) * (1f - leaving.value)
                    drawRect(Tokens.pageFill(Tokens.background), alpha = shown)
                }
            }
            .graphicsLayer {
                translationY = drag.offset + leaving.value * drop
                alpha = pageAlpha(drag.offset, threshold, drag.height) * (1f - leaving.value)
            }
            .pointerInput(listPull) { watchFinger(listPull) },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .then(if (Tokens.wallpaper != null) Modifier else Modifier.background(Tokens.background))
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = Tokens.pageGutter),
        ) {
            Column(
                Modifier
                    .testTag("search-header")
                    .pointerInput(drag) { dragPage(drag) },
            ) {
                Row(Modifier.padding(top = 16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        BoxWithConstraints(
                            Modifier
                                .testTag("search-bar")
                                .onGloballyPositioned { barBottom = it.boundsInWindow().bottom.toInt() }
                                .clip(Tokens.pillShape)
                                .background(Tokens.card)
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                        ) {
                            val pillWidth = maxWidth * SCOPE_PILL_SHARE
                            if (menuOpen) ScopeMenu(scopes, barBottom, onPick = ::choose, onDismiss = { menuOpen = false })
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                searchScope?.let {
                                    ScopePill(
                                        nameOf(it), onClick = { menuOpen = true }, onClear = ::clearScope,
                                        modifier = Modifier.padding(end = 8.dp).widthIn(max = pillWidth),
                                    )
                                }
                                Box(Modifier.weight(1f)) {
                                    if (query.isEmpty()) {
                                        if (searchScope == null) {
                                            ScopeHint(hintIndex, scopes)
                                        } else {
                                            AppText(stringResource(R.string.search_hint), style = AppType.body, color = Tokens.dimText, maxLines = 1)
                                        }
                                    }
                                    BasicTextField(
                                        state = field,
                                        inputTransformation = onTyped,
                                        lineLimits = TextFieldLineLimits.SingleLine,
                                        textStyle = AppType.body.copy(color = Tokens.text),
                                        cursorBrush = SolidColor(if (showCursor) Tokens.text else Color.Transparent),
                                        // No autocorrect: a keyboard applies it as Search is pressed, and a name turned into another
                                        // word would open a different top result. Gboard ignores the autocorrect flag by itself, so the
                                        // field also says it takes an address.
                                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search),
                                        // The keyboard's Search key opens the top result, the one marked with the enter hint.
                                        onKeyboardAction = {
                                            // A bang at the very end counts now. Alone, it only sets the scope: its list has not been seen.
                                            val found = Scopes.extract(field.text.toString(), onEnter = true, known = known)
                                            if (found != null) field.edit { take(found, onEnter = true) }
                                            if (found == null || found.text.isNotEmpty()) {
                                                // The results on hand answer what is on screen, or what was before: then wait for the right ones.
                                                val wanted = asking()
                                                if (latest.answered == wanted) latest.list.firstOrNull()?.let { run(it, it.primary) } else latest.pendingEnter = wanted
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(focus)
                                            .onPreviewKeyEvent {
                                                if (it.key != Key.Backspace || it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                                val at = now()
                                                val held = erased.at?.let { last -> at - last < KEY_REPEAT_MS } == true
                                                val empty = field.text.isEmpty()
                                                erased.at = at
                                                val clears = empty && searchScope != null && !held
                                                if (clears) clearScope()
                                                clears
                                            }
                                            // A long press cannot be done with TalkBack on the layer over the bar, so it is offered here.
                                            .semantics {
                                                if (holdOpensMenu) {
                                                    customActions = listOf(CustomAccessibilityAction(chooseScope) { menuOpen = true; true })
                                                }
                                            }
                                            .testTag("search-field"),
                                    )
                                }
                            }
                        }
                        // While there is nothing to select or paste over, this layer takes the bar's touches, so the field
                        // never sees a long press: it would raise its own toolbar over the menu.
                        if (holdOpensMenu) {
                            Box(
                                Modifier.matchParentSize().pointerInput(Unit) {
                                    tapOrHold(
                                        onHold = { menuOpen = true },
                                        onTap = {
                                            focus.requestFocus()
                                            keyboard?.show()
                                        },
                                    )
                                },
                            )
                        }
                    }
                    if (onSettings != null) SettingsButton(onSettings)
                }
                error?.let {
                    AppText(
                        it, style = AppType.caption, color = Tokens.text,
                        modifier = Modifier.padding(start = 20.dp, top = 8.dp).testTag("search-error"),
                    )
                }
                if (access == ShortcutAccess.NotDefaultHome && asks(SearchIndex.Shortcuts.name)) {
                    AppText(
                        stringResource(R.string.search_shortcuts_banner), style = AppType.caption, color = Tokens.dimText,
                        modifier = Modifier.padding(start = 20.dp, top = 8.dp).testTag("shortcuts-banner"),
                    )
                }
                if (contactsDenied && asks(SearchIndex.Contacts.name)) {
                    Row(Modifier.padding(start = 20.dp, top = 8.dp).testTag("contacts-prompt"), verticalAlignment = Alignment.CenterVertically) {
                        AppText(stringResource(R.string.search_contacts_prompt), style = AppType.caption, color = Tokens.dimText)
                        AppText(
                            stringResource(R.string.search_contacts_grant), style = AppType.caption, color = Tokens.text,
                            modifier = Modifier.clickable(onClick = onOpenSettings).padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            LazyColumn(
                Modifier.fillMaxSize().padding(top = 8.dp).nestedScroll(listPull).testTag("search-results"),
                verticalArrangement = Arrangement.Top,
            ) {
                items(rows, key = { it.id }) { row -> ResultRow(row, onPrimary, onAction, onHold.takeIf { holdNow != null }, onMenu.takeIf { menuNow != null }) }
                // Below the results, so nothing above it moves when it goes.
                if (query.isNotBlank()) {
                    // An index is named as its source is.
                    val loading = loadingIndexes.filter { asks(it.name) }
                    if (loading.isNotEmpty()) item(key = "index-loading") { LoadingNote(loading) }
                    items(failedIndexes.filter { asks(it.name) }, key = { "index-failed-$it" }) { index -> FailedNote(index) { onRetryIndex(index) } }
                }
            }
        }

        // Under the menu's window and over everything else: a tap outside the menu closes it and does nothing more.
        // The menu does not close itself on outside touches, or a tap on the pill would close and reopen it.
        if (menuOpen) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { menuOpen = false } })

        pendingHide?.let { (owner, action) ->
            val hideTitle = stringResource(R.string.search_hide_title)
            SheetScaffold(title = hideTitle, onDismiss = { pendingHide = null }) {
                AppText(
                    stringResource(R.string.search_hide_body, action.label, owner.label), AppType.body,
                    modifier = Modifier.testTag("hide-dialog"),
                )
                SheetCard(
                    icon = { ItemGlyph(EventMenuIcon.HIDE) }, title = stringResource(R.string.search_hide_yes),
                    modifier = Modifier.testTag("hide-yes"),
                    onClick = { pendingHide = null; scope.launch { holdNow?.invoke(owner, action); hides++ } },
                )
                SheetCard(icon = null, title = stringResource(R.string.search_hide_no), modifier = Modifier.testTag("hide-no"), onClick = { pendingHide = null })
            }
        }
    }
}

/** A cancelled gesture arrives as a lift somebody has already taken. */
private fun PointerInputChange.cancelled() = !pressed && isConsumed

/** Tells [pull] when a finger is on the screen, without taking anything from whoever is under it. */
private suspend fun PointerInputScope.watchFinger(pull: ListPull) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    pull.onFingerDown()
    var changes: List<PointerInputChange>
    do {
        changes = awaitPointerEvent(PointerEventPass.Initial).changes
    } while (changes.any { it.pressed })
    pull.onFingerUp(cancelled = changes.any { it.cancelled() })
}

/**
 * Drags the page by the header. It watches on the Initial pass and takes nothing until the movement
 * is clearly downward, so the field keeps its taps and its sideways drags.
 */
private suspend fun PointerInputScope.dragPage(drag: SheetDrag) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    val velocity = VelocityTracker().apply { addPointerInputChange(down) }
    val slop = viewConfiguration.touchSlop
    var total = Offset.Zero
    var ours = false
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
        if (change == null || change.cancelled()) {
            if (ours) drag.cancel()
            break
        }
        velocity.addPointerInputChange(change)
        if (!change.pressed) {
            if (ours) {
                change.consume()
                drag.release(velocity.calculateVelocity().y)
            }
            break
        }
        val moved = change.positionChange()
        if (ours) {
            drag.dragBy(moved.y)
            change.consume()
            continue
        }
        // Held still this long it was a long press (the scope menu, or selecting text), and what follows is not a swipe.
        if (change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) break
        total += moved
        if (abs(total.x) > slop && abs(total.x) >= abs(total.y)) break
        if (total.y > slop && total.y > abs(total.x)) {
            ours = true
            drag.grab()
            drag.dragBy(total.y)
            change.consume()
        }
    }
}

/** [onTap] for a press let go in time, [onHold] for one held still; a press that moves is neither. */
private suspend fun PointerInputScope.tapOrHold(onTap: () -> Unit, onHold: () -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    var tapped = false
    val decided = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                tapped = true
                break
            }
            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
        }
    }
    if (tapped) onTap()
    if (decided == null) {
        onHold()
        do {
            val event = awaitPointerEvent()
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}

@StringRes
private fun nameOf(index: SearchIndex) = when (index) {
    SearchIndex.Apps -> R.string.search_index_apps
    SearchIndex.Shortcuts -> R.string.search_index_shortcuts
    SearchIndex.Contacts -> R.string.search_index_contacts
    SearchIndex.Events -> R.string.search_index_events
}

@Composable
private fun LoadingNote(indexes: List<SearchIndex>) {
    val names = indexes.map { stringResource(nameOf(it)) }
    val list = if (names.size == 1) names.single() else {
        stringResource(R.string.search_list_last, names.dropLast(1).joinToString(stringResource(R.string.search_list_separator)), names.last())
    }
    AppText(
        stringResource(R.string.search_loading, list), style = AppType.caption, color = Tokens.dimText,
        modifier = Modifier.padding(start = 20.dp, top = 12.dp).testTag("search-loading"),
    )
}

@Composable
private fun FailedNote(index: SearchIndex, onRetry: () -> Unit) {
    val name = stringResource(nameOf(index))
    AppText(
        stringResource(R.string.search_load_failed, name), style = AppType.caption, color = Tokens.dimText,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.search_retry_action, name), onClick = onRetry)
            .padding(start = 20.dp, top = 12.dp, bottom = 12.dp),
    )
}

/** One question to the engine: the same text under another scope is another question. */
private data class Asked(val text: String, val scope: Scope?)

/** When something was last erased from the field; null until something is. */
private class LastErase {
    var at: Long? = null
}

/** The engine's latest answer, kept to run results from, and which question it answered. */
private class LatestResults {
    var list: List<SearchResult> = emptyList()
    var answered = Asked("", null)

    /** What the owner pressed the keyboard's Search key for before its answer had arrived. */
    var pendingEnter: Asked? = null

    /** Bumped on every answer, so something can wait for the next one. */
    var version by mutableIntStateOf(0)
}

/**
 * What a result row shows, as plain values: equal when nothing visible changed, which is what lets
 * Compose skip the row. [actions] are the labels of the ways to reach a contact, only on the top
 * result; they are run by position through [LatestResults]. [hideable] says, by the same position,
 * which of them can be hidden: only an action with a recent id can.
 */
@Immutable
private data class RowModel(
    val id: String,
    val label: String,
    val badge: String?,
    val actions: List<String>,
    val hideable: List<Boolean>,
    /** An event's second line and whether it repeats; only on the top result, like [actions]. */
    val detail: String?,
    /** The calendar named before [detail]; it gives way (ellipsis) when long, so the date never does. */
    val calendar: String?,
    val recurring: Boolean,
    val opensOnEnter: Boolean,
    /** An app result has a menu (its shortcuts) a swipe to the right shows. */
    val hasMenu: Boolean,
    /** The part of [label] between its quotes, which alone gives way when the line is too long. */
    val quoted: String?,
) {
    companion object {
        fun of(r: SearchResult, opensOnEnter: Boolean) = RowModel(
            id = r.id,
            // An event past the top row names its calendar before its title, so a long title cannot hide it.
            label = if (!opensOnEnter && r.prefix != null) "${r.prefix}: ${r.label}" else r.label,
            badge = r.badge,
            actions = if (opensOnEnter) r.secondary.map { it.label } else emptyList(),
            hideable = if (opensOnEnter) r.secondary.map { it.recentId != null } else emptyList(),
            detail = if (opensOnEnter) r.detail else null,
            calendar = if (opensOnEnter && r.detail != null) r.prefix else null,
            recurring = opensOnEnter && r.recurring,
            opensOnEnter = opensOnEnter,
            hasMenu = r.kind == Kind.App,
            quoted = r.quoted,
        )
    }
}

/** Removes [found]'s bangs, and the outer spaces its text does without; the cursor stays by the same letters. */
private fun TextFieldBuffer.takeOut(found: Extracted, onEnter: Boolean) {
    found.bangs.asReversed().forEach { replace(it.first, it.last + 1, "") }
    val leading = length - asCharSequence().trimStart().length
    if (leading > 0) replace(0, leading, "")
    if (onEnter) {
        val kept = asCharSequence().trimEnd().length
        if (kept < length) replace(kept, length, "")
    }
}

/** One line whose quoted middle ends in an ellipsis when long, so the words around it, closing quote included, stay. */
@Composable
private fun QuotedLabel(label: String, quoteAt: Int, quoteLength: Int) {
    Row {
        AppText(label.substring(0, quoteAt), style = AppType.body, maxLines = 1, modifier = Modifier.testTag("web-lead"))
        CutText(label.substring(quoteAt, quoteAt + quoteLength), Modifier.weight(1f, fill = false).testTag("web-quoted"))
        AppText(label.substring(quoteAt + quoteLength), style = AppType.body, maxLines = 1, modifier = Modifier.testTag("web-tail"))
    }
}

/**
 * One line that ends in an ellipsis and is no wider than what it then shows. Cut text otherwise keeps all the
 * width it was offered, leaving a gap before whatever follows it.
 */
@Composable
private fun CutText(text: String, modifier: Modifier = Modifier) {
    // Set while the text is measured and read straight after, so a plain holder will do.
    val shown = remember { FloatArray(1) }
    BasicText(
        text,
        modifier.layout { measurable, constraints ->
            val placed = measurable.measure(constraints)
            val width = if (shown[0] > 0f) minOf(ceil(shown[0]).toInt(), placed.width) else placed.width
            layout(width, placed.height) { placed.place(0, 0) }
        },
        style = AppType.body.copy(color = Tokens.text),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        // Right-to-left text sits at the far side, so its width is left as it is.
        onTextLayout = { shown[0] = if (it.isLineEllipsized(0) && it.getLineLeft(0) == 0f) it.getLineRight(0) else 0f },
    )
}

/** Marks an event that repeats; its words for a screen reader come from a string resource. */
private const val REPEAT_MARK = "\u21bb"

/** Between an event's calendar and its date, as in Home's agenda line. */
private const val DETAIL_SEPARATOR = " \u00b7 "

/** A top result shows this many actions; the rest are behind "More". */
private const val ACTION_CAP = 6

/** An action (an event's address can be long) never grows past this, so it ends in an ellipsis instead of wrapping. */
private val ACTION_MAX_WIDTH = 280.dp

/** Told each time a result row's body runs, so a test can see which rows a keystroke re-rendered. Null (nothing) in the app. */
internal val LocalRowRenders = staticCompositionLocalOf<(() -> Unit)?> { null }

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ResultRow(row: RowModel, onPrimary: (String) -> Unit, onAction: (String, Int) -> Unit, onHold: ((String, Int) -> Unit)?, onMenu: ((String, Rect) -> Unit)?) {
    val bounds = remember { RowBounds() }
    val renders = LocalRowRenders.current
    if (renders != null) androidx.compose.runtime.SideEffect { renders() }
    val showMenuLabel = stringResource(R.string.search_show_menu)
    val hideLabel = stringResource(R.string.search_hide_action)
    val repeatsLabel = stringResource(R.string.search_event_repeats)
    val moreLabel = stringResource(R.string.search_more_actions)
    Column(
        Modifier
            .fillMaxWidth()
            .testTag("result-${row.id}")
            .onGloballyPositioned(bounds::track)
            .clickable { onPrimary(row.id) }
            .then(if (row.hasMenu && onMenu != null) Modifier.swipeRight { onMenu(row.id, bounds.now()) }.menuAction(showMenuLabel) { onMenu(row.id, bounds.now()) } else Modifier)
            .padding(top = 12.dp, bottom = if (row.actions.isNotEmpty()) 4.dp else 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val quoteAt = row.quoted?.let(row.label::lastIndexOf) ?: -1
                if (quoteAt < 0) {
                    AppText(row.label, style = AppType.body, color = Tokens.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    QuotedLabel(row.label, quoteAt, row.quoted.orEmpty().length)
                }
                row.badge?.let {
                    AppText(it, style = AppType.caption, color = Tokens.dimText)
                }
                row.detail?.let { detail ->
                    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        row.calendar?.let { calendar ->
                            AppText(
                                calendar, style = AppType.caption, color = Tokens.dimText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false).testTag("calendar-${row.id}"),
                            )
                            AppText(DETAIL_SEPARATOR, style = AppType.caption, color = Tokens.dimText)
                        }
                        // Never given less room than it needs: only the calendar's name above is allowed to shrink.
                        AppText(detail, style = AppType.caption, color = Tokens.dimText, maxLines = 1, modifier = Modifier.testTag("detail-${row.id}"))
                        if (row.recurring) {
                            AppText(
                                REPEAT_MARK, style = AppType.caption, color = Tokens.dimText,
                                modifier = Modifier.padding(start = 6.dp).testTag("repeats-${row.id}").semantics { contentDescription = repeatsLabel },
                            )
                        }
                    }
                }
            }
            // Quiet cue for what the keyboard's Search key will launch.
            if (row.opensOnEnter) {
                AppText(stringResource(R.string.search_enter_hint), style = AppType.body, color = Tokens.dimText, modifier = Modifier.testTag("enter-hint").padding(horizontal = 10.dp))
            }
        }
        // Only the top result spells out how to reach it: with several people matching, one line each
        // keeps them easy to tell apart. A contact's actions get their own line, so a long name keeps its width.
        if (row.actions.isNotEmpty()) {
            // A contact with many numbers and apps would fill the screen, so the rest wait behind "More".
            var expanded by remember(row.id) { mutableStateOf(false) }
            val capped = !expanded && row.actions.size > ACTION_CAP
            FlowRow(Modifier.testTag("actions-${row.id}")) {
                row.actions.forEachIndexed { index, label ->
                    if (capped && index >= ACTION_CAP) return@forEachIndexed
                    AppText(
                        label, style = AppType.label, color = Tokens.dimText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = ACTION_MAX_WIDTH)
                            .testTag("action-${row.id}-$label")
                            .combinedClickable(
                                onLongClick = onHold?.let { hold -> { hold(row.id, index) } },
                                // The hold handler stays on every action so a long press cannot fall through to a tap, but only a hideable one acts on it.
                                hapticFeedbackEnabled = row.hideable.getOrElse(index) { false },
                                onClick = { onAction(row.id, index) },
                            )
                            // Offered only where hiding works: an event's location has no recent id, so hiding it does nothing.
                            .then(if (onHold != null && row.hideable[index]) Modifier.semantics { customActions = listOf(CustomAccessibilityAction(hideLabel) { onHold(row.id, index); true }) } else Modifier)
                            .padding(end = 20.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
                if (capped) {
                    AppText(
                        moreLabel, style = AppType.label, color = Tokens.dimText, maxLines = 1,
                        modifier = Modifier
                            .testTag("more-actions-${row.id}")
                            .clickable(role = Role.Button) { expanded = true }
                            .padding(end = 20.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
            }
        }
    }
}

/** A long press and a swipe are not discoverable, so the same thing is offered as an accessibility action. */
private fun Modifier.menuAction(label: String, action: () -> Unit): Modifier =
    semantics { customActions = listOf(CustomAccessibilityAction(label) { action(); true }) }

/** A cog beside the field that opens search's settings; its touch area is a full 48dp even though the ring is small. */
@Composable
private fun SettingsButton(onClick: () -> Unit) {
    val label = stringResource(R.string.search_settings)
    Box(
        Modifier.size(48.dp).testTag("search-settings")
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Spacer(Modifier.size(24.dp).gearGlyph(Tokens.dimText, 1.5.dp))
    }
}
