package me.jhot.swiftcurrent.shell

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.search.LaunchOutcome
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

    private val started = mutableListOf<Intent>()
    private val checked = mutableListOf<String>()
    private val forgotten = mutableListOf<String>()
    private val failed = LaunchOutcome.Failed("no")

    private fun open(
        browser: String?,
        installed: Boolean = true,
        url: String = "https://example.com/?q=a",
        outcome: (Intent) -> LaunchOutcome = { LaunchOutcome.Launched },
    ) = openWeb(url, browser, { started += it; outcome(it) }, { checked += it; installed }, { forgotten += it })

    private fun packages() = started.map { it.`package` }

    @Test
    fun with_no_browser_chosen_the_address_is_viewed_once() {
        assertEquals(LaunchOutcome.Launched, open(null))
        assertEquals(listOf<String?>(null), packages())
        assertEquals(Intent.ACTION_VIEW, started.single().action)
        assertEquals(emptyList<String>(), checked + forgotten)
    }

    @Test
    fun a_chosen_browser_is_named_and_nothing_else_happens() {
        assertEquals(LaunchOutcome.Launched, open("a.b"))
        assertEquals(listOf<String?>("a.b"), packages())
        assertEquals(emptyList<String>(), checked + forgotten)
    }

    private fun refusing(intent: Intent) = if (intent.`package` != null) failed else LaunchOutcome.Launched

    @Test
    fun a_gone_browser_gives_way_to_the_default_and_is_forgotten() {
        assertEquals(LaunchOutcome.Launched, open("a.b", installed = false, outcome = ::refusing))
        assertEquals(listOf("a.b", null), packages())
        assertEquals(listOf("a.b"), forgotten)
    }

    @Test
    fun an_installed_browser_that_refuses_keeps_its_place() {
        assertEquals(LaunchOutcome.Launched, open("a.b", outcome = ::refusing))
        assertEquals(listOf("a.b", null), packages())
        assertEquals(emptyList<String>(), forgotten)
    }

    @Test
    fun when_nothing_opens_it_the_failure_is_returned_and_a_gone_browser_still_forgotten() {
        assertEquals(failed, open("a.b", installed = false) { failed })
        assertEquals(listOf("a.b", null), packages())
        assertEquals(listOf("a.b"), forgotten)
    }

    @Test
    fun the_scheme_is_lowered_with_or_without_a_browser() {
        open(null, url = "HTTPS://example.com/?q=a")
        open("a.b", url = "HTTPS://example.com/?q=a", outcome = ::refusing)
        assertEquals(List(3) { "https://example.com/?q=a" }, started.map { it.dataString })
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
