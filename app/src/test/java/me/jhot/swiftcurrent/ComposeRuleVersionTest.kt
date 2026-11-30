package me.jhot.swiftcurrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Compose tests must use the v2 rules. The v1 rules run effects on an unconfined dispatcher, so work
 * that returns from `Dispatchers.IO` can recompose on the IO thread, and a test then fails now and
 * then with `CalledFromWrongThreadException`. The app does not do this: its dispatcher returns to main.
 */
class ComposeRuleVersionTest {
    // The v2 imports carry `.v2` before the name, so they do not match.
    private val v1 = Regex("""import androidx\.compose\.ui\.test\.(junit4\.)?(create\w*ComposeRule|runComposeUiTest|runAndroidComposeUiTest)\b""")

    @Test
    fun no_test_uses_a_v1_compose_rule() {
        val sources = File("src/test/java").walk().filter { it.extension == "kt" }.toList()
        assertTrue("no test sources found from ${File("").absolutePath}", sources.isNotEmpty())
        assertEquals(emptyList<String>(), sources.filter { v1.containsMatchIn(it.readText()) }.map { it.name }.sorted())
    }
}
