package com.kheyr.sms

import android.content.Intent
import android.net.Uri
import android.text.SpannableString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SendToRequestTest {
    @Test fun launcherShortcutAlwaysStartsAnEmptyDraft() {
        val intent = Intent(NewMessageShortcutActivity.ACTION_NEW_MESSAGE, Uri.parse("sms:12345"))
            .putExtra(Intent.EXTRA_TEXT, "unexpected")
        assertEquals(SendToRequest(null, null), sendToRequestFrom(intent))
    }

    @Test fun sharingTextAlwaysOpensRecipientSelection() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            setDataAndType(Uri.parse("sms:12345"), "text/plain")
            putExtra(Intent.EXTRA_TEXT, SpannableString("سلام\n123"))
        }
        assertEquals(SendToRequest(null, "سلام\n123"), sendToRequestFrom(intent))
    }

    @Test fun recipientlessSmsLinksKeepTheirPercentEncodedBody() {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("sms:?body=A%26B%25"))
        assertEquals(SendToRequest(null, "A&B%"), sendToRequestFrom(intent))
    }

    @Test fun addressedSendToStillPrefillsTheRecipientAndBody() {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:%2B98912?body=Hi"))
        assertEquals(SendToRequest("+98912", "Hi"), sendToRequestFrom(intent))
    }

    @Test fun aDraftForAOneWayIdOffersARecipientPicker() {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:BANK24?body=Hello"))
        assertEquals(SendToRequest(null, "Hello"), sendToRequestFrom(intent))
    }

    @Test fun emptyOrNontextSharesDoNotOpenTheComposer() {
        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "  ")
        assertNull(sendToRequestFrom(share))
        share.setType("image/png").putExtra(Intent.EXTRA_TEXT, "photo")
        assertNull(sendToRequestFrom(share))
    }
}
