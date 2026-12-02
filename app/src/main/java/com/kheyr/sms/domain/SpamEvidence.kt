package com.kheyr.sms.domain

/** Only numeric weights and known rule types leave the scorer. Patterns, IDs and matched text stay out of storage. */
data class SpamEvidence(
    val version: Int,
    val threshold: Int,
    val classification: SpamClassification,
    val weights: Map<SpamRuleType, Int>,
) {
    fun encode(): String {
        val reasons = weights.entries.joinToString(",") { (type, points) -> "${type.name}=$points" }
        return "1|$version|$threshold|${classification.name}|$reasons"
    }

    companion object {
        fun decode(encoded: String?): SpamEvidence? {
            if (encoded == null || encoded.length > 1024) return null
            val fields = encoded.split('|')
            if (fields.size != 5 || fields[0] != "1") return null
            return try {
                val reasons = if (fields[4].isEmpty()) emptyMap() else fields[4].split(',').associate { entry ->
                    SpamRuleType.valueOf(entry.substringBefore('=')) to entry.substringAfter('=').toInt()
                }
                SpamEvidence(fields[1].toInt(), fields[2].toInt(), SpamClassification.valueOf(fields[3]), reasons)
            } catch (_: IllegalArgumentException) { null }
        }
    }
}
