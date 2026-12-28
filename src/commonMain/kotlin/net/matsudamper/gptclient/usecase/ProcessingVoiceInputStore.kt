package net.matsudamper.gptclient.usecase

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import net.matsudamper.gptclient.room.entity.VoiceInputId

/** 録音、認識、修正の途中にある音声入力を、画面をまたいで共有する */
object ProcessingVoiceInputStore {
    private val _processingId = MutableStateFlow<VoiceInputId?>(null)
    val processingId: StateFlow<VoiceInputId?> = _processingId.asStateFlow()

    /** 録音や修正を始める項目が、同時に履歴から削除されないようにする */
    val deletionMutex = Mutex()

    fun set(voiceInputId: VoiceInputId?) {
        _processingId.value = voiceInputId
    }
}
