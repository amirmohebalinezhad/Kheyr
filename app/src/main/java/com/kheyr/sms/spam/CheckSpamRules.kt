package com.kheyr.sms.spam

import android.content.Context
import com.kheyr.sms.api.KheyrApiService
import com.kheyr.sms.domain.SpamRuleSet
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.receiver.PreferencesSpamRulesProvider

internal enum class RuleCheckOutcome { Updated, Current, Unavailable, Invalid }

internal class CheckSpamRules(context: Context) {
    private val app = context.applicationContext
    private val preferences = AppPreferences(app)

    fun active(): SpamRuleSet =
        PreferencesSpamRulesProvider(preferences, BundledSpamRuleSet.load(app)).activeRuleSet()

    fun check(fetch: () -> SpamRuleSet? = { KheyrApiService.create(preferences).fetchSpamRules() }): RuleCheckOutcome {
        val candidate = fetch() ?: return RuleCheckOutcome.Unavailable
        synchronized(updateLock) {
            val current = active()
            if (candidate.version <= current.version) return RuleCheckOutcome.Current
            val result = SpamRuleDownloader().validate(current, candidate)
            val updated = result.ruleSet ?: return RuleCheckOutcome.Invalid
            preferences.saveSpamRuleSet(updated)
            return RuleCheckOutcome.Updated
        }
    }

    private companion object {
        val updateLock = Any()
    }
}
