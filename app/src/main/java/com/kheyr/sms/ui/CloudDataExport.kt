package com.kheyr.sms.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.kheyr.sms.R
import com.kheyr.sms.api.ApiConfig
import com.kheyr.sms.api.KheyrApiService
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberCloudDataExport(api: KheyrApiService, onStatus: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && !saving) {
            saving = true
            scope.launch {
                try {
                    val saved = withContext(Dispatchers.IO) {
                        val payload = api.exportCloudData() ?: return@withContext false
                        // Open the destination only after the authenticated export succeeds.
                        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                        stream.bufferedWriter(Charsets.UTF_8).use { it.write(payload.toString(2)) }
                        true
                    }
                    onStatus(context.getString(if (saved) R.string.cloud_export_saved else R.string.cloud_export_fetch_failed))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    onStatus(context.getString(R.string.cloud_export_write_failed))
                } finally {
                    saving = false
                }
            }
        }
    }
    return {
        when {
            saving -> onStatus(context.getString(R.string.cloud_export_in_progress))
            !ApiConfig.isConfigured -> onStatus(context.getString(R.string.cloud_export_unavailable))
            else -> try {
                picker.launch("Kheyr-account-${LocalDate.now()}.json")
            } catch (_: ActivityNotFoundException) {
                onStatus(context.getString(R.string.export_picker_missing))
            }
        }
    }
}
