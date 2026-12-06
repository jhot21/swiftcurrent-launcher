package me.jhot.swiftcurrent.clock.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.Problem
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.gearGlyph
import me.jhot.swiftcurrent.ui.design.plusGlyph

/**
 * A message at the foot of the list, as Clock's snackbar: "Alarm set for ... from now.", or "Alarm deleted" with Undo.
 * [serial] tells two equal messages apart, so each one shows for its full time.
 */
data class AlarmSnack(val text: String, val serial: Int, val action: String? = null, val onAction: (() -> Unit)? = null)

/**
 * The alarm list over Home, laid out as Clock's: a toolbar with the title and a menu, one large card per alarm, a
 * square + button that adds one, and a snackbar above it. Back closes it. The logic is all in [AlarmsPresenter].
 * [onSettings] null leaves the menu out. [problems] show as a warning card above the cards ([HealthBanner]).
 */
@Composable
fun AlarmListScreen(
    cards: List<AlarmCard>,
    formats: AlarmFormats,
    onToggle: (id: Long, on: Boolean) -> Unit,
    onOpen: (id: Long) -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit,
    onDismissUpcoming: (AlarmCard) -> Unit = {},
    snack: AlarmSnack? = null,
    onSnackGone: () -> Unit = {},
    onSettings: (() -> Unit)? = null,
    problems: List<Problem> = emptyList(),
    allowNotifications: Boolean = true,
    onFix: (Problem) -> Unit = {},
) {
    BackHandler(onBack = onClose)
    val list = rememberLazyListState()
    val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 } }
    var menu by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxSize().testTag("alarms").background(AlarmLook.background),
    ) {
        TouchShield()
        Column(Modifier.fillMaxSize()) {
            // The toolbar takes a lighter grey once the cards scroll under it, as Clock's does.
            Row(
                Modifier.fillMaxWidth().background(if (scrolled) AlarmLook.cardOff else AlarmLook.background)
                    .windowInsetsPadding(WindowInsets.statusBars).height(64.dp).padding(start = 24.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppText(stringResource(R.string.alarms_title), AppType.toolbar, Modifier.weight(1f))
                if (onSettings != null) {
                    val more = stringResource(R.string.alarm_more)
                    Box(
                        Modifier.size(48.dp).testTag("alarm-menu").semantics { contentDescription = more }
                            .clip(CircleShape).clickable(role = Role.Button) { menu = true },
                        contentAlignment = Alignment.Center,
                    ) { AlarmIcon(Tokens.text) { moreDots(it) } }
                }
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                state = list,
                // Room under the last card for the + button, so every switch can be scrolled clear of it.
                contentPadding = PaddingValues(start = AlarmLook.side, end = AlarmLook.side, bottom = AlarmLook.fabSize + 48.dp),
                verticalArrangement = Arrangement.spacedBy(AlarmLook.cardGap),
            ) {
                // Above the cards, scrolling with them: what keeps alarms from ringing, as a card of its own.
                if (problems.isNotEmpty()) {
                    item(key = "health") { HealthBanner(problems, allowNotifications, onFix) }
                }
                items(cards, key = { it.alarm.id }) { card ->
                    AlarmCardView(
                        card, formats,
                        onToggle = { onToggle(card.alarm.id, it) },
                        onOpen = { onOpen(card.alarm.id) },
                        onDismiss = { onDismissUpcoming(card) },
                    )
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 16.dp),
            horizontalAlignment = Alignment.End,
        ) {
            AlarmSnackbar(snack, onSnackGone)
            Spacer(Modifier.height(16.dp))
            val add = stringResource(R.string.alarm_add)
            Box(
                Modifier.padding(end = AlarmLook.side).size(AlarmLook.fabSize).testTag("alarm-add")
                    .semantics { contentDescription = add }
                    .clip(AlarmLook.fabShape)
                    .background(AlarmLook.accent)
                    .clickable(role = Role.Button, onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(24.dp).plusGlyph(AlarmLook.onAccent, 2.dp))
            }
        }
        if (menu && onSettings != null) {
            OverflowMenu(onDismiss = { menu = false }) {
                menu = false
                onSettings()
            }
        }
    }
}

/** Clock's snackbar: a pill near the foot of the screen, the text and an optional action; it goes after a while. */
@Composable
private fun AlarmSnackbar(snack: AlarmSnack?, onGone: () -> Unit) {
    val gone by rememberUpdatedState(onGone)
    // Kept while it slides away, so the text does not vanish before the bar does.
    var last by remember { mutableStateOf(snack) }
    if (snack != null) last = snack
    // The bar still takes taps while it fades out, so each message's action runs once: a double tap on Undo would
    // otherwise add the alarm back twice.
    var acted by remember { mutableIntStateOf(-1) }
    LaunchedEffect(snack?.serial) {
        if (snack == null) return@LaunchedEffect
        delay(SNACK_MS)
        gone()
    }
    AnimatedVisibility(
        snack != null,
        Modifier.fillMaxWidth(),
        enter = slideInVertically(tween(250)) { it },
        exit = fadeOut(tween(150)),
    ) {
        val shown = last ?: return@AnimatedVisibility
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = 48.dp).testTag("alarm-snackbar")
                .background(AlarmLook.snackbar, RoundedCornerShape(24.dp))
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppText(shown.text, AppType.label, Modifier.weight(1f).testTag("alarm-snackbar-text").padding(vertical = 14.dp), color = Tokens.text)
            val action = shown.action
            if (action != null) {
                AppText(
                    action, AppType.label,
                    Modifier.testTag("alarm-snackbar-action").clickable(role = Role.Button) {
                        if (acted == shown.serial) return@clickable
                        acted = shown.serial
                        shown.onAction?.invoke()
                        gone()
                    }.padding(horizontal = 12.dp, vertical = 14.dp),
                    color = AlarmLook.accent,
                )
            }
        }
    }
}

private const val SNACK_MS = 5_000L

/**
 * Keeps touches from reaching what is under a full-screen page (Home). A sibling behind the content rather than a
 * click on the page itself, which would merge every plain text on the page into one node for accessibility tools.
 */
@Composable
internal fun BoxScope.TouchShield() {
    Spacer(
        Modifier.matchParentSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .clearAndSetSemantics {},
    )
}

/** The toolbar's menu, as Clock's (ref 14a): a rounded card at the top right; a tap outside closes it. */
@Composable
private fun OverflowMenu(onDismiss: () -> Unit, onSettings: () -> Unit) {
    BackHandler(onBack = onDismiss)
    Box(
        Modifier.fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    ) {
        Column(
            // Below the toolbar's button, as Clock's (ref 14a): the status bar's own height, read raw since the inset is
            // already used up above this, then 56dp.
            Modifier.align(Alignment.TopEnd).padding(WindowInsets.statusBars.asPaddingValues())
                .padding(top = 56.dp, end = 12.dp).widthIn(min = 196.dp)
                .background(AlarmLook.snackbar, RoundedCornerShape(28.dp)).padding(vertical = 8.dp),
        ) {
            Row(
                Modifier.widthIn(min = 196.dp).heightIn(min = 48.dp).testTag("alarm-menu-settings")
                    .clickable(onClick = onSettings).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp).gearGlyph(Tokens.text, 2.dp))
                AppText(stringResource(R.string.alarm_settings), AppType.body, Modifier.padding(start = 16.dp, end = 24.dp))
            }
        }
    }
}
