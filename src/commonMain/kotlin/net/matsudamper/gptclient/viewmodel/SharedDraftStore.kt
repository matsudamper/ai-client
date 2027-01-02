package net.matsudamper.gptclient.viewmodel

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull

/** 共有で選んだ内容を、送信先の画面の入力欄に渡す */
class SharedDraftStore {
    private val draftFlow = MutableStateFlow<SharedDraft?>(null)

    fun put(draft: SharedDraft) {
        draftFlow.value = draft
    }

    suspend fun collect(
        destinationKey: String,
        onReceive: (SharedDraft) -> Unit,
    ) {
        draftFlow.filterNotNull().collect { draft ->
            if (draft.destinationKey == destinationKey && draftFlow.compareAndSet(draft, null)) {
                onReceive(draft)
            }
        }
    }
}

data class SharedDraft(
    val destinationKey: String,
    val text: String?,
    val imageUris: List<String>,
)
