package com.kheyr.sms.spam

import com.kheyr.sms.domain.SpamClassification
import com.kheyr.sms.domain.SpamEvidence
import com.kheyr.sms.domain.SpamRule
import com.kheyr.sms.domain.SpamRuleSet
import com.kheyr.sms.domain.SpamRuleType
import com.kheyr.sms.domain.SpamScorer
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpamRuleRescanTest {
    private val rules = SpamRuleSet(
        version = 4,
        threshold = 70,
        rules = listOf(
            SpamRule("prize", SpamRuleType.MessageKeyword, "prize", 80),
            SpamRule("sale", SpamRuleType.MessageKeyword, "sale", 50),
            SpamRule("safe", SpamRuleType.KnownSafeSender, "+198", 0),
        ),
    )

    @Test fun scanKeepsOnlySpamFindingsAndAssessesEveryMessage() {
        val messages = listOf(
            message(1, "+111", "you won a prize", "2026-01-01T00:00:00Z"),
            message(2, "+222", "big sale", "2026-01-02T00:00:00Z"),
            message(3, "+198", "prize sale", "2026-01-03T00:00:00Z"),
            message(4, "+333", "hello", "2026-01-04T00:00:00Z"),
        )

        val preview = SpamRuleRescan { SpamScorer(it) }.scan(messages, rules) { false }

        assertEquals(4, preview.scanned)
        assertEquals(listOf(1L), preview.spam.map { it.message.messageId })
        assertEquals(4, preview.assessments.size)

        val spamAssessment = preview.assessments.single { it.messageId == 1L }
        assertEquals(80, spamAssessment.score)
        val evidence = SpamEvidence.decode(spamAssessment.evidence)!!
        assertEquals(4, evidence.version)
        assertEquals(SpamClassification.Spam, evidence.classification)

        val safeAssessment = preview.assessments.single { it.messageId == 3L }
        assertEquals(0, safeAssessment.score)
        assertEquals(SpamClassification.Normal, SpamEvidence.decode(safeAssessment.evidence)!!.classification)
    }

    @Test fun senderNotInContactsUsesTheSameContactTestAsTheReceivePath() {
        val contactSensitive = SpamRuleSet(
            version = 2,
            threshold = 70,
            rules = listOf(
                SpamRule("unknown", SpamRuleType.SenderNotInContacts, null, 40),
                SpamRule("prize", SpamRuleType.MessageKeyword, "prize", 40),
            ),
        )
        val messages = listOf(message(1, "+111", "a prize", "2026-01-01T00:00:00Z"))
        val rescan = SpamRuleRescan { SpamScorer(it) }

        assertEquals(SpamClassification.Spam, rescan.scan(messages, contactSensitive) { false }.spam.single().score.classification)
        assertTrue(rescan.scan(messages, contactSensitive) { true }.spam.isEmpty())
    }

    @Test fun orderingFollowsTheSelectedSort() {
        val messages = listOf(
            message(1, "+111", "spam", "2026-01-03T00:00:00Z"),
            message(2, "+222", "spam big", "2026-01-01T00:00:00Z"),
            message(3, "+333", "spam small", "2026-01-02T00:00:00Z"),
        )
        val sortingRules = SpamRuleSet(
            version = 1,
            threshold = 70,
            rules = listOf(
                SpamRule("spam", SpamRuleType.MessageKeyword, "spam", 80),
                SpamRule("big", SpamRuleType.MessageKeyword, "big", 30),
                SpamRule("small", SpamRuleType.MessageKeyword, "small", 10),
            ),
        )
        val preview = SpamRuleRescan { SpamScorer(it) }.scan(messages, sortingRules) { false }

        assertEquals(listOf(1L, 3L, 2L), preview.ordered(SpamRescanSort.Newest).map { it.message.messageId })
        assertEquals(listOf(2L, 3L, 1L), preview.ordered(SpamRescanSort.HighestScore).map { it.message.messageId })
        assertEquals(listOf(1L, 3L, 2L), preview.ordered(SpamRescanSort.LowestScore).map { it.message.messageId })
    }

    private fun message(id: Long, address: String, body: String, at: String) = SpamRescanMessage(
        messageId = id,
        threadId = id,
        address = address,
        displayName = address,
        body = body,
        timestamp = Instant.parse(at),
        previousRuleVersion = null,
    )
}
