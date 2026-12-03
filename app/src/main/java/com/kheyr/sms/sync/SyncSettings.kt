package com.kheyr.sms.sync

import java.time.Instant

/**
 * User-controlled sync preferences. Sync is disabled until explicitly enabled.
 */
data class SyncSettings(
    val enabled: Boolean = false,
    val deviceId: String? = null,
    val lastSuccessfulUploadAt: Instant? = null,
    /**
     * Opt-in unencrypted sync. When true the uploader sends the SMS body as
     * `plaintext_body` instead of ciphertext so the server can score it for spam.
     * Off by default; already-uploaded messages are not re-sent.
     */
    val plaintextUploads: Boolean = false,
) {
    val canUpload: Boolean get() = enabled && !deviceId.isNullOrBlank()
}
