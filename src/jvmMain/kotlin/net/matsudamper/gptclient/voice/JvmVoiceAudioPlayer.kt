package net.matsudamper.gptclient.voice

import java.io.File
import java.io.RandomAccessFile
import javax.sound.sampled.AudioSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class JvmVoiceAudioPlayer : VoiceAudioPlayer {
    override fun play(file: File, startPositionMillis: Long): Flow<Long> = flow {
        val line = AudioSystem.getSourceDataLine(JvmVoiceAudioFormat)
        try {
            line.open(JvmVoiceAudioFormat, VoiceAudioFormat.CHUNK_BYTES * 4)
            line.start()
            RandomAccessFile(file, "r").use { input ->
                input.seek(VoiceAudioFormat.WAV_HEADER_BYTES + VoiceAudioFormat.millisToBytes(startPositionMillis))
                val buffer = ByteArray(VoiceAudioFormat.CHUNK_BYTES)
                while (true) {
                    val readSize = input.read(buffer)
                    if (readSize <= 0) break
                    val frameAlignedSize = readSize - readSize % VoiceAudioFormat.BYTES_PER_FRAME
                    line.write(buffer, 0, frameAlignedSize)
                    emit(startPositionMillis + line.microsecondPosition / 1000)
                }
            }
            line.drain()
        } finally {
            line.stop()
            line.close()
        }
    }.flowOn(Dispatchers.IO)
}
