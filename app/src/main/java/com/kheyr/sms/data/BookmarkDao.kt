package com.kheyr.sms.data

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.time.Instant

data class MessageListEntry(
    val id: Long, val threadId: Long, val address: String, val displayName: String,
    val timestamp: Instant, val preview: String?, val simSlot: Int?,
)

internal const val MESSAGE_LIST_SELECT = """
    SELECT m.id, m.threadId, m.address, COALESCE(t.displayName, m.address) AS displayName,
           m.timestamp, CASE WHEN :hidePreview THEN NULL ELSE SUBSTR(m.body, 1, 200) END AS preview, m.simSlot
    FROM messages m LEFT JOIN threads t ON t.id = m.threadId
"""

@Dao
interface BookmarkDao {
    @Query("SELECT EXISTS(SELECT 1 FROM messages WHERE id = :id AND bookmarkedAt IS NOT NULL)")
    suspend fun isSaved(id: Long): Boolean

    @Query("UPDATE messages SET bookmarkedAt = :savedAt WHERE id = :id")
    suspend fun setSaved(id: Long, savedAt: Long?): Int

    @Query(MESSAGE_LIST_SELECT + " WHERE m.bookmarkedAt IS NOT NULL ORDER BY m.bookmarkedAt DESC, m.id DESC")
    fun observeSaved(hidePreview: Boolean): Flow<List<MessageListEntry>>
}
