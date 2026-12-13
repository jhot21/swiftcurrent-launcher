package me.jhot.swiftcurrent.shell

import kotlinx.coroutines.flow.Flow
import java.time.ZoneId

/** What the shell reads of the time: now, the zone, and the ticking clock and date text. */
interface Clock {
    fun nowMs(): Long

    /** The zone the agenda groups days in; read per refresh so a travel zone change applies. */
    fun zone(): ZoneId = ZoneId.systemDefault()

    /** The time now, then at the top of every minute and whenever the owner sets the clock or the zone. */
    fun minuteTicks(): Flow<Long>
    fun clockText(): Flow<String>
    fun dateText(): Flow<String>
}
