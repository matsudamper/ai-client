package net.matsudamper.gptclient.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.matsudamper.gptclient.room.entity.VoiceInputId

/** 録音、認識、修正の途中にある音声入力を、画面をまたいで共有する */
object ProcessingVoiceInputStore {
    private val _processingId = MutableStateFlow<VoiceInputId?>(null)
    val processingId: StateFlow<VoiceInputId?> = _processingId.asStateFlow()

    fun set(voiceInputId: VoiceInputId?) {
        _processingId.value = voiceInputId
    }
}
