package net.matsudamper.gptclient.voice

import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class VoiceAudioStorage(private val directory: File) {
    fun createFileName(): String = "${UUID.randomUUID()}.wav"

    fun resolve(fileName: String): File {
        directory.mkdirs()
        return directory.resolve(fileName)
    }

    /** @return 音声が無い場合は 0 */
    fun getPcmByteCount(fileName: String): Long {
        return (resolve(fileName).length() - VoiceAudioFormat.WAV_HEADER_BYTES).coerceAtLeast(0)
    }

    /** 録音のうち [startPcmByte] 以降だけを一時ファイルに取り出して渡す */
    suspend fun <R> useSegment(fileName: String, startPcmByte: Long, block: suspend (File) -> R): R {
        val segmentFile = resolve("${UUID.randomUUID()}.segment.wav")
        try {
            withContext(Dispatchers.IO) {
                resolve(fileName).inputStream().use { input ->
                    input.skipNBytes(VoiceAudioFormat.WAV_HEADER_BYTES + startPcmByte)
                    WavFileWriter(segmentFile).use { writer ->
                        while (true) {
                            ensureActive()
                            val pcm = input.readNBytes(VoiceAudioFormat.BYTES_PER_SECOND)
                            if (pcm.isEmpty()) break
                            writer.write(pcm)
                        }
                    }
                }
            }
            return block(segmentFile)
        } finally {
            segmentFile.delete()
        }
    }

    suspend fun truncate(fileName: String, pcmByteCount: Long) {
        withContext(Dispatchers.IO) {
            WavFileWriter(resolve(fileName)).use { writer -> writer.truncate(pcmByteCount) }
        }
    }

    fun delete(fileName: String) {
        resolve(fileName).delete()
    }
}
