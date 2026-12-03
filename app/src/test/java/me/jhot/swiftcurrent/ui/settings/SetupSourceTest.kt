package me.jhot.swiftcurrent.ui.settings

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// The app must never change the default launcher itself: setup only opens the system's own screen.
class SetupSourceTest {
    @Test
    fun nothing_requests_the_home_role_or_sets_a_preferred_activity() {
        val banned = listOf("createRequestRoleIntent", "ACTION_REQUEST_ROLE", "addPreferredActivity", "addCategory(Intent.CATEGORY_HOME)")
        val ownHomeOnly = Regex("""addCategory\(Intent\.CATEGORY_HOME\)(?=\s*\.setPackage\(context\.packageName\))""")
        val offenders = File("src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f ->
            val text = f.readText()
            val checked = if (f.invariantSeparatorsPath.endsWith("swiftcurrent/alarms/ClockIntents.kt")) {
                // The way back from the clock app. Limited to our own package it only brings us forward, so one such
                // use is let through; a second one, or one without the limit, is still reported.
                text.replaceFirst(ownHomeOnly, "")
            } else {
                text
            }
            banned.filter { it in checked }.map { "${f.name}: $it" }
        }.toList()
        assertTrue("forbidden: $offenders", offenders.isEmpty())
    }
}
