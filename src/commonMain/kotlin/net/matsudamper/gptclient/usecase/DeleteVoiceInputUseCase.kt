package net.matsudamper.gptclient.usecase

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.matsudamper.gptclient.room.dao.VoiceInputDao
import net.matsudamper.gptclient.room.dao.VoiceInputUsageDao
import net.matsudamper.gptclient.room.entity.VoiceInput
import net.matsudamper.gptclient.voice.VoiceAudioStorage

class DeleteVoiceInputUseCase(
    private val voiceInputDao: VoiceInputDao,
    private val voiceInputUsageDao: VoiceInputUsageDao,
    private val audioStorage: VoiceAudioStorage,
) {
    /** 録音や認識の途中のものは、処理の結果を失わないよう残す */
    suspend fun delete(voiceInput: VoiceInput) {
        ProcessingVoiceInputStore.deletionMutex.withLock {
            if (voiceInput.id == ProcessingVoiceInputStore.processingId.value) return
            withContext(Dispatchers.IO) { audioStorage.delete(voiceInput.audioFileName) }
            voiceInputDao.delete(voiceInput.id.value)
            voiceInputUsageDao.deleteByVoiceInputId(voiceInput.id.value)
        }
    }

    suspend fun deleteAllFinished() {
        voiceInputDao.getAll().first().forEach { voiceInput -> delete(voiceInput) }
    }
}
