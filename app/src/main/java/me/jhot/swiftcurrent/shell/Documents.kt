package me.jhot.swiftcurrent.shell

import android.net.Uri

/** The owner's backups and restores: the documents they pick, and the stored data that could not be read. */
interface Documents {
    /** The raw text of stored data that could not be read, for the recovery offer. Blocking. */
    suspend fun unreadableBackup(): String? = null

    /** Forgets the text [unreadableBackup] returns once it has been restored. */
    suspend fun clearUnreadableBackup() {}

    /** Reads the document the owner picked for a restore. Blocking: call off the main thread. */
    fun readDocument(uri: Uri): String

    /** Writes a backup to the document the owner picked. Blocking: call off the main thread. */
    fun writeDocument(uri: Uri, text: String)
}
