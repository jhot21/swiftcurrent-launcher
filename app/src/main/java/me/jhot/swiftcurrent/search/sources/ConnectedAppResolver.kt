package me.jhot.swiftcurrent.search.sources

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import java.util.concurrent.ConcurrentHashMap

/** The app that owns a connected-app row: its name for the button, its package so the launch goes to it alone. */
data class ConnectedApp(val name: String, val packageName: String)

/** Who can open a connected app's data row, or null when no installed, enabled app declares it. */
fun interface ConnectedAppResolver {
    fun appFor(mimetype: String, rowId: Long): ConnectedApp?
}

/**
 * Remembers [inner]'s answer per mimetype, "no app" included. The answer depends only on the type and on what is
 * installed, never on the row, and asking is binder calls on every keystroke. Whoever follows package changes
 * calls [clear]. A lookup that throws is not remembered.
 */
class CachingConnectedAppResolver(private val inner: ConnectedAppResolver) : ConnectedAppResolver {
    private class Answer(val app: ConnectedApp?)

    // Replaced rather than emptied, so a lookup already running cannot put a stale answer into the new one.
    @Volatile private var answers = ConcurrentHashMap<String, Answer>()

    override fun appFor(mimetype: String, rowId: Long): ConnectedApp? {
        val current = answers
        current[mimetype]?.let { return it.app }
        return inner.appFor(mimetype, rowId).also { current[mimetype] = Answer(it) }
    }

    fun clear() {
        answers = ConcurrentHashMap()
    }
}

/**
 * The app that owns a row is the one whose activity declares that exact mimetype for opening it. Catch-all viewers
 * (a file manager's "Save as", an "open with" tool) accept any type and can be listed before the real owner, so a
 * wildcard match does not count. Default-only, as startActivity requires.
 */
class AndroidConnectedAppResolver(private val context: Context) : ConnectedAppResolver {
    override fun appFor(mimetype: String, rowId: Long): ConnectedApp? {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://com.android.contacts/data/$rowId"), mimetype)
        val pm = context.packageManager
        val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.GET_RESOLVED_FILTER
        return pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
            .firstOrNull { it.filter?.declares(mimetype) == true }
            ?.let { found ->
                val appInfo = found.activityInfo.applicationInfo
                val name = appInfo.loadLabel(pm).toString().takeIf { it.isNotBlank() }
                name?.let { ConnectedApp(it, found.activityInfo.packageName) }
            }
    }
}

/** True when the filter lists [mimetype] itself, not a wildcard that merely matches it. */
private fun IntentFilter.declares(mimetype: String) = (0 until countDataTypes()).any { getDataType(it) == mimetype }
