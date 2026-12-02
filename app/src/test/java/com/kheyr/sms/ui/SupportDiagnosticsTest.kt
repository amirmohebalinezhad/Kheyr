package com.kheyr.sms.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.BuildConfig
import com.kheyr.sms.preferences.AppPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SupportDiagnosticsTest {
    @Test fun diagnosticsShowCapabilitiesWithoutAccountInformation() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val preferences = AppPreferences(context)
        preferences.userPhone = "+989112345678"
        preferences.saveAuthTokens("private-test-token", "private-refresh-token")
        val report = supportDiagnostics(context)
        assertTrue(report.contains(BuildConfig.VERSION_NAME))
        assertTrue(report.lineSequence().count() == 7)
        assertFalse(report.contains("989112345678"))
        assertFalse(report.contains("private-"))
    }
}
