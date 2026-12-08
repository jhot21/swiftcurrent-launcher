package me.jhot.swiftcurrent.context

import me.jhot.swiftcurrent.catalog.AppInfo
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.PopupRow
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.core.UserShortcut
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import me.jhot.swiftcurrent.shortcuts.userShortcutKey

/**
 * Whether an item is blocked by Meld. One rule shared by Home, folders, the app list and search, so they
 * never disagree about what an owner's Meld mode hides. Pure: callers pass in the blocked packages and the
 * owner's shortcuts, and nothing here touches Android.
 */
object BlockedApps {
    // Taken from the one place user shortcut keys are made, so the two cannot drift apart.
    private val USER_KEY_PREFIX = userShortcutKey("")

    /** The package an app component or system shortcut key ("package/id") belongs to; null for a blank one. */
    fun packageOf(component: String): String? =
        if (component.isBlank()) null else component.substringBefore('/')

    /** The single comparison every overload funnels through. */
    fun isBlocked(packageName: String?, blocked: Set<String>): Boolean =
        packageName != null && packageName in blocked

    fun isBlocked(app: AppInfo, blocked: Set<String>): Boolean = isBlocked(app.packageName, blocked)

    fun isBlocked(shortcut: ShortcutEntry, blocked: Set<String>): Boolean =
        isBlocked(shortcut.packageName, blocked)

    fun isBlocked(shortcut: UserShortcut, blocked: Set<String>): Boolean =
        isBlocked(shortcut.appPackage, blocked)

    fun isBlocked(entry: Entry, blocked: Set<String>, userShortcutPackages: Map<String, String>): Boolean =
        when (val target = entry.target) {
            is Target.App -> isBlocked(packageOf(target.component), blocked)
            is Target.Shortcut -> isBlocked(shortcutPackage(target.key, userShortcutPackages), blocked)
            Target.Folder -> isBlocked(entry.popup?.rows.orEmpty(), blocked, userShortcutPackages)
        }

    fun isBlocked(row: PopupRow, blocked: Set<String>, userShortcutPackages: Map<String, String>): Boolean =
        blockedOrNull(row, blocked, userShortcutPackages) ?: false

    /**
     * A folder goes only when it has rows and every one of them is blocked. A row this rule cannot place is
     * ignored rather than counted, so a future kind of row cannot keep an otherwise fully blocked folder.
     */
    private fun isBlocked(
        rows: List<PopupRow>,
        blocked: Set<String>,
        userShortcutPackages: Map<String, String>,
    ): Boolean {
        val resolved = rows.mapNotNull { blockedOrNull(it, blocked, userShortcutPackages) }
        return resolved.isNotEmpty() && resolved.all { it }
    }

    // Null for a row with no single package behind it. The else stays so a future row kind that is not an
    // item or own-shortcuts row counts as no package rather than forcing this rule to decide about it.
    @Suppress("REDUNDANT_ELSE_IN_WHEN")
    private fun blockedOrNull(
        row: PopupRow,
        blocked: Set<String>,
        userShortcutPackages: Map<String, String>,
    ): Boolean? = when (row) {
        is PopupRow.Item -> isBlocked(row.entry, blocked, userShortcutPackages)
        is PopupRow.OwnShortcuts -> isBlocked(row.app, blocked)
        else -> null
    }

    /**
     * A system shortcut's key is "package/id"; the owner's is "user/id" and names its real app only in
     * [userShortcutPackages]. A user key missing there resolves to null, never the literal "user".
     */
    private fun shortcutPackage(key: String, userShortcutPackages: Map<String, String>): String? =
        if (key.startsWith(USER_KEY_PREFIX)) userShortcutPackages[key] else packageOf(key)
}
