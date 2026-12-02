package com.kheyr.sms.spam

import org.junit.Assert.*
import org.junit.Test

class SpamDownloadPolicyTest {
    @Test fun existingInstallsKeepAutomaticUpdatesAndLimitedNetworksFailClosed() {
        assertEquals(SpamDownloadPolicy.AnyConnection, SpamDownloadPolicy.stored(null))
        assertEquals(SpamDownloadPolicy.Manual, SpamDownloadPolicy.stored("Manual"))
        assertTrue(SpamDownloadPolicy.AnyConnection.allowsBackground(true))
        assertFalse(SpamDownloadPolicy.Manual.allowsBackground(false))
        assertFalse(SpamDownloadPolicy.Unmetered.allowsBackground(true))
        assertFalse(SpamDownloadPolicy.Unmetered.allowsBackground(null))
        assertTrue(SpamDownloadPolicy.Unmetered.allowsBackground(false))
    }
}
