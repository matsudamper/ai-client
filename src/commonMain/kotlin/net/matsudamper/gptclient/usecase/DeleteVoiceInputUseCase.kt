package net.matsudamper.gptclient.usecase

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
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
            .forEach { voiceInput ->
                // 他の項目を削除している間に録音が始まることがあるため、項目ごとに確かめる
                ProcessingVoiceInputStore.deletionMutex.withLock {
                    val isProcessing = voiceInput.id == ProcessingVoiceInputStore.processingId.value
                    if (!isProcessing) delete(voiceInput)
                }
            }
    }
}
