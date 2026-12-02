package com.kheyr.sms.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R

// Keep Compose's Android selection handles, but offer only the explicit local Copy button.
private object SelectionDialogToolbar : TextToolbar {
    override val status = TextToolbarStatus.Hidden
    override fun hide() = Unit
    override fun showMenu(rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?) = Unit
}

@Composable
internal fun MessageTextSelectionDialog(body: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val label = stringResource(R.string.message_text_selection_label)
    val clipboard = remember(context, label) { MessageSelectionClipboard(context, label) }
    // Keep message content in memory only, and discard this selection when the SMS changes or re-hides.
    var field by remember(body) { mutableStateOf(TextFieldValue(body)) }
    val selection = selectedMessageText(body, field.selection)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.message_select_part)) },
        text = {
            Column {
                Text(stringResource(R.string.message_select_part_hint), style = MaterialTheme.typography.bodySmall)
                CompositionLocalProvider(LocalClipboardManager provides clipboard, LocalTextToolbar provides SelectionDialogToolbar) {
                    OutlinedTextField(
                        value = field,
                        onValueChange = { if (it.text == body) field = it },
                        readOnly = true,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp, max = 320.dp),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = MessageTextDirection.resolve(body)),
                    )
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
        confirmButton = {
            TextButton(enabled = selection != null, onClick = {
                selection?.let { clipboard.setText(AnnotatedString(it)); onDismiss() }
            }) { Text(stringResource(R.string.copy_value)) }
        },
    )
}
