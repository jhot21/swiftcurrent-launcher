package me.jhot.swiftcurrent.ui.design

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlin.math.roundToInt

/** The least room, in dp, a sheet keeps under the pushed-up block; with less the block is not pushed at all. */
const val MIN_SHEET_ROOM_DP = 400f

/**
 * Lets bottom sheets push Home's clock row up. Home reports where the row rests, each sheet reports where its
 * top rests and how far it is dragged, and [shiftPx] is how far up the row has to move. All in root px.
 */
@Stable
class SheetPush(private val gapPx: Float, private val minRoomPx: Float) {
    private data class Block(val top: Float, val bottom: Float, val statusTop: Float, val windowHeight: Float)

    private class Sheet(val restTop: Float, val dragOffset: () -> Float)

    private var block by mutableStateOf<Block?>(null)
    private val sheets = mutableStateMapOf<Any, Sheet>()

    /** False while something other than Home is in front. */
    var enabled by mutableStateOf(true)

    /** The window's height as Home measured it; 0 before it has. */
    val windowHeightPx: Float get() = block?.windowHeight ?: 0f

    /** The block's position at rest, without the push. */
    fun placeBlock(top: Float, bottom: Float, statusTop: Float, windowHeight: Float) {
        block = Block(top, bottom, statusTop, windowHeight)
    }

    /**
     * [restTop] is the sheet's top with no drag. The drag is passed as a read rather than a value so that a
     * moving sheet and the block are drawn in the same frame.
     */
    fun report(key: Any, restTop: Float, dragOffset: () -> Float) {
        if (sheets[key]?.restTop != restTop) sheets[key] = Sheet(restTop, dragOffset)
    }

    fun remove(key: Any) {
        sheets.remove(key)
    }

    /** The block when there is room to push it, else null. */
    private fun active(): Block? = block?.takeIf {
        enabled && it.windowHeight - (it.statusTop + it.bottom - it.top + gapPx) >= minRoomPx
    }

    /** The highest a sheet may reach: just under the pushed-up block. 0 when off. */
    val ceilingPx: Float get() = active()?.let { it.statusTop + (it.bottom - it.top) + gapPx } ?: 0f

    /** How far up the block moves to stay clear of the highest sheet. */
    val shiftPx: Float
        get() {
            val block = active() ?: return 0f
            val highest = sheets.values.minOfOrNull { it.restTop + it.dragOffset() } ?: return 0f
            return (block.bottom + gapPx - highest)
                .coerceAtMost(maxOf(0f, block.top - block.statusTop))
                .coerceAtLeast(0f)
        }
}

/** Null where sheets push nothing. */
val LocalSheetPush = staticCompositionLocalOf<SheetPush?> { null }

/**
 * Tells the [LocalSheetPush] where this sheet is while it is composed. Goes after the sheet's offset: what is
 * reported is the resting top, and [drag] is read separately, since positions are known only after layout and
 * would leave the block a frame behind.
 */
fun Modifier.reportSheetTop(drag: SheetDrag): Modifier = composed {
    val push = LocalSheetPush.current ?: return@composed Modifier
    val key = remember { Any() }
    DisposableEffect(push, drag) { onDispose { push.remove(key) } }
    Modifier.onGloballyPositioned {
        push.report(key, it.positionInRoot().y - drag.offset.roundToInt()) { drag.offset }
    }
}
