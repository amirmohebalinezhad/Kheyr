package com.kheyr.sms.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.kheyr.sms.R
import com.kheyr.sms.data.MessageDirection
import com.kheyr.sms.data.SmsRepository
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberConversationExport(repository: SmsRepository, onStatus: (String) -> Unit): (Long) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingThread by rememberSaveable { mutableStateOf<Long?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val threadId = pendingThread
        pendingThread = null
        if (uri != null && threadId != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val messages = repository.loadLocalMessages(threadId)
                    val dateFormat = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                        .withLocale(context.resources.configuration.locales[0])
                        .withZone(ZoneId.systemDefault())
                    val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                    stream.bufferedWriter(Charsets.UTF_8).use { writer ->
                        for (message in messages) {
                            val label = context.getString(if (message.direction == MessageDirection.Outgoing) {
                                R.string.export_to_address
                            } else R.string.export_from_address, message.address)
                            writer.appendLine("${dateFormat.format(message.timestamp)}  ·  $label")
                            writer.appendLine(message.body)
                            writer.newLine()
                        }
                    }
                }
                onStatus(context.getString(R.string.export_chat_saved))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onStatus(context.getString(R.string.export_chat_failed))
            }
        }
    }
    return { id ->
        pendingThread = id
        try {
            picker.launch("Kheyr-${LocalDate.now()}.txt")
        } catch (_: ActivityNotFoundException) {
            pendingThread = null
            onStatus(context.getString(R.string.export_picker_missing))
        }
    }
}
