package com.kheyr.sms.telephony

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.data.MessageStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SmsPartProgressTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val id = 173L
    private val date = 5000L

    @Test fun outOfOrderAndRepeatedReportsCountExactlyOnceAndKeepFinalDelivery() = runBlocking {
        val attempt = SmsPartProgress.begin(app, id, 3, date)
        val states = mutableListOf<SmsPartAttempt>()
        val projections = mutableListOf<MessageStatus>()
        fun report(index: Int, action: PartReport, count: Int = 3) =
            SmsPartProgress.report(app, id, attempt.token, index, count, action) { state, status ->
                states.add(state)
                status?.let(projections::add)
            }
        report(4, PartReport.Accepted)
        report(-1, PartReport.Accepted)
        report(0, PartReport.Accepted, 4)
        assertTrue(states.isEmpty())
        report(2, PartReport.Delivered)
        report(0, PartReport.Accepted)
        report(0, PartReport.Accepted)
        report(2, PartReport.Accepted)
        assertEquals(2, states.last().accepted)
        assertEquals(1, states.last().delivered)
        assertNull(states.last().status)
        report(0, PartReport.Delivered)
        report(1, PartReport.Delivered)
        assertEquals(MessageStatus.Delivered, states.last().status)
        assertEquals(listOf(MessageStatus.Delivered), projections)
        report(1, PartReport.Accepted)
        assertEquals(MessageStatus.Delivered, states.last().status)
        assertEquals(3, SmsPartProgress.observe(app, id, date).first()?.delivered)
        assertNull(SmsPartProgress.observe(app, id, date + 1).first())
    }

    @Test fun retryDropsOldCallbacksAndAnAcceptedSiblingCannotErasePermanentFailure() = runBlocking {
        val first = SmsPartProgress.begin(app, id, 2, date)
        var result: SmsPartAttempt? = null
        SmsPartProgress.report(app, id, first.token, 1, 2, PartReport.SendFailed) { attempt, _ -> result = attempt }
        SmsPartProgress.report(app, id, first.token, 0, 2, PartReport.Accepted) { attempt, _ -> result = attempt }
        assertEquals(1, result!!.sendFailures)
        assertEquals(1, result!!.accepted)
        assertEquals(MessageStatus.Failed, result!!.status)
        SmsPartProgress.preparing(app, id)
        SmsPartProgress.legacy(app, id) { fail("stale legacy callback during retry") }
        SmsPartProgress.report(app, id, first.token, 1, 2, PartReport.Delivered) { _, _ -> fail("stale carrier callback") }
        val retry = SmsPartProgress.begin(app, id, 1, date)
        assertNotEquals(first.token, retry.token)
        SmsPartProgress.report(app, id, first.token, 0, 2, PartReport.Accepted) { _, _ -> fail("stale callback") }
        SmsPartProgress.report(app, id, retry.token, 0, 1, PartReport.Accepted) { attempt, _ -> result = attempt }
        SmsPartProgress.report(app, id, retry.token, 0, 1, PartReport.DeliveryFailed) { attempt, _ -> result = attempt }
        assertEquals(0, result!!.sendFailures)
        assertEquals(1, result!!.deliveryFailures)
        assertEquals(MessageStatus.Failed, result!!.status)
        SmsPartProgress.forget(app, listOf(id))
        assertNull(SmsPartProgress.observe(app, id, date).first())
        SmsPartProgress.report(app, id, retry.token, 0, 1, PartReport.Delivered) { _, _ -> fail("deleted row") }
    }

    @Test fun interruptsAndLegacyHistoryNeverInventAcceptedOrDeliveredParts() = runBlocking {
        assertNull(SmsPartProgress.observe(app, 999L, date).first())
        val attempt = SmsPartProgress.begin(app, id, 3, date)
        SmsPartProgress.interrupted(app, id, attempt.token)
        val record = requireNotNull(SmsPartProgress.observe(app, id, date).first())
        assertTrue(record.interrupted)
        assertEquals(0, record.accepted)
        assertEquals(0, record.delivered)
        assertNull(record.status)
    }

    @Test fun invalidOrTemporaryDeliveryReportsStayUnknownWhilePermanentRejectionIsRecorded() {
        val action = SmsSender.ACTION_SMS_DELIVERED
        val ok = android.app.Activity.RESULT_OK
        val decider = com.kheyr.sms.receiver.SmsSendStatusDecider
        assertNull(decider.partReport(action, ok, null, hasPdu = true))
        assertNull(decider.partReport(action, ok, 0x20, hasPdu = true))
        assertNull(decider.partReport(action, ok, 0x020000, hasPdu = true))
        assertEquals(PartReport.DeliveryFailed, decider.partReport(action, ok, 0x40, hasPdu = true))
        assertEquals(PartReport.Delivered, decider.partReport(action, ok, null, hasPdu = false))
    }

    @Test fun broadcastIdentitySeparatesRetriesAndPartsWithoutStoringRecipientOrContent() {
        val sender = SmsSender(app)
        val request = SmsSendRequest("09000000000", "private 01234", 7, id, "scheduled", 5)
        val sent = sender.statusIntent(SmsSender.ACTION_SMS_SENT, request, "first", 0, 2)
        val delivered = sender.statusIntent(SmsSender.ACTION_SMS_DELIVERED, request, "first", 0, 2)
        assertNotEquals(sent, delivered)
        assertNotEquals(sent, sender.statusIntent(SmsSender.ACTION_SMS_SENT, request, "retry", 0, 2))
        assertNotEquals(sent, sender.statusIntent(SmsSender.ACTION_SMS_SENT, request, "first", 1, 2))
        assertTrue(sent.isImmutable)
        assertFalse(delivered.isImmutable)
        val intent = shadowOf(delivered).savedIntent
        assertEquals(app.packageName, intent.component?.packageName)
        assertEquals("first", intent.getStringExtra(SmsSender.EXTRA_ATTEMPT))
        assertEquals("scheduled", intent.getStringExtra(SmsSender.EXTRA_SCHEDULE_ID))
        assertEquals(5, intent.getIntExtra(SmsSender.EXTRA_SCHEDULE_REVISION, -1))
        val values = requireNotNull(intent.extras).let { extras -> extras.keySet().map { extras.get(it) } }
        assertFalse(request.body in values)
        assertFalse(request.recipient in values)
    }
}
