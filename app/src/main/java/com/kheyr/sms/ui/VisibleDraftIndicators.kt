package com.kheyr.sms.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.kheyr.sms.KheyrApplication
import com.kheyr.sms.conversation.DraftIndicator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

@Composable
internal fun visibleDraftIndicators(state: LazyListState, hidePreviews: Boolean): Map<Long, DraftIndicator> {
    val app = LocalContext.current.applicationContext as KheyrApplication
    return key(state, hidePreviews) {
        val indicators by produceState<Map<Long, DraftIndicator>>(emptyMap()) {
            val ids = snapshotFlow {
                state.layoutInfo.visibleItemsInfo.mapNotNullTo(mutableSetOf()) { item ->
                    when (val key = item.key) {
                        is Long -> key
                        is String -> if (key.startsWith("sender:")) key.removePrefix("sender:").toLongOrNull() else null
                        else -> null
                    }
                }
            }.distinctUntilChanged()
            try {
                val store = withContext(Dispatchers.IO) { app.conversationDrafts }
                store.indicators(ids, previews = !hidePreviews).flowOn(Dispatchers.IO).collect { value = it }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { value = emptyMap() }
        }
        indicators
    }
}
