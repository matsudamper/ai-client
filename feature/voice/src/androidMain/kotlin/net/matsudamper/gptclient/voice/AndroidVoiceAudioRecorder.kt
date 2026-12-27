package net.matsudamper.gptclient.voice

import android.Manifest
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class AndroidVoiceAudioRecorder(private val context: Context) : VoiceAudioRecorder {
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun record(): Flow<ByteArray> = flow {
        VoiceRecordingService.start(context)
        try {
            val audioRecord = createAudioRecord()
            try {
                check(audioRecord.state == AudioRecord.STATE_INITIALIZED) { "マイクを初期化できませんでした" }
                audioRecord.startRecording()
                check(audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "録音を開始できませんでした" }
                val buffer = ByteArray(VoiceAudioFormat.CHUNK_BYTES)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val readSize = audioRecord.read(buffer, 0, buffer.size)
                    check(readSize >= 0) { "マイクから音声を取得できませんでした (code: $readSize)" }
                    if (readSize > 0) {
                        emit(buffer.copyOf(readSize))
                    }
                }
            } finally {
                audioRecord.release()
            }
        } finally {
            VoiceRecordingService.stop(context)
        }
    }.flowOn(Dispatchers.IO)

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun createAudioRecord(): AudioRecord {
        val minBufferSize = AudioRecord.getMinBufferSize(
            VoiceAudioFormat.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        return AudioRecord(
            MediaRecorder.AudioSource.MIC,
            VoiceAudioFormat.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBufferSize, VoiceAudioFormat.BYTES_PER_SECOND),
        )
    }
}
