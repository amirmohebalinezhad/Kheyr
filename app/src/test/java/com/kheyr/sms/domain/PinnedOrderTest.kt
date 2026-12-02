package com.kheyr.sms.domain

import org.junit.Assert.*
import org.junit.Test

class PinnedOrderTest {
    @Test fun changingAnUnappliedDraftLeavesTheOriginalOrderAvailableForCancel() {
        val saved = listOf(1L, 2L, 3L)
        val draft = PinnedOrder.move(saved, 3L, -1)
        assertEquals(listOf(1L, 3L, 2L), draft)
        assertEquals(listOf(1L, 2L, 3L), saved)
        assertEquals(draft, PinnedOrder.move(draft, 1L, -1))
    }

    @Test fun ignoresRemovedPinsAndRetainsNewPinPositionsDuringEditingOrSaving() {
        val unsaved = listOf(3L, 2L, 1L, 3L)
        assertEquals(listOf(9L, 3L, 1L), PinnedOrder.reconcile(unsaved, listOf(9L, 1L, 3L)))
        assertEquals(listOf(3L, 8L, 1L), PinnedOrder.reconcile(unsaved, listOf(1L, 8L, 3L)))
    }
}
