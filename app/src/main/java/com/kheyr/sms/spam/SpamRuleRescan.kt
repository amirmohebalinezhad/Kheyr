package com.kheyr.sms.spam

import com.kheyr.sms.domain.SpamClassification
import com.kheyr.sms.domain.SpamRuleSet
import com.kheyr.sms.domain.SpamScore
import com.kheyr.sms.domain.SpamScorer
import com.kheyr.sms.domain.SpamScorerCache
import java.time.Instant

enum class SpamRescanSort { Newest, HighestScore, LowestScore }

/**
 * An incoming message the preview may re-score. The previous verdict's rule version is kept so the
 * UI can distinguish a message that was never checked from one an older pack already judged.
 */
data class SpamRescanMessage(
    val messageId: Long,
    val threadId: Long,
    val address: String,
    val displayName: String,
    val body: String,
    val timestamp: Instant,
    val previousRuleVersion: Int?,
)

data class SpamRescanFinding(
    val message: SpamRescanMessage,
    val score: SpamScore,
)

/**
 * What to write back for a rescanned message once the user confirms. Every scanned message gets
 * one, not only the spam matches: that is what stops a later preview from checking the same
 * messages again and what records the user's "leave these alone" choice for deselected rows.
 */
data class SpamRescanAssessment(
    val messageId: Long,
    val evidence: String,
    val score: Int,
    val category: String?,
)

data class SpamRescanPreview(
    val ruleVersion: Int,
    val scanned: Int,
    val spam: List<SpamRescanFinding>,
    val assessments: List<SpamRescanAssessment>,
) {
    fun ordered(sort: SpamRescanSort): List<SpamRescanFinding> = when (sort) {
        SpamRescanSort.Newest -> spam.sortedWith(
            compareByDescending<SpamRescanFinding> { it.message.timestamp }
                .thenByDescending { it.message.messageId },
        )
        SpamRescanSort.HighestScore -> spam.sortedWith(
            compareByDescending<SpamRescanFinding> { it.score.total }
                .thenByDescending { it.message.timestamp }
                .thenByDescending { it.message.messageId },
        )
        SpamRescanSort.LowestScore -> spam.sortedWith(
            compareBy<SpamRescanFinding> { it.score.total }
                .thenByDescending { it.message.timestamp }
                .thenByDescending { it.message.messageId },
        )
    }
}

/**
 * Re-runs one rule pack over older messages so a newly downloaded pack can catch spam that arrived
 * before it. The scoring itself is [SpamScorer]'s; this class only turns the verdicts into the
 * preview rows and the per-message assessments to persist.
 */
class SpamRuleRescan(
    private val scorerFor: (SpamRuleSet) -> SpamScorer = { SpamScorerCache.scorerFor(it) },
) {
    fun scan(
        messages: List<SpamRescanMessage>,
        ruleSet: SpamRuleSet,
        isContact: (String) -> Boolean,
    ): SpamRescanPreview {
        val scorer = scorerFor(ruleSet)
        val findings = messages.map { message ->
            SpamRescanFinding(
                message = message,
                score = scorer.score(message.address, message.body, isContact(message.address)),
            )
        }
        return SpamRescanPreview(
            ruleVersion = ruleSet.version,
            scanned = findings.size,
            spam = findings.filter { it.score.classification == SpamClassification.Spam },
            assessments = findings.map { finding ->
                SpamRescanAssessment(
                    messageId = finding.message.messageId,
                    evidence = requireNotNull(finding.score.evidence) { "A scored message must carry evidence" }.encode(),
                    score = finding.score.total,
                    category = finding.score.category,
                )
            },
        )
    }
}
