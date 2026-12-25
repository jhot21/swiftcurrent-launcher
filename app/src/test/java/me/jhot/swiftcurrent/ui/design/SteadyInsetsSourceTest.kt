package me.jhot.swiftcurrent.ui.design

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// With the status bar hidden its inset is zero, and a screen padded by it would slide up under the camera.
class SteadyInsetsSourceTest {
    @Test
    fun screens_pad_by_the_bars_whether_or_not_they_show() {
        val banned = Regex("""WindowInsets\.(statusBars|systemBars|safeDrawing)\b|\b(statusBarsPadding|systemBarsPadding)\(""")
        val offenders = File("src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f ->
            f.readLines().filter { banned.containsMatchIn(it) }.map { "${f.name}: ${it.trim()}" }
        }.toList()
        assertTrue("use SteadyInsets instead: $offenders", offenders.isEmpty())
    }
}
