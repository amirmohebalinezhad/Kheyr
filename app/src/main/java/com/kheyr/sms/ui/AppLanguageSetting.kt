package com.kheyr.sms.ui

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.kheyr.sms.R

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun AppLanguageSetting() {
    val context = LocalContext.current
    val manager = context.getSystemService(LocaleManager::class.java) ?: return
    val labels = mapOf("" to stringResource(R.string.app_language_system), "fa" to "فارسی", "en" to "English")
    val selected = if (manager.applicationLocales.isEmpty) "" else manager.applicationLocales[0].language
    var choosing by rememberSaveable { mutableStateOf(false) }
    KheyrNavRow(
        icon = KheyrIcons.Chat,
        title = stringResource(R.string.app_language_title),
        subtitle = labels[selected],
        onClick = { choosing = true },
    )
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.app_language_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.app_language_coverage))
                labels.forEach { (tag, label) ->
                    KheyrRadioRow(label, selected == tag, onClick = {
                        choosing = false
                        if (selected != tag) manager.applicationLocales = LocaleList.forLanguageTags(tag)
                    })
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}
