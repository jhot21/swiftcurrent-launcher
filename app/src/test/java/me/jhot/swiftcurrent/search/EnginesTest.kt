package me.jhot.swiftcurrent.search

import me.jhot.swiftcurrent.core.Backup
import me.jhot.swiftcurrent.core.CustomEngine
import me.jhot.swiftcurrent.core.ImportResult
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnginesTest {
    private fun engine(bang: String = "!gh", id: String = bang, label: String = "GitHub", vararg aliases: String) =
        CustomEngine(id, label, bang, aliases.toList(), "https://github.com/search?q=%s")

    private fun bangs(settings: Settings) = Engines.scopes(settings).map { it.bang }

    private fun problems(draft: CustomEngine, vararg others: CustomEngine) = Engines.problems(draft, others.toList())

    @Test
    fun local_scopes_then_built_in_engines_then_the_owners_in_the_order_added() {
        val settings = Settings(customEngines = listOf(engine("!gh"), engine("!aaa")))
        assertEquals(listOf("!a", "!s", "!c", "!e", "!k", "!ddg", "!gh", "!aaa"), bangs(settings))
    }

    @Test
    fun a_switched_off_built_in_is_left_out_and_its_bang_is_ordinary_text() {
        val scopes = Engines.scopes(Settings(disabledEngines = setOf("!k")))
        assertEquals(listOf("!a", "!s", "!c", "!e", "!ddg"), scopes.map { it.bang })
        assertNull(Scopes.extract("!k pizza", onEnter = true, known = scopes))
        assertNull(Scopes.byBang("!k", scopes))
    }

    @Test
    fun an_owners_engine_carries_its_name_address_and_aliases() {
        val scopes = Engines.scopes(Settings(customEngines = listOf(engine("!gh", aliases = arrayOf("!git")))))
        val found = Scopes.extract("!GIT compose", onEnter = false, known = scopes)!!.scope as Scope.Web
        assertEquals("GitHub", found.name)
        assertEquals("https://github.com/search?q=compose+ui", found.url("compose ui"))
        assertNull(Scopes.Kagi.name)
    }

    @Test
    fun a_sound_engine_has_no_problems() = assertEquals(emptySet<Problem>(), problems(engine("!gh", aliases = arrayOf("!git"))))

    @Test
    fun a_name_is_required() = assertEquals(setOf<Problem>(Problem.Name), problems(engine(label = "  ")))

    @Test
    fun a_bang_starts_with_the_mark_and_has_no_spaces() {
        for (bad in listOf("gh", "!", "!g h", "")) assertEquals(bad, setOf<Problem>(Problem.BangShape), problems(engine(bad)))
        assertEquals(setOf<Problem>(Problem.BangShape), problems(engine("!gh", aliases = arrayOf("git"))))
    }

    @Test
    fun built_in_bangs_and_aliases_are_reserved_whatever_their_case() {
        for (taken in listOf("!k", "!K", "!a", "!CAL", "!events")) {
            assertEquals(taken, setOf<Problem>(Problem.BangTaken(taken)), problems(engine(taken)))
        }
    }

    @Test
    fun another_engines_bang_or_alias_is_taken_and_so_is_a_repeat_within_one() {
        val other = engine("!gh", aliases = arrayOf("!git"))
        assertEquals(setOf<Problem>(Problem.BangTaken("!Git")), problems(engine("!Git", id = "new"), other))
        assertEquals(setOf<Problem>(Problem.BangTaken("!x")), problems(engine("!x", aliases = arrayOf("!x"))))
    }

    @Test
    fun an_engine_being_edited_does_not_clash_with_itself() {
        val saved = engine("!gh")
        assertEquals(emptySet<Problem>(), problems(saved.copy(label = "Hub"), saved))
    }

    @Test
    fun addresses_must_be_https_with_a_place_for_the_text() {
        val bad = listOf("http://example.com/?q=%s", "https://example.com/", "https:///?q=%s", "https://exa mple.com/%s", "example.com/%s")
        for (url in bad) {
            assertEquals(url, setOf<Problem>(Problem.SearchUrl), problems(engine().copy(searchUrl = url)))
            assertEquals(url, setOf<Problem>(Problem.SuggestUrl), problems(engine().copy(suggestUrl = url)))
        }
        assertEquals(emptySet<Problem>(), problems(engine().copy(searchUrl = "https://example.com/%s/find?x=%20&q=%s", suggestUrl = null)))
    }

    @Test
    fun a_stored_engine_that_is_invalid_or_clashes_is_ignored_and_the_rest_work() {
        val settings = Settings(
            customEngines = listOf(
                engine("!k"), engine("!gh"), engine("!GH", id = "again"), engine("!bad").copy(searchUrl = "nope"),
                engine("!ok"), engine("!other", id = "!ok"),
            ),
        )
        assertEquals(listOf("!a", "!s", "!c", "!e", "!k", "!ddg", "!gh", "!ok"), bangs(settings))
    }

    @Test
    fun engines_survive_a_backup_and_older_data_has_none() {
        val data = LauncherData(settings = Settings(customEngines = listOf(engine()), disabledEngines = setOf("!ddg")))
        assertEquals(data.settings, (Backup.import(Backup.export(data)) as ImportResult.Ok).data.settings)
        val old = (Backup.import("""{"version":1,"settings":{}}""") as ImportResult.Ok).data.settings
        assertEquals(emptyList<CustomEngine>(), old.customEngines)
        assertEquals(emptySet<String>(), old.disabledEngines)
    }

    @Test
    fun a_browser_is_looked_up_by_the_engines_bang() {
        val settings = Settings(
            customEngines = listOf(engine("!gh").copy(browser = "org.mozilla.firefox"), engine("!ok")),
            engineBrowsers = mapOf("!k" to "com.brave.browser"),
        )
        assertEquals("com.brave.browser", Engines.browser(settings, "!k"))
        assertEquals("org.mozilla.firefox", Engines.browser(settings, "!gh"))
        for (none in listOf("!ddg", "!ok", "!a", "!nope")) assertNull(none, Engines.browser(settings, none))
    }

    @Test
    fun a_skipped_engines_browser_is_not_used() {
        val broken = engine("!gh", id = "broken").copy(searchUrl = "nope", browser = "a.broken")
        val settings = Settings(customEngines = listOf(broken, engine("!gh").copy(browser = "a.sound")))
        assertEquals("a.sound", Engines.browser(settings, "!gh"))
    }

    @Test
    fun browser_choices_survive_a_backup_and_older_data_has_none() {
        val data = LauncherData(
            settings = Settings(customEngines = listOf(engine().copy(browser = "a.b")), engineBrowsers = mapOf("!k" to "c.d")),
        )
        assertEquals(data.settings, (Backup.import(Backup.export(data)) as ImportResult.Ok).data.settings)
        val old = (Backup.import("""{"version":1,"settings":{"customEngines":[{"id":"1","label":"G","bang":"!gh","searchUrl":"u"}]}}""") as ImportResult.Ok).data.settings
        assertNull(old.customEngines.single().browser)
        assertEquals(emptyMap<String, String>(), old.engineBrowsers)
    }
}
