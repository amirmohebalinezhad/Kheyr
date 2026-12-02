package com.kheyr.sms.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MessageSelectionClipboardTest {
    @Test fun eitherHandleDirectionExtractsTheSameLogicalMultilineBidiTextAndWhitespace() {
        val chosen = " ۰۰۱\nA🙂\u200cب "
        val body = "قبل" + chosen + "after"
        val start = body.indexOf(chosen)
        val end = start + chosen.length
        assertEquals(chosen, selectedMessageText(body, TextRange(start, end)))
        assertEquals(chosen, selectedMessageText(body, TextRange(end, start)))
        assertEquals(" ", selectedMessageText(body, TextRange(start, start + 1)))
        assertNull(selectedMessageText(body, TextRange(end)))
        assertNull(selectedMessageText(body, TextRange(0, body.length + 1)))
    }

    @Test fun bothClipboardEntryPointsWriteOnlySensitivePlainText() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val system = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val writer = MessageSelectionClipboard(context, "Selected text")
        val sample = " ۰۱۲\ntext"
        writer.setText(AnnotatedString(sample))
        fun verify() {
            val clip = requireNotNull(system.primaryClip)
            assertEquals(sample, clip.getItemAt(0).text)
            assertTrue(clip.description.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        }
        verify()
        writer.setClip(ClipEntry(ClipData.newPlainText("old", sample)))
        verify()
        assertNull(writer.getText())
    }
}
