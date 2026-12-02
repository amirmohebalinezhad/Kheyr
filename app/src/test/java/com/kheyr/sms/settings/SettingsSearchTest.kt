package com.kheyr.sms.settings

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class SettingsSearchTest {
    @Test fun everyCategoryAndEveryDisplayedTitleHasAnOfflineTarget() {
        assertEquals(SettingsCategory.entries.toSet(), SettingsTopic.entries.map { it.category }.toSet())
        for (topic in SettingsTopic.entries) {
            assertEquals(topic, SettingsTopic.search(topic.title(Locale.ENGLISH), true).first())
            assertEquals(topic, SettingsTopic.search(topic.title(Locale.forLanguageTag("fa")), true).first())
        }
    }

    @Test fun bilingualKeywordsCompoundsAndReorderedWordsFindTheActualFeature() {
        assertTrue(SettingsTopic.InboxPreviews in SettingsTopic.search("پيش نمايش صندوق", true))
        assertTrue(SettingsTopic.SendSim in SettingsTopic.search("سيمكارت", true))
        assertTrue(SettingsTopic.SendingOptions in SettingsTopic.search("cost multipart", true))
        assertTrue(SettingsTopic.Calendar in SettingsTopic.search("تَقویم میلادی", true))
        assertEquals(SettingsTopic.Blocked, SettingsTopic.search("unblock", true).first())
    }

    @Test fun unavailableLanguageSettingEmptyAndUnrelatedTermsYieldNoResult() {
        assertTrue(SettingsTopic.search("app language", false).isEmpty())
        assertTrue(SettingsTopic.search("!?", true).isEmpty())
        assertTrue(SettingsTopic.search("photocopier", true).isEmpty())
    }
}
