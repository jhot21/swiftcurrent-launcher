package me.jhot.swiftcurrent.clock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.Problem
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType

/**
 * The warning at the top of the alarm list: the most severe [problems] with a button to fix it, and the rest behind
 * "N more". [allowNotifications] labels the notifications button "Allow" while the system would still show its
 * permission dialog; otherwise it opens settings like the others. Nothing is drawn when all is well.
 */
@Composable
fun HealthBanner(
    problems: List<Problem>,
    allowNotifications: Boolean,
    onFix: (Problem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (problems.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shown = if (expanded) problems else problems.take(1)
    Column(
        modifier.fillMaxWidth().testTag("health-banner").background(AlarmLook.cardOn, AlarmLook.cardShape)
            .padding(horizontal = AlarmLook.cardInset, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        shown.forEachIndexed { i, problem ->
            val (title, text) = words(problem)
            Column(Modifier.testTag("health-${problem.name}")) {
                AppText(stringResource(title), AppType.rowStrong, color = AlarmLook.textOn)
                Spacer(Modifier.height(4.dp))
                AppText(stringResource(text), AppType.label, color = AlarmLook.nameOn)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val last = i == shown.lastIndex
                    if (last && problems.size > 1) {
                        val more = if (expanded) stringResource(R.string.health_fewer) else pluralStringResource(R.plurals.health_more, problems.size - 1, problems.size - 1)
                        AppText(
                            more, AppType.row,
                            Modifier.testTag("health-more").clickable(role = Role.Button) { expanded = !expanded }
                                .heightIn(min = 48.dp).padding(vertical = 12.dp),
                            color = AlarmLook.textOn,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    val label = when {
                        problem.fix == null -> R.string.health_retry
                        problem == Problem.NOTIFICATIONS && allowNotifications -> R.string.health_allow
                        else -> R.string.health_fix
                    }
                    Spacer(Modifier.width(8.dp))
                    BannerButton(stringResource(label), "health-fix-${problem.name}") { onFix(problem) }
                }
            }
        }
    }
}

@Composable
private fun BannerButton(label: String, tag: String, onClick: () -> Unit) {
    AppText(
        label, AppType.row,
        Modifier.testTag(tag).heightIn(min = AlarmLook.pillHeight).background(AlarmLook.accent, CircleShape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        color = AlarmLook.onAccent,
        maxLines = 1,
    )
}

private fun words(problem: Problem): Pair<Int, Int> = when (problem) {
    Problem.NOT_SCHEDULED -> R.string.health_not_scheduled_title to R.string.health_not_scheduled_text
    Problem.EXACT_ALARMS -> R.string.health_exact_title to R.string.health_exact_text
    Problem.DND_SILENCE -> R.string.health_dnd_silence_title to R.string.health_dnd_silence_text
    Problem.DND_BLOCKS_ALARMS -> R.string.health_dnd_blocks_title to R.string.health_dnd_blocks_text
    Problem.VOLUME_ZERO -> R.string.health_volume_title to R.string.health_volume_text
    Problem.NOTIFICATIONS -> R.string.health_notifications_title to R.string.health_notifications_text
    Problem.NOT_HOME_APP -> R.string.health_home_title to R.string.health_home_text
    Problem.RING_CHANNEL -> R.string.health_channel_title to R.string.health_channel_text
    Problem.FULL_SCREEN -> R.string.health_full_screen_title to R.string.health_full_screen_text
}
