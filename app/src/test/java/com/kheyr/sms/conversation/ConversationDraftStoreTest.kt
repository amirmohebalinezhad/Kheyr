package com.kheyr.sms.conversation

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConversationDraftStoreTest {
    @Test fun importingTemplatesMergesWithRecentChangesAndNeverReadsOrWritesConversationDrafts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("quick-reply-merge", Context.MODE_PRIVATE)
        val store = ConversationDraftStore(prefs)
        store.save(42, "a different private draft")
        store.setQuickReply("Existing", true)
        val imported = QuickReplyFile.decode(QuickReplyFile.encode(listOf("Existing", "New")).inputStream())
        store.setQuickReply("Added while previewing", true)
        val expected = listOf("Existing", "Added while previewing", "New")
        assertEquals(expected, store.importQuickReplies(imported))
        assertEquals(expected, store.importQuickReplies(imported))
        assertEquals(expected, ConversationDraftStore(prefs).quickReplies())
        assertEquals("a different private draft", store.read(42))
    }

    @Test fun scopedIndicatorsNeverReadBodiesWhenHiddenAndUpdateOnlyEditedOrEnteringRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val original = context.getSharedPreferences("indicators", Context.MODE_PRIVATE)
        original.edit().putString("7", "legacy draft").putString("4", "mine").putString("98", "offscreen").commit()
        val reads = mutableListOf<String>()
        val monitored = object : SharedPreferences by original {
            override fun getAll(): MutableMap<String, *> = error("no full encrypted store scan")
            override fun getString(key: String?, defValue: String?): String? {
                if (key?.toLongOrNull() != null) reads += key
                return original.getString(key, defValue)
            }
        }
        val store = ConversationDraftStore(monitored)
        val visible = MutableStateFlow(setOf(7L, 4L))
        val hidden = store.indicators(flowOf(visible.value), false).first()
        assertEquals(mapOf(7L to DraftIndicator(null), 4L to DraftIndicator(null)), hidden)
        assertEquals(emptyList<String>(), reads)
        val changes = Channel<Map<Long, DraftIndicator>>(Channel.UNLIMITED)
        val collector = launch { store.indicators(visible, true).collect { changes.send(it) } }
        try {
            assertEquals("legacy draft", changes.receive()[7L]?.snippet)
            assertEquals(setOf("7", "4"), reads.toSet())
            reads.clear()
            store.save(4L, "new\nbody")
            assertEquals("new body", changes.receive()[4L]?.snippet)
            assertEquals(listOf("4"), reads)
            reads.clear()
            visible.value = setOf(7L, 98L)
            assertEquals(setOf(7L, 98L), changes.receive().keys)
            assertEquals(listOf("98"), reads)
            store.clearSubmitted(7L, "legacy draft")
            assertEquals(setOf(98L), changes.receive().keys)
        } finally { collector.cancel() }
    }
    @Test fun listReactsToNewRecipientEditsAndRemovalsWithoutAnyMessages() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("draft-list-test", Context.MODE_PRIVATE)
        val store = ConversationDraftStore(prefs)
        val snapshots = mutableListOf<List<ConversationDraft>>()
        val observer = launch(start = CoroutineStart.UNDISPATCHED) { store.drafts.take(3).toList(snapshots) }
        store.save(42, "hello", "+12025550134", "Mary")
        yield()
        val item = ConversationDraftStore(prefs).list().single()
        assertEquals("+12025550134", item.address)
        assertEquals("Mary", item.displayName)
        store.clearSubmitted(42, item.body)
        observer.join()
        assertEquals(listOf(0, 1, 0), snapshots.map { it.size })
        assertEquals(false, prefs.contains("recipient:42"))
    }

    @Test fun legacyNumericOnlyDraftsRemainReadableAndCanBeReassignedWithoutReplacingAnotherDraft() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("old-draft-test", Context.MODE_PRIVATE)
        prefs.edit().putString("31", "old").putString("quick_replies", "[\"hi\"]").commit()
        val store = ConversationDraftStore(prefs)
        assertEquals(31L, store.list().single().threadId)
        store.save(35, "current", "+12025550134", "Mary")
        assertEquals("current\nold", store.assignRecipient(31, 35, "+12025550134", "Mary"))
        assertEquals("current\nold", store.assignRecipient(31, 35, "+12025550134", "Mary"))
        assertEquals(35L, store.list().single().threadId)
        assertEquals(listOf("hi"), store.quickReplies())
        assertEquals("current\nold", store.openBody(35, null))
    }
    @Test
    fun reusableRepliesPreserveMultilineTextAcrossReopensAndDeleteIndependentlyOfDrafts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("quick-reply-test", Context.MODE_PRIVATE)
        val store = ConversationDraftStore(prefs)
        store.save(42, "unsent")
        val reply = "سلام\nتا پنج دقیقه دیگر"
        store.setQuickReply(reply, true)
        store.setQuickReply(reply, true)
        assertEquals(listOf(reply), ConversationDraftStore(prefs).quickReplies())
        assertEquals(emptyList<String>(), store.setQuickReply(reply, false))
        assertEquals("unsent", store.read(42))
    }

    @Test
    fun reopenRestoresIndependentDraftsAndSharedTextIsAppended() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("draft-test-restore", Context.MODE_PRIVATE)
        val first = ConversationDraftStore(preferences)
        first.save(1, "پیش‌نویس")
        first.save(2, "دیگر")
        val reopened = ConversationDraftStore(preferences)
        assertEquals("پیش‌نویس", reopened.openBody(1, null))
        assertEquals("پیش‌نویس\nسلام", reopened.openBody(1, "سلام"))
        assertEquals("پیش‌نویس\nسلام", first.read(1))
        assertEquals("دیگر", reopened.read(2))
    }

    @Test
    fun aSuccessfulSubmissionClearsOnlyTheExactUneditedDraft() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ConversationDraftStore(context.getSharedPreferences("draft-test-send", Context.MODE_PRIVATE))
        store.save(1, " first ")
        store.save(2, "other")
        store.save(1, "revised")
        store.clearSubmitted(1, " first ")
        assertEquals("revised", store.read(1))
        store.clearSubmitted(1, "revised")
        assertEquals("", store.read(1))
        assertEquals("other", store.read(2))
    }
}
