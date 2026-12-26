package net.matsudamper.gptclient.usecase

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import net.matsudamper.gptclient.room.dao.VoiceInputDao
import net.matsudamper.gptclient.room.entity.VoiceInput
import net.matsudamper.gptclient.voice.ProcessingVoiceInputStore
import net.matsudamper.gptclient.voice.VoiceAudioStorage

class DeleteVoiceInputUseCase(
    private val voiceInputDao: VoiceInputDao,
    private val audioStorage: VoiceAudioStorage,
) {
    suspend fun delete(voiceInput: VoiceInput) {
        withContext(Dispatchers.IO) { audioStorage.delete(voiceInput.audioFileName) }
        voiceInputDao.delete(voiceInput.id.value)
    }

    /** 録音や認識の途中のものは、処理の結果を失わないよう残す */
    suspend fun deleteAllFinished() {
        voiceInputDao.getAll().first()
            .filter { voiceInput -> voiceInput.id != ProcessingVoiceInputStore.processingId.value }
            .forEach { voiceInput -> delete(voiceInput) }
    }
}
