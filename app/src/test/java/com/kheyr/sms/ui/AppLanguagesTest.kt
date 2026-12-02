package com.kheyr.sms.ui

import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.R
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
class AppLanguagesTest {
    @Test fun androidListsBothLanguagesAndPersianSettingsUseRtlResources() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val languages = context.resources.getXml(R.xml.app_locales).use { xml ->
            buildList {
                while (xml.next() != XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType == XmlPullParser.START_TAG && xml.name == "locale") {
                        add(xml.getAttributeValue("http://schemas.android.com/apk/res/android", "name"))
                    }
                }
            }
        }
        assertEquals(listOf("en", "fa"), languages)
        val configuration = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag("fa")) }
        val persian = context.createConfigurationContext(configuration)
        assertEquals("زبان برنامه", persian.getString(R.string.app_language_title))
        assertEquals(View.LAYOUT_DIRECTION_RTL, persian.resources.configuration.layoutDirection)
    }
}
