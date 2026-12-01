package me.jhot.swiftcurrent.shell

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BrowserTest {
    private val pm = ApplicationProvider.getApplicationContext<android.content.Context>().packageManager

    private fun answer(pkg: String, name: String) = ResolveInfo().apply {
        activityInfo = ActivityInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = name }
        }
    }

    @Test
    fun browsers_are_what_answers_a_plain_web_address() {
        val asked = mutableListOf<Pair<Intent, Int>>()
        val found = browsersOf(pm, "me.self") { intent, flags ->
            asked += intent to flags
            listOf(answer("b.zed", "zed"), answer("me.self", "Self"), answer("a.alpha", "Alpha"), answer("b.zed", "zed"))
        }
        assertEquals(listOf("a.alpha" to "Alpha", "b.zed" to "zed"), found.map { it.packageName to it.label })
        val (intent, flags) = asked.single()
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("https://example.com", intent.dataString)
        assertEquals(setOf(Intent.CATEGORY_BROWSABLE), intent.categories)
        // Without it a set default browser would be the only answer.
        assertEquals(PackageManager.MATCH_ALL, flags)
    }
}
