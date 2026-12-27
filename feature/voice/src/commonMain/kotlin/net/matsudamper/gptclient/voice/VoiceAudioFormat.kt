package net.matsudamper.gptclient.voice

import java.io.File

/** Gemini の音声認識が受け付ける形式（16kHz / モノラル / 16bit リトルエンディアン PCM） */
object VoiceAudioFormat {
    const val SAMPLE_RATE = 16000
    const val BITS_PER_SAMPLE = 16
    const val CHANNEL_COUNT = 1
    const val BYTES_PER_FRAME = CHANNEL_COUNT * BITS_PER_SAMPLE / 8
    const val BYTES_PER_SECOND = SAMPLE_RATE * BYTES_PER_FRAME
    const val CHUNK_BYTES = BYTES_PER_SECOND / 10
    const val WAV_MIME_TYPE = "audio/wav"
    const val WAV_HEADER_BYTES = 44

    fun bytesToMillis(byteCount: Long): Long = byteCount * 1000 / BYTES_PER_SECOND

    /** 書き込みの途中で失敗した端数を除いた、録音の長さ */
    fun getPcmByteCount(wavFile: File): Long {
        val byteCount = (wavFile.length() - WAV_HEADER_BYTES).coerceAtLeast(0)
        return byteCount - byteCount % BYTES_PER_FRAME
    }
}
