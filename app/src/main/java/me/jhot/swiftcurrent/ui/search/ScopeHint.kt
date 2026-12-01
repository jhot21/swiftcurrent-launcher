package me.jhot.swiftcurrent.ui.search

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.search.Scope
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens

/**
 * Where the next opening of search starts its hint. Held for the life of the process: most searches end before
 * the hint moves on, so one that always began at the first bang would hardly ever show the others.
 */
class HintCursor {
    var next = 0
}

internal const val HINT_MS = 5_000L
private const val FADE_MS = 300

/** The bang part being shown, for tests: a screen reader is given a word that does not change. */
internal val ShownHint = SemanticsPropertyKey<String>("ShownHint")

/** "Search", then one bang and what it searches, from [scopes] at [index] (wrapping). */
@Composable
internal fun ScopeHint(index: Int, scopes: List<Scope>) {
    val word = stringResource(R.string.search_hint)
    val scope = scopes[index.mod(scopes.size)]
    val shown = stringResource(R.string.search_hint_scope, scope.bang, nameOf(scope))
    Row(
        Modifier.clearAndSetSemantics {
            testTag = "search-hint"
            contentDescription = word
            this[ShownHint] = shown
        },
    ) {
        AppText(stringResource(R.string.search_hint_lead, word), style = AppType.body, color = Tokens.dimText, maxLines = 1)
        // One fades out before the next fades in, so the two are never read over each other. With the system's
        // animations off this changes without a fade.
        AnimatedContent(
            targetState = scope,
            transitionSpec = { fadeIn(tween(FADE_MS, delayMillis = FADE_MS)) togetherWith fadeOut(tween(FADE_MS)) using null },
            label = "search hint",
        ) {
            AppText(
                stringResource(R.string.search_hint_scope, it.bang, nameOf(it)),
                style = AppType.body, color = Tokens.dimText, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
