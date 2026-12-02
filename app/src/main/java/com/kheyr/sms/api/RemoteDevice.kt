package com.kheyr.sms.api

import org.json.JSONObject

/** A device registered to the signed-in account, as returned by GET /api/v1/devices. */
data class RemoteDevice(
    val id: String,
    val name: String,
    val type: String,        // "android" | "desktop"
    val platform: String,    // "Windows" | "MacOS" | "Linux" | "android"
    val lastActiveAtEpochSeconds: Long?,
) {
    val isDesktop: Boolean get() = type.equals("desktop", ignoreCase = true)
}

internal fun parseDeviceList(response: JSONObject?): List<RemoteDevice>? {
    val devices = response?.optJSONArray("devices") ?: return null
    return buildList {
        for (index in 0 until devices.length()) {
            val row = devices.optJSONObject(index) ?: return null
            val id = row.optString("device_id").takeIf { it.isNotBlank() && !row.isNull("device_id") } ?: return null
            val type = row.optString("device_type").takeIf { it.isNotBlank() && !row.isNull("device_type") } ?: return null
            add(RemoteDevice(id, row.optString("device_name"), type, row.optString("platform"),
                row.optLong("last_active_at").takeIf { it in 1..Long.MAX_VALUE / 1000 }))
        }
    }
}
