package me.jhot.swiftcurrent.clock.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.plusGlyph

/**
 * The alarm list over Home: a title, one card per alarm and a button that adds one. Back closes it. Plain until it is
 * restyled to Clock; the logic is all in [AlarmsPresenter].
 */
@Composable
fun AlarmListScreen(
    cards: List<AlarmCard>,
    formats: AlarmFormats,
    onToggle: (id: Long, on: Boolean) -> Unit,
    onOpen: (id: Long) -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    Box(
        Modifier.fillMaxSize().testTag("alarms").background(Tokens.black)
            // Nothing below (Home) may be touched through the list.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { AppText(stringResource(R.string.alarms_title), AppType.title, Modifier.padding(start = 8.dp, top = 16.dp, bottom = 16.dp)) }
            items(cards, key = { it.alarm.id }) { card ->
                AlarmCardView(card, formats, onToggle = { onToggle(card.alarm.id, it) }, onOpen = { onOpen(card.alarm.id) })
            }
        }
        val add = stringResource(R.string.alarm_add)
        Box(
            Modifier.align(Alignment.BottomEnd).padding(16.dp).size(72.dp).testTag("alarm-add")
                .semantics { contentDescription = add }
                .background(Tokens.dot, Tokens.cardShape)
                .clickable(role = Role.Button, onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(24.dp).plusGlyph(Tokens.black, 2.dp))
        }
    }
}
