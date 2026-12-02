package com.kheyr.sms.api

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteDeviceListTest {
    @Test fun distinguishesVerifiedEmptyAccountsFromIncompleteOrFailedResponses() {
        assertNull(parseDeviceList(null))
        assertNull(parseDeviceList(JSONObject()))
        assertNull(parseDeviceList(JSONObject("""{"devices":[{"device_type":"desktop"}]}""")))
        assertEquals(emptyList<RemoteDevice>(), parseDeviceList(JSONObject("""{"devices":[]}""")))
        val device = parseDeviceList(JSONObject("""{"devices":[{"device_id":"one","device_type":"desktop","last_active_at":123}]}"""))!!.single()
        assertEquals("one", device.id)
        assertEquals(123L, device.lastActiveAtEpochSeconds)
    }
}
