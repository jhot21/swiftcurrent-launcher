package me.jhot.swiftcurrent.search

import org.junit.Assert.assertEquals
import org.junit.Test

class IndexStatusTest {
    private fun status(state: IndexState<List<Int>>, access: Boolean = true) = indexStatus(state, access) { it.size }

    @Test
    fun each_state_is_reported_with_its_count() {
        assertEquals(IndexStatus.Loading, status(IndexState.Cold))
        assertEquals(IndexStatus.Loading, status(IndexState.Loading(listOf(1))))
        assertEquals(IndexStatus.Ready(2, 5, stale = true), status(IndexState.Ready(listOf(1, 2), 5, stale = true)))
        assertEquals(IndexStatus.Failed(hasPrevious = false), status(IndexState.Failed(null, Exception())))
        assertEquals(IndexStatus.Failed(hasPrevious = true), status(IndexState.Failed(listOf(1), Exception())))
    }

    @Test
    fun a_missing_permission_is_its_own_status_whatever_the_state() {
        assertEquals(IndexStatus.NoAccess, status(IndexState.Ready(emptyList(), 5, stale = false), access = false))
        assertEquals(IndexStatus.NoAccess, status(IndexState.Cold, access = false))
    }
}
