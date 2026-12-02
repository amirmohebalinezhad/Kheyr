package com.kheyr.sms.preferences

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AccountSessionPreferenceTest {
    @Test fun signingInReopensWithAnAccountButRequiresSeparateSyncConsent() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = AppPreferences(context)
        prefs.saveSignedInAccount("+989120000000", "access", "refresh", "device")

        val reopened = AppPreferences(context)
        assertTrue(reopened.signedInState().first())
        assertEquals("+989120000000", reopened.userPhone)
        assertEquals("device", reopened.syncSettings().deviceId)
        assertEquals("access" to "refresh", reopened.authTokens())
        assertFalse(reopened.syncSettings().enabled)

        reopened.clearAuthTokens()
        assertFalse(prefs.signedInState().first())
    }
}
