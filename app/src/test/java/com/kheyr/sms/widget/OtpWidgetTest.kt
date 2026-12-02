package com.kheyr.sms.widget

import android.content.Context
import android.widget.FrameLayout
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.CopyCodeActivity
import com.kheyr.sms.R
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.data.MessageDirection
import com.kheyr.sms.data.MessageStatus
import com.kheyr.sms.data.SmsMessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OtpWidgetTest {
    @Test fun widgetAndTapFollowNewestIncomingOtpAcrossOtherSmsAndTimestampTies() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.smsDao()
            val message = SmsMessageEntity(threadId = 1, address = "BANK", body = "Order 943221",
                timestamp = Instant.EPOCH, direction = MessageDirection.Incoming, status = MessageStatus.Received, read = false)
            fun assertWidget(expected: String?, id: Long? = null) {
                val otp = OtpWidgetProvider.latestFrom(dao)
                val layout = OtpWidgetProvider.views(context, otp).apply(context, FrameLayout(context))
                val text = layout.findViewById<TextView>(R.id.widget_code).text.toString()
                assertEquals(expected ?: context.getString(R.string.otp_widget_empty), text)
                if (expected == null) {
                    assertNull(otp)
                } else {
                    val intent = OtpWidgetProvider.copyIntent(context, requireNotNull(otp))
                    assertEquals(id.toString(), intent.data?.lastPathSegment)
                    assertEquals(expected, intent.getStringExtra(CopyCodeActivity.EXTRA_CODE))
                }
            }
            dao.insertIncomingSms(message)
            assertWidget(null)
            val first = dao.insertIncomingSms(message.copy(body = "رمز پویا: ۰۰۱۲۳۴"))
            assertWidget("001234", first)
            val second = dao.insertIncomingSms(message.copy(body = "Your login code is 543210"))
            assertWidget("543210", second)
            dao.insertIncomingSms(message.copy(body = "Receipt 999999", timestamp = Instant.ofEpochSecond(1)))
            dao.insertOutgoingSms(message.copy(body = "OTP: 828282", timestamp = Instant.ofEpochSecond(2)))
            assertWidget("543210", second)
        } finally {
            db.close()
        }
    }
}
