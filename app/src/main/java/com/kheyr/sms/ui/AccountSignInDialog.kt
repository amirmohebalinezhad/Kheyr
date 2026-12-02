package com.kheyr.sms.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.api.ApiConfig
import com.kheyr.sms.api.AuthTokenResponse
import com.kheyr.sms.api.KheyrApiService
import com.kheyr.sms.auth.OtpVerificationState
import com.kheyr.sms.auth.PhoneLoginRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AccountSignInDialog(
    api: KheyrApiService,
    onSignedIn: (String, AuthTokenResponse) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var phoneInput by remember { mutableStateOf("") }
    var codeInput by remember { mutableStateOf("") }
    var requestedFor by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }
    val phone = PhoneLoginRequest(phoneInput).normalized
    val code = OtpVerificationState(codeInput).normalizedCode
    val verifying = requestedFor != null && phone == requestedFor

    fun submit(resend: Boolean = false) {
        val destination = phone ?: return
        if (busy || !ApiConfig.isConfigured) return
        val verification = if (verifying && !resend) code ?: return else null
        busy = true
        status = R.string.account_sign_in_wait
        scope.launch {
            try {
                if (verification == null) {
                    if (withContext(Dispatchers.IO) { api.requestOtp(destination) }) {
                        requestedFor = destination
                        codeInput = ""
                        status = R.string.account_sign_in_code_sent
                    } else status = R.string.account_sign_in_request_failed
                } else {
                    val tokens = withContext(Dispatchers.IO) { api.verifyOtp(destination, verification) }
                    if (tokens == null) status = R.string.account_sign_in_verify_failed
                    else onSignedIn(destination, tokens)
                }
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.account_sign_in)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ApiConfig.isConfigured) {
                    OutlinedTextField(phoneInput, { value ->
                        if (PhoneLoginRequest(value).normalized != requestedFor) {
                            requestedFor = null
                            codeInput = ""
                            status = null
                        }
                        phoneInput = value
                    }, label = { Text(stringResource(R.string.account_sign_in_phone)) },
                        supportingText = { Text(stringResource(R.string.account_sign_in_phone_format)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, enabled = !busy)
                    if (verifying) {
                        OutlinedTextField(codeInput, { codeInput = it }, singleLine = true, enabled = !busy,
                            label = { Text(stringResource(R.string.account_sign_in_code)) },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                        TextButton(onClick = { submit(resend = true) }, enabled = !busy) {
                            Text(stringResource(R.string.account_sign_in_resend))
                        }
                    }
                    status?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                } else Text(stringResource(R.string.account_sign_in_unavailable))
            }
        },
        confirmButton = {
            if (ApiConfig.isConfigured) TextButton(onClick = { submit() }, enabled = !busy && phone != null && (!verifying || code != null)) {
                Text(stringResource(if (verifying) R.string.account_sign_in_verify else R.string.account_sign_in_send))
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(android.R.string.cancel)) } },
    )
}
