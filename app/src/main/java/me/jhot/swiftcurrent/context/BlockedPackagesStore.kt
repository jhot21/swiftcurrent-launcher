package me.jhot.swiftcurrent.context

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

/**
 * Where the last set of Meld-blocked packages is kept between starts. It lives outside [me.jhot.swiftcurrent.core.LauncherData]
 * because it is this device's state, not something a backup should carry to another one.
 */
interface BlockedPackagesStore {
    /** The last set written, or null when nothing has been written. May throw. */
    suspend fun read(): Set<String>?

    /** Replaces the stored set. May throw. */
    suspend fun write(packages: Set<String>)
}

/** [read] is null and [write] does nothing: the default for shells without persistence and for fakes. */
object NoBlockedPackages : BlockedPackagesStore {
    override suspend fun read(): Set<String>? = null
    override suspend fun write(packages: Set<String>) = Unit
}

private val Context.blockedDataStore: DataStore<Preferences> by preferencesDataStore("blocked")
private val BLOCKED_KEY = stringSetPreferencesKey("blockedPackages")

class DataStoreBlockedPackages(context: Context) : BlockedPackagesStore {
    private val store = context.applicationContext.blockedDataStore

    override suspend fun read(): Set<String>? = store.data.first()[BLOCKED_KEY]

    override suspend fun write(packages: Set<String>) {
        store.edit { it[BLOCKED_KEY] = packages }
    }
}
