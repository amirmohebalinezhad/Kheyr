package com.kheyr.sms.domain

import org.junit.Assert.*
import org.junit.Test

class SpamEvidenceTest {
    @Test fun recordsOnlyReceiptTimeTypesWeightsAndThreshold() {
        val pack = SpamRuleSet(8, 60, listOf(
            SpamRule("sensitive-rule-id", SpamRuleType.MessageKeyword, "private-phrase", 35),
            SpamRule("second", SpamRuleType.MessageKeyword, "private", 28),
            SpamRule("address", SpamRuleType.SenderExact, "private-sender", -2),
            SpamRule("disabled", SpamRuleType.MessageKeyword, "private", 300, enabled = false),
        ))
        val first = SpamScorer(pack).score("private-sender", "private-phrase", false)
        val evidence = first.evidence!!
        val encoded = evidence.encode()
        val later = SpamScorer(pack.copy(threshold = 70)).score("private-sender", "private-phrase", false)
        assertEquals(SpamClassification.Suspicious, later.classification)
        assertEquals(SpamClassification.Spam, evidence.classification)
        assertEquals(61, first.total)
        assertFalse(encoded.contains("private") || encoded.contains("sensitive-rule-id"))
        assertEquals(mapOf(SpamRuleType.MessageKeyword to 63, SpamRuleType.SenderExact to -2), evidence.weights)
        assertEquals(first.evidence, SpamEvidence.decode(encoded))
        assertEquals(60, SpamEvidence.decode(encoded)?.threshold)
    }

    @Test fun trustedOverrideUnknownLegacyAndZeroMatchesStayDistinct() {
        val pack = SpamRuleSet(1, 70, listOf(
            SpamRule("trusted", SpamRuleType.KnownSafeSender, "Bank", -100),
            SpamRule("word", SpamRuleType.MessageKeyword, "ad", 90),
        ))
        val scorer = SpamScorer(pack)
        val safe = scorer.score("Bank", "ad", true)
        assertEquals(0, safe.total)
        val trusted = safe.evidence!!
        assertEquals(mapOf(SpamRuleType.KnownSafeSender to 0), trusted.weights)
        assertEquals(trusted, SpamEvidence.decode(trusted.encode()))
        val none = scorer.score("Other", "plain", false).evidence!!
        assertTrue(none.weights.isEmpty())
        assertEquals(none, SpamEvidence.decode(none.encode()))
        assertNull(SpamEvidence.decode(null))
        assertNull(SpamEvidence.decode("1|2|70|Spam|UnknownRule=34"))
    }
}
