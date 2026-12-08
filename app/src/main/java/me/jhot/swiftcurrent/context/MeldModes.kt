package me.jhot.swiftcurrent.context

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri

/**
 * Meld's modes and blocked packages, read from its provider. Null means unknown (Meld missing,
 * permission denied, provider not started), never "no modes". Blocking IPC: call off the main thread.
 */
interface MeldModes {
    /** Every non-default mode name. */
    fun modes(): List<String>?

    /** The modes in effect; empty when none. */
    fun active(): List<String>?

    /** Packages Meld is blocking; empty when none, null when it could not be asked. */
    fun blocked(): List<String>?

    /** Whether Meld is installed and the grant is held, so an empty answer can be told from an unknown one. */
    fun canRead(): Boolean
}

object NoMeldModes : MeldModes {
    override fun modes(): List<String>? = null
    override fun active(): List<String>? = null
    override fun blocked(): List<String>? = null
    override fun canRead(): Boolean = false
}

class DefaultMeldModes(private val context: Context) : MeldModes {
    override fun modes() = names(MODES_URI, COLUMN_NAME)
    override fun active() = names(ACTIVE_URI, COLUMN_NAME)
    override fun blocked() = names(BLOCKED_URI, COLUMN_PACKAGE)

    override fun canRead(): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    // Meld's contract: a null cursor or an exception means it could not be asked, which must stay
    // unknown rather than read as an empty set.
    private fun names(uri: Uri, columnName: String): List<String>? = try {
        context.contentResolver.query(uri, arrayOf(columnName), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndexOrThrow(columnName)
            buildList { while (cursor.moveToNext()) cursor.getString(column)?.let(::add) }
        }
    } catch (e: RuntimeException) {
        null
    }

    companion object {
        const val PACKAGE = "me.jhot.meld"
        const val PERMISSION = "me.jhot.meld.permission.READ_MODES"
        const val ACTION_MODES_CHANGED = "meld.intent.MODES_CHANGED"
        const val ACTION_BLOCKED_APPS_CHANGED = "meld.intent.BLOCKED_APPS_CHANGED"
        private const val COLUMN_NAME = "name"
        private const val COLUMN_PACKAGE = "package"
        private val MODES_URI: Uri = Uri.parse("content://me.jhot.meld.state/modes")
        private val ACTIVE_URI: Uri = Uri.parse("content://me.jhot.meld.state/active")
        private val BLOCKED_URI: Uri = Uri.parse("content://me.jhot.meld.state/blocked")
    }
}
