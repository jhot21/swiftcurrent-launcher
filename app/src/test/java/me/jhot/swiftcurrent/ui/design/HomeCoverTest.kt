package me.jhot.swiftcurrent.ui.design

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class HomeCoverTest {
    @get:Rule
    val compose = createComposeRule()

    /** Nothing over Home covers nothing; a page half faded in and half dragged away covers a quarter. */
    @Test
    fun the_parts_of_a_page_multiply_and_leave_with_it() {
        val cover = HomeCover()
        var shown by mutableStateOf(false)
        compose.setContent {
            if (shown) {
                cover.Report(remember { { 0.5f } })
                cover.Report(remember { { 0.5f } })
            }
        }
        compose.waitForIdle()
        assertEquals(0f, cover.amount())
        shown = true
        compose.waitForIdle()
        assertEquals(0.25f, cover.amount())
        shown = false
        compose.waitForIdle()
        assertEquals(0f, cover.amount())
    }
}
