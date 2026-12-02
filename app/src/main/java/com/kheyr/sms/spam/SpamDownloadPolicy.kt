package com.kheyr.sms.spam

enum class SpamDownloadPolicy {
    AnyConnection, Unmetered, Manual;

    fun allowsBackground(metered: Boolean?): Boolean = when (this) {
        AnyConnection -> true
        Unmetered -> metered == false
        Manual -> false
    }

    companion object {
        fun stored(value: String?): SpamDownloadPolicy = entries.firstOrNull { it.name == value } ?: AnyConnection
    }
}
