package me.jhot.swiftcurrent.shell

import android.content.Intent
import me.jhot.swiftcurrent.core.UserShortcut
import me.jhot.swiftcurrent.search.LaunchGate
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.shortcuts.userShortcutId

/**
 * The shell's launches, one at a time through [gate]. An app is counted on the io thread just before
 * it starts. [userShortcuts] and [learnFromPicks] are read at launch time, so a shortcut added or a
 * setting changed while the screen is open applies to the next launch.
 */
class Launcher(
    private val deps: LauncherDependencies,
    private val gate: LaunchGate,
    private val userShortcuts: () -> List<UserShortcut>,
    private val learnFromPicks: () -> Boolean,
    private val failedText: () -> String,
) {
    fun run(onLaunched: () -> Unit = {}, block: () -> LaunchOutcome) = gate.run(onLaunched, block)

    fun app(component: String, onLaunched: () -> Unit = {}) = run(onLaunched) {
        deps.usage.record(component, learn = learnFromPicks())
        deps.appLauncher.launch(component)
    }

    fun intent(intent: Intent) = run { deps.startActivity(intent) }

    // A key is "user/<id>" for a shortcut the owner made, otherwise "package/id" from the system.
    fun shortcut(key: String): LaunchOutcome {
        val id = userShortcutId(key) ?: return deps.shortcuts.launch(key)
        val shortcut = userShortcuts().firstOrNull { it.id == id }
            ?: return LaunchOutcome.Failed(failedText())
        return deps.userShortcuts.launch(shortcut)
    }
}
