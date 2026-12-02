package com.kheyr.sms.spam

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CheckSpamRulesTest {
    @Test fun failedOrOutdatedDownloadsLeaveTheLastValidatedPackActive() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val updater = CheckSpamRules(context)
        val original = updater.active()
        val newer = original.copy(version = original.version + 1)
        assertEquals(RuleCheckOutcome.Unavailable, updater.check { null })
        assertEquals(RuleCheckOutcome.Invalid, updater.check { newer.copy(rules = emptyList()) })
        assertEquals(original.version, updater.active().version)
        assertEquals(RuleCheckOutcome.Updated, updater.check { newer })
        assertEquals(RuleCheckOutcome.Current, updater.check { original })
        assertEquals(newer.version, CheckSpamRules(context).active().version)
    }
}
