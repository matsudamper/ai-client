package net.matsudamper.gptclient.voice

import java.io.File
import java.util.UUID

class VoiceAudioStorage(private val directory: File) {
    fun createFileName(): String = "${UUID.randomUUID()}.wav"

    fun resolve(fileName: String): File {
        directory.mkdirs()
        return directory.resolve(fileName)
    }

    /** @return 音声が無い場合は 0 */
    fun getDurationMillis(fileName: String): Long {
        val pcmByteCount = resolve(fileName).length() - VoiceAudioFormat.WAV_HEADER_BYTES
        return VoiceAudioFormat.bytesToMillis(pcmByteCount.coerceAtLeast(0))
    }

    fun delete(fileName: String) {
        resolve(fileName).delete()
    }
}
