package me.jhot.swiftcurrent.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.uiautomator.By
import org.junit.Rule
import org.junit.Test

class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    // The flows #83 found slow, plus the ones every session uses. No agenda or long-press flow: they need seeded
    // calendar data the emulator lacks.
    @Test
    fun generate() = rule.collect(packageName = TARGET_PACKAGE) {
        startHomeReady()
        repeat(2) {
            openList()
            closeList()
        }
        openSearch()
        device.findObject(By.clazz("android.widget.EditText").pkg(TARGET_PACKAGE))?.text = "a"
        device.waitForIdle()
        closeSearch()
    }
}
