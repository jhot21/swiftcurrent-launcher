package me.jhot.swiftcurrent.ui.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GraphScrubTest {
    // Twelve whole hours: centres at 1/24, 3/24, ... 23/24.
    private val slots = List(12) { GraphSlot((it + 0.5f) / 12, 1f / 12) }

    // A window with a short first and last slot (the period in progress); the slots still tile 0..1.
    private val clipped = listOf(
        GraphSlot(0.0625f, 0.125f),
        GraphSlot(0.5f, 0.75f),
        GraphSlot(0.9375f, 0.125f),
    )

    @Test
    fun the_fraction_is_clamped_to_the_first_and_last_slot_centre() {
        assertEquals(slots.first().center, clampScrub(-0.2f, slots), 1e-6f)
        assertEquals(slots.last().center, clampScrub(1.3f, slots), 1e-6f)
        assertEquals(0.5f, clampScrub(0.5f, slots), 1e-6f)
    }

    @Test
    fun an_empty_window_clamps_to_nothing_and_does_not_crash() {
        assertEquals(0.4f, clampScrub(0.4f, emptyList()), 1e-6f)
    }

    @Test
    fun the_value_between_two_hours_is_linear() {
        val values = List(12) { 10.0 + it * 2 }
        // Halfway between the centres of hours 3 and 4.
        val halfway = (slots[3].center + slots[4].center) / 2
        assertEquals(17.0, interpolateAt(values, slots, halfway)!!, 1e-6)
        // A quarter of the way from hour 3 (16) to hour 4 (18).
        val quarter = slots[3].center + (slots[4].center - slots[3].center) / 4
        assertEquals(16.5, interpolateAt(values, slots, quarter)!!, 1e-4)
    }

    @Test
    fun exactly_on_a_centre_is_that_hours_value() {
        val values = List(12) { it.toDouble() }
        assertEquals(5.0, interpolateAt(values, slots, slots[5].center)!!, 1e-6)
        assertEquals(0.0, interpolateAt(values, slots, slots.first().center)!!, 1e-6)
        assertEquals(11.0, interpolateAt(values, slots, slots.last().center)!!, 1e-6)
    }

    @Test
    fun a_missing_neighbour_gives_no_value() {
        val values = List(12) { if (it == 4) null else it.toDouble() }
        val between3and4 = (slots[3].center + slots[4].center) / 2
        val between4and5 = (slots[4].center + slots[5].center) / 2
        assertNull(interpolateAt(values, slots, between3and4))
        assertNull(interpolateAt(values, slots, between4and5))
        assertNull(interpolateAt(values, slots, slots[4].center))
    }

    @Test
    fun a_lone_hour_has_a_value_only_on_its_own_centre() {
        val values = List(12) { if (it == 6) 9.0 else null }
        assertEquals(9.0, interpolateAt(values, slots, slots[6].center)!!, 1e-6)
        assertNull(interpolateAt(values, slots, slots[6].center + 0.01f))
        assertNull(interpolateAt(values, slots, slots[6].center - 0.01f))
    }

    @Test
    fun interpolation_follows_the_clipped_slot_centres() {
        val values = listOf(0.0, 10.0, 20.0)
        val halfway = (clipped[0].center + clipped[1].center) / 2
        assertEquals(5.0, interpolateAt(values, clipped, halfway)!!, 1e-4)
    }

    @Test
    fun a_series_shorter_than_the_slots_gives_no_value_past_its_end() {
        val values = listOf(1.0, 2.0)
        assertNull(interpolateAt(values, slots, slots[5].center))
    }

    @Test
    fun the_rain_bar_is_the_slot_the_fraction_falls_in() {
        assertEquals(0, slotAt(slots, 0.0f))
        assertEquals(0, slotAt(slots, 0.08f))
        assertEquals(1, slotAt(slots, 0.09f))
        assertEquals(11, slotAt(slots, 1.0f))
        assertEquals(11, slotAt(slots, 5f))
        assertEquals(0, slotAt(slots, -1f))
    }

    @Test
    fun the_bar_lookup_handles_the_short_first_and_last_slots() {
        // The first slot spans 0..0.125, the middle one 0.125..0.875, the last 0.875..1.
        assertEquals(0, slotAt(clipped, 0.1f))
        assertEquals(1, slotAt(clipped, 0.13f))
        assertEquals(1, slotAt(clipped, 0.87f))
        assertEquals(2, slotAt(clipped, 0.88f))
    }

    @Test
    fun a_small_movement_is_undecided() {
        assertEquals(ScrubDecision.Undecided, scrubDecision(dx = 4f, dy = 0f, slop = 10f))
        assertEquals(ScrubDecision.Undecided, scrubDecision(dx = 0f, dy = 9f, slop = 10f))
        assertEquals(ScrubDecision.Undecided, scrubDecision(dx = 0f, dy = 0f, slop = 10f))
    }

    @Test
    fun a_mostly_horizontal_movement_claims_the_cursor() {
        assertEquals(ScrubDecision.Claim, scrubDecision(dx = 12f, dy = 1f, slop = 10f))
        assertEquals(ScrubDecision.Claim, scrubDecision(dx = -12f, dy = 5f, slop = 10f))
    }

    @Test
    fun anything_steeper_than_two_to_one_yields_to_the_scroll() {
        assertEquals(ScrubDecision.Yield, scrubDecision(dx = 1f, dy = 12f, slop = 10f))
        assertEquals(ScrubDecision.Yield, scrubDecision(dx = 10f, dy = 10f, slop = 10f))
        assertEquals(ScrubDecision.Yield, scrubDecision(dx = 10f, dy = 6f, slop = 10f))
    }

    @Test
    fun a_swipe_thirty_degrees_off_vertical_scrolls() {
        // tan(30 degrees) of sideways drift per unit of vertical travel.
        val dy = 14f
        val dx = dy * 0.577f
        assertEquals(ScrubDecision.Yield, scrubDecision(dx, dy, slop = 10f))
    }
}
