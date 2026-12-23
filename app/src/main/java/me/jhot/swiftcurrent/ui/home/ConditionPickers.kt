package me.jhot.swiftcurrent.ui.home

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.core.orElse
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens

/** One read of a picker's source; [value] null means it could not be read. */
internal class Read<T>(val value: T?)

/** Runs a blocking [load] on [io]; null while it runs. A throwing source reads as unknown. */
@Composable
internal fun <T> readOnOpen(io: CoroutineDispatcher, load: () -> T?): Read<T>? {
    val read by produceState<Read<T>?>(null) {
        value = Read(
            orElse(null) {
                withContext(io) { load() }
            },
        )
    }
    return read
}

@Composable
internal fun Hint(text: String) {
    AppText(text, AppType.body, Modifier.padding(start = 4.dp), color = Tokens.dimText)
}
