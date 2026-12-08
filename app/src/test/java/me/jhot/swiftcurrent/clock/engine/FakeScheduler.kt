package me.jhot.swiftcurrent.clock.engine

import me.jhot.swiftcurrent.clock.Token
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Records what the engine asked for; [fail] makes every request refused, as when exact alarms are not allowed,
 * [failNotices] only notices, and [throwFor] makes every request for that alarm throw.
 */
internal class FakeScheduler : Scheduler {
    @Volatile var fail = false

    @Volatile var failNotices = false

    @Volatile var throwFor: Long? = null
    val rings = CopyOnWriteArrayList<Pair<Token, Instant>>()
    val notices = CopyOnWriteArrayList<Pair<Token, Instant>>()
    val checks = CopyOnWriteArrayList<Triple<Token, CheckKind, Instant>>()
    val backstops = CopyOnWriteArrayList<Pair<Token, Instant>>()
    val cancels = CopyOnWriteArrayList<Long>()

    /** What is set now, as the system would hold it. */
    val live = mutableMapOf<Long, Set<Request>>()

    override fun ring(token: Token, at: Instant) = record(Request.Ring(token, at)) { rings += token to at }
    override fun notice(token: Token, at: Instant) =
        !failNotices && record(Request.Notice(token, at)) { notices += token to at }
    override fun check(token: Token, kind: CheckKind, at: Instant) =
        record(Request.Check(token, kind, at)) { checks += Triple(token, kind, at) }
    override fun backstop(token: Token, at: Instant) =
        record(Request.Backstop(token, at)) { backstops += token to at }

    override fun cancel(alarmId: Long) = cancelExcept(alarmId, emptySet())

    override fun cancelExcept(alarmId: Long, keep: Set<Request>) {
        cancels += alarmId
        synchronized(live) {
            val left = live[alarmId].orEmpty().filter { kept -> keep.any { it.sameIntent(kept) } }.toSet()
            if (left.isEmpty()) live -= alarmId else live[alarmId] = left
        }
    }

    override fun scheduledAlarms(): Set<Long> = synchronized(live) { live.keys.toSet() }

    private fun record(request: Request, add: () -> Unit): Boolean {
        if (request.token.alarmId == throwFor) throw IllegalStateException("binder died")
        if (fail) return false
        add()
        synchronized(live) {
            live[request.token.alarmId] = live[request.token.alarmId].orEmpty().filterNot { it.sameIntent(request) }.toSet() + request
        }
        return true
    }

    // As with intents: a snooze set again replaces the last, whatever its time.
    private fun Request.sameIntent(other: Request) = when (this) {
        is Request.Ring -> other is Request.Ring && other.token == token && (other.at == token.scheduledFor) == (at == token.scheduledFor)
        is Request.Notice -> other is Request.Notice && other.token == token
        is Request.Check -> other is Request.Check && other.token == token && other.kind == kind
        is Request.Backstop -> other is Request.Backstop && other.token == token
    }
}
