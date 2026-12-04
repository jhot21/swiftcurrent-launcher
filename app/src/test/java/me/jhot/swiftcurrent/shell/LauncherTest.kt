package me.jhot.swiftcurrent.shell

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.UserShortcut
import me.jhot.swiftcurrent.search.LaunchGate
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.shortcuts.userShortcutKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LauncherTest {
    private val deps = FakeDependencies(LauncherData(), emptyList())

    private val bob = UserShortcut(
        "a", "pkg.alpha", "Friend Bob",
        Intent(Intent.ACTION_VIEW, Uri.parse("geo:1,2")).setPackage("pkg.alpha").toUri(Intent.URI_INTENT_SCHEME),
    )

    private fun launcher(
        shortcuts: () -> List<UserShortcut> = { emptyList() },
        learn: () -> Boolean = { false },
        failed: () -> String = { "could not launch" },
    ) = Launcher(
        deps,
        LaunchGate(CoroutineScope(Dispatchers.Unconfined), { Dispatchers.Unconfined }, failed, {}),
        shortcuts,
        learn,
        failed,
    )

    @Test
    fun an_app_launch_is_counted_before_it_starts() {
        launcher().app(ALPHA)
        assertEquals(listOf(1), deps.countsAtLaunch)
        assertEquals(listOf(ALPHA), deps.launches)
    }

    @Test
    fun learning_follows_the_setting_at_launch_time() {
        var learn = false
        val subject = launcher(learn = { learn })
        val before = deps.usage.picks()
        subject.app(ALPHA)
        assertSame(before, deps.usage.picks())
        learn = true
        subject.app(ALPHA)
        assertNotSame(before, deps.usage.picks())
    }

    @Test
    fun an_intent_is_started() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
        launcher().intent(intent)
        assertEquals(1, deps.started.size)
        assertSame(intent, deps.started.single())
    }

    @Test
    fun a_system_shortcut_goes_to_the_system() {
        val subject = launcher()
        subject.run { subject.shortcut("pkg/id") }
        assertEquals(listOf("pkg/id"), deps.shortcuts.launched)
    }

    @Test
    fun an_owners_shortcut_is_started_from_its_own_record() {
        val subject = launcher(shortcuts = { listOf(bob) })
        var outcome: LaunchOutcome? = null
        subject.run { subject.shortcut(userShortcutKey("a")).also { outcome = it } }
        assertEquals(LaunchOutcome.Launched, outcome)
        assertEquals("geo:1,2", deps.userStarts.single().dataString)
    }

    @Test
    fun a_missing_owners_shortcut_fails_with_the_failed_text() {
        val subject = launcher(failed = { "shortcut gone" })
        var outcome: LaunchOutcome? = null
        subject.run { subject.shortcut(userShortcutKey("a")).also { outcome = it } }
        assertEquals(LaunchOutcome.Failed("shortcut gone"), outcome)
        assertTrue(deps.userStarts.isEmpty())
    }

    @Test
    fun shortcuts_added_after_construction_are_found() {
        var stored = emptyList<UserShortcut>()
        val subject = launcher(shortcuts = { stored })
        stored = listOf(bob)
        subject.run { subject.shortcut(userShortcutKey("a")) }
        assertEquals(1, deps.userStarts.size)
    }
}
