package com.kheyr.sms.ui

import android.content.Context
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import com.kheyr.sms.util.copySensitiveText

/** Read-only selection never needs a clipboard read. Hardware and accessibility Copy use this writer too. */
internal class MessageSelectionClipboard(private val context: Context, private val label: String) : ClipboardManager {
    override fun getText(): AnnotatedString? = null
    override fun setText(annotatedString: AnnotatedString) = copySensitiveText(context, annotatedString.text, label)
    override fun setClip(clipEntry: ClipEntry?) {
        val clip = clipEntry?.clipData ?: return
        if (clip.itemCount == 1) clip.getItemAt(0).text?.let { copySensitiveText(context, it.toString(), label) }
    }
}

internal fun selectedMessageText(body: String, selection: TextRange): String? =
    if (selection.collapsed || selection.min < 0 || selection.max > body.length) null
    else body.substring(selection.min, selection.max)
