package me.jhot.swiftcurrent.context

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val AUTHORITY = "me.jhot.meld.state"

/** Serves just enough of Meld's provider to see what blocked() asks for. */
class FakeMeldProvider : ContentProvider() {
    var rows: List<String> = listOf("a", "b")
    var nullCursor = false
    var throwsSecurity = false
    var lastUri: Uri? = null
    var lastProjection: Array<String> = emptyArray()

    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        if (throwsSecurity) throw SecurityException("READ_MODES revoked")
        // The test application's own monitor also queries Meld, so record only the blocked read.
        if (uri.path == "/blocked") {
            lastUri = uri
            lastProjection = projection?.toList().orEmpty().toTypedArray()
        }
        if (nullCursor) return null
        return MatrixCursor(arrayOf("package")).also { c -> rows.forEach { c.addRow(arrayOf<Any?>(it)) } }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DefaultMeldModesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var provider: FakeMeldProvider

    @Before
    fun setUp() {
        provider = Robolectric.buildContentProvider(FakeMeldProvider::class.java).create(AUTHORITY).get()
    }

    private fun installMeld(granted: Boolean) {
        shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = DefaultMeldModes.PACKAGE })
        if (granted) shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(DefaultMeldModes.PERMISSION)
    }

    private fun meld(withNullCursor: Boolean = false, throwsSecurity: Boolean = false): DefaultMeldModes {
        provider.nullCursor = withNullCursor
        provider.throwsSecurity = throwsSecurity
        return DefaultMeldModes(context)
    }

    @Test
    fun blocked_reads_the_package_column_from_the_blocked_uri() {
        installMeld(granted = true)
        assertEquals(listOf("a", "b"), DefaultMeldModes(context).blocked())
        assertEquals(Uri.parse("content://me.jhot.meld.state/blocked"), provider.lastUri)
        assertArrayEquals(arrayOf("package"), provider.lastProjection)
    }

    @Test
    fun blocked_is_null_when_the_cursor_is_null() {
        assertNull(meld(withNullCursor = true).blocked())
    }

    @Test
    fun blocked_is_null_when_the_provider_throws_SecurityException() {
        assertNull(meld(throwsSecurity = true).blocked())
    }

    @Test
    fun blocked_is_empty_only_for_a_real_empty_cursor() {
        installMeld(granted = true)
        provider.rows = emptyList()
        assertEquals(emptyList<String>(), DefaultMeldModes(context).blocked())
    }

    @Test
    fun canRead_is_false_when_meld_is_missing_or_the_grant_is_denied() {
        assertFalse(DefaultMeldModes(context).canRead())
        installMeld(granted = false)
        assertFalse(DefaultMeldModes(context).canRead())
        installMeld(granted = true)
        assertTrue(DefaultMeldModes(context).canRead())
    }
}
