package com.kheyr.sms.ui

import com.kheyr.sms.data.MessageDirection
import java.io.Serializable

internal enum class ArrivalScroll { KeepPosition, OpenTarget, FollowLatest }

internal fun arrivalScroll(
    browsingToolOpen: Boolean, pendingTarget: Boolean, following: Boolean, scrolling: Boolean,
): ArrivalScroll = when {
    browsingToolOpen -> ArrivalScroll.KeepPosition
    pendingTarget -> ArrivalScroll.OpenTarget
    following && !scrolling -> ArrivalScroll.FollowLatest
    else -> ArrivalScroll.KeepPosition
}

internal data class ConversationTail(val timestamp: Long, val id: Long) : Serializable {
    companion object {
        fun of(row: ConversationMessageRow?) = row?.let { ConversationTail(it.timestamp.toEpochMilli(), it.id) }
    }

    fun arrivals(rows: List<ConversationMessageRow>): Int {
        var count = 0
        for (index in rows.indices.reversed()) {
            val row = rows[index]
            val time = row.timestamp.toEpochMilli()
            if (time < timestamp || (time == timestamp && row.id <= id)) break
            // A reimport can insert older history; a status update does not create an arrival.
            if (row.id > id && row.direction == MessageDirection.Incoming) count++
        }
        return count
    }
}
