package com.kheyr.sms.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MultipartSmsPlanTest {
    @Test fun matchesTheTrimmedOutgoingText() {
        assertNull(MultipartSmsPlan.forDraft("  ", 1))
        assertEquals(MultipartSmsPlan(1, 0), MultipartSmsPlan.forDraft(" " + "a".repeat(160) + " ", 1))
        assertFalse(MultipartSmsPlan.forDraft("Hello", 1)!!.showCounter)
    }

    @Test fun persianAndSurrogatePairsUseUnicodeCapacity() {
        assertEquals(MultipartSmsPlan(1, 0), MultipartSmsPlan.forDraft("س".repeat(70), 1))
        assertEquals(2, MultipartSmsPlan.forDraft("س".repeat(71), 1)!!.segmentCount)
        assertTrue(MultipartSmsPlan.forDraft("🙂".repeat(31), 1)!!.showCounter)
    }

    @Test fun gsmExtensionCharactersConsumeTwoUnits() {
        assertEquals(MultipartSmsPlan(1, 2), MultipartSmsPlan.forDraft("^".repeat(79), 1))
        assertEquals(2, MultipartSmsPlan.forDraft("^".repeat(81), 1)!!.segmentCount)
    }
}
