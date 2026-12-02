package com.kheyr.sms.settings

enum class SettingsCategory { Notifications, UnknownSenders, SpamProtection, DualSim, BaleForwarding, Sync, DesktopDevices, PrivacySecurity, Appearance, About }
object SettingsCategoryOrder {
    val ordered: List<SettingsCategory> = SettingsCategory.entries
}
