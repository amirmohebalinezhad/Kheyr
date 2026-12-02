package com.kheyr.sms.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.kheyr.sms.util.PersianTextNormalizer
import kotlinx.coroutines.flow.Flow
import java.text.Normalizer
import java.time.Instant
import java.util.Locale
import java.util.UUID

data class SenderLabel(val id: String, val name: String)
data class SenderLabelBinding(val id: String, val name: String, val senderKey: String?)

class SenderLabels(bindings: List<SenderLabelBinding>) {
    val available = bindings.distinctBy { it.id }.map { SenderLabel(it.id, it.name) }
    private val bySender = bindings.mapNotNull { binding -> binding.senderKey?.let { it to binding.id } }.toMap()
    fun assignedId(address: String) = bySender[labelSenderKey(address)]
    fun assignedName(address: String): String? {
        val id = assignedId(address) ?: return null
        return available.firstOrNull { it.id == id }?.name
    }
}

private val whitespace = Regex("\\s+")
private val iranianMobile = Regex("""09[0-9]{9}""")
fun displayLabelName(text: String): String = text.trim().replace(whitespace, " ")
private fun normalizedName(name: String): String =
    Normalizer.normalize(PersianTextNormalizer.normalize(displayLabelName(name)), Normalizer.Form.NFC).lowercase(Locale.ROOT)

/** Separate key space lets a local label coexist with an existing sender classification. */
internal fun labelSenderKey(address: String): String {
    val text = PersianTextNormalizer.normalize(address.trim())
    val compact = text.filterNot { it.isWhitespace() || it in "()-" }
    val key = when {
        text.any(Char::isLetter) -> text.uppercase(Locale.ROOT)
        iranianMobile.matches(compact) -> "+98" + compact.drop(1)
        compact.startsWith("00") -> "+" + compact.drop(2)
        else -> compact
    }
    return "label:$key"
}

@Dao
interface SenderLabelDao {
    @Query("""
        SELECT c.id, c.name, s.senderKey FROM categories c
        LEFT JOIN sender_category s ON s.categoryId = c.id AND s.source = 'local-label'
        WHERE c.isBuiltIn = 0 AND c.id LIKE 'local-label:%' AND c.deletedAt IS NULL
        ORDER BY c.name COLLATE NOCASE, c.id
    """)
    fun observe(): Flow<List<SenderLabelBinding>>

    @Query("SELECT * FROM categories WHERE isBuiltIn = 0 AND id LIKE 'local-label:%' AND deletedAt IS NULL")
    suspend fun active(): List<CategoryEntity>

    @Insert suspend fun insertLabel(label: CategoryEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAssignment(assignment: SenderCategoryEntity)
    @Query("DELETE FROM sender_category WHERE senderKey = :key AND source = 'local-label'")
    suspend fun unassign(key: String)
    @Query("DELETE FROM sender_category WHERE categoryId = :id AND source = 'local-label'")
    suspend fun unassignAll(id: String)
    @Query("UPDATE categories SET deletedAt = :now WHERE id = :id AND isBuiltIn = 0 AND id LIKE 'local-label:%'")
    suspend fun tombstone(id: String, now: Instant)

    @Transaction suspend fun create(name: String, address: String?) {
        val display = displayLabelName(name)
        require(display.isNotBlank() && display.length <= 64)
        val key = normalizedName(display)
        val now = Instant.now()
        val id = active().firstOrNull { normalizedName(it.name) == key }?.id ?: "local-label:${UUID.randomUUID()}".also {
            insertLabel(CategoryEntity(id = it, name = display, createdAt = now))
        }
        if (!address.isNullOrBlank()) putAssignment(SenderCategoryEntity(labelSenderKey(address), id, "local-label", now))
    }

    @Transaction suspend fun assign(address: String, id: String?) {
        require(address.isNotBlank())
        val key = labelSenderKey(address)
        if (id == null) unassign(key)
        else if (active().any { it.id == id }) putAssignment(SenderCategoryEntity(key, id, "local-label", Instant.now()))
    }

    @Transaction suspend fun delete(id: String) {
        if (active().any { it.id == id }) {
            unassignAll(id)
            tombstone(id, Instant.now())
        }
    }
}
