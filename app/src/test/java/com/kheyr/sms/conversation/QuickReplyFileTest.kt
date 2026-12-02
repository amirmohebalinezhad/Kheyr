package com.kheyr.sms.conversation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QuickReplyFileTest {
    @Test fun exactMultilineTemplatesRoundTripAndDuplicateEntriesMerge() {
        val first = "  سلام\nتا پنج دقیقه دیگر 👋  "
        val second = "Reply with \"yes\" or \\no"
        val data = QuickReplyFile.encode(listOf(first, second, first))
        assertEquals(listOf(first, second), QuickReplyFile.decode(data.inputStream()))
        assertEquals(setOf("format", "version", "replies"), JSONObject(String(data, Charsets.UTF_8)).keys().asSequence().toSet())
    }

    @Test fun invalidEntriesUnsupportedVersionOversizedAndMalformedUtf8AreRejectedAsAWhole() {
        val good = String(QuickReplyFile.encode(listOf("OK")), Charsets.UTF_8)
        val invalid = listOf(
            good.replace("\"OK\"", "\"OK\",42").toByteArray(),
            good.replace("\"OK\"", "\"  \"").toByteArray(),
            good.replace("\"OK\"", "[".repeat(10_000) + "\"OK\"" + "]".repeat(10_000)).toByteArray(),
            JSONObject(good).put("version", 2).toString().toByteArray(),
            (good + " extra").toByteArray(),
            byteArrayOf(0xc3.toByte(), 0x28),
            ByteArray(QuickReplyFile.MAX_BYTES + 1),
        )
        invalid.forEach { bytes ->
            assertThrows(Exception::class.java) { QuickReplyFile.decode(bytes.inputStream()) }
        }
        assertTrue(runCatching { QuickReplyFile.encode(List(501) { "reply" }) }.isFailure)
    }
}
