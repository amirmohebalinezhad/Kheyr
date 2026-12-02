package com.kheyr.sms.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import okhttp3.HttpUrl

@Composable
internal fun MessageLinkReviewDialog(destination: HttpUrl, onOpen: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.review_link_destination)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(destination.host, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr))
                Text(destination.toString(), style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
        confirmButton = { TextButton(onClick = onOpen) { Text(stringResource(R.string.open_link)) } },
    )
}

internal fun openMessageLink(context: Context, destination: HttpUrl) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(destination.toString())))
    } catch (_: ActivityNotFoundException) {
        showLinkUnavailable(context)
    } catch (_: SecurityException) {
        showLinkUnavailable(context)
    }
}

internal fun showLinkUnavailable(context: Context) {
    Toast.makeText(context, R.string.link_unavailable, Toast.LENGTH_SHORT).show()
}
