package net.matsudamper.gptclient.voice

import javax.sound.sampled.AudioSystem
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.TargetDataLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class JvmVoiceAudioRecorder : VoiceAudioRecorder {
    override fun record(): Flow<ByteArray> = flow {
        val line = openDefaultLine()
        try {
            line.start()
            val buffer = ByteArray(VoiceAudioFormat.CHUNK_BYTES)
            while (true) {
                // read はデバイスが切断されると戻らず停止できなくなるため、読み取れる分が溜まるまで delay で待つ
                if (line.available() < buffer.size) {
                    check(line.isOpen) { "マイクが切断されました" }
                    delay(POLLING_INTERVAL_MILLIS)
                    continue
                }
                val readSize = line.read(buffer, 0, buffer.size)
                if (readSize > 0) {
                    emit(buffer.copyOf(readSize))
                }
            }
        } finally {
            line.stop()
            line.close()
        }
    }.flowOn(Dispatchers.IO)

    private fun openDefaultLine(): TargetDataLine {
        try {
            return AudioSystem.getTargetDataLine(JvmVoiceAudioFormat).apply {
                open(JvmVoiceAudioFormat, VoiceAudioFormat.BYTES_PER_SECOND)
            }
        } catch (e: IllegalArgumentException) {
            throw IllegalStateException("使用できるマイクが見つかりません", e)
        } catch (e: LineUnavailableException) {
            throw IllegalStateException("マイクを使用できません", e)
        }
    }

    private companion object {
        private const val POLLING_INTERVAL_MILLIS = 10L
    }
}
