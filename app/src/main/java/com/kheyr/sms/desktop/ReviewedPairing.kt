package com.kheyr.sms.desktop

internal enum class PairingApproval { Paired, InvalidCode, InvalidName, Unconfirmed }

internal fun approveReviewedPairing(
    content: PairingQrContent,
    deviceName: String,
    nowEpochSeconds: Long,
    approve: (String, String) -> Boolean,
): PairingApproval {
    val qr = PairingQrValidator.validate(content, nowEpochSeconds)
    if (qr !is PairingQrResult.Valid) return PairingApproval.InvalidCode
    val name = deviceName.trim()
    if (name.isEmpty() || name.any(Char::isISOControl)) return PairingApproval.InvalidName
    return if (approve(qr.sessionId, name)) PairingApproval.Paired else PairingApproval.Unconfirmed
}
