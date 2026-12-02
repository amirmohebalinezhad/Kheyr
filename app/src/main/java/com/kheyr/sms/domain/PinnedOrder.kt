package com.kheyr.sms.domain

object PinnedOrder {
    /** New pins retain their live positions and removed pins are discarded. */
    fun reconcile(draft: List<Long>, live: List<Long>): List<Long> {
        val liveIds = live.toHashSet()
        val known = draft.distinct().filter { it in liveIds }
        val knownIds = known.toHashSet()
        val pending = known.iterator()
        return live.map { if (it in knownIds) pending.next() else it }
    }

    fun move(ids: List<Long>, id: Long, delta: Int): List<Long> {
        val from = ids.indexOf(id)
        val to = from + delta
        if (from < 0 || to !in ids.indices) return ids
        return ids.toMutableList().apply { add(to, removeAt(from)) }
    }
}
