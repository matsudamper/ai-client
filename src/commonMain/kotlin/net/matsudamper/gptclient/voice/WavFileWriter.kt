package net.matsudamper.gptclient.voice

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 既にある録音の末尾に追記する。
 * 録音中にプロセスが終了しても音声を読み込めるよう、書き込みのたびにヘッダーのサイズを更新する。
 */
class WavFileWriter(file: File) : Closeable {
    private val output = RandomAccessFile(file, "rw")

    var pcmByteCount: Long = getFrameAlignedPcmByteCount(file)
        private set

    init {
        output.write(createHeader(pcmByteCount = pcmByteCount))
    }

    fun write(pcm: ByteArray) {
        output.seek(VoiceAudioFormat.WAV_HEADER_BYTES + pcmByteCount)
        output.write(pcm)
        pcmByteCount += pcm.size
        output.seek(0)
        output.write(createHeader(pcmByteCount = pcmByteCount))
    }

    /** 録音を先頭から [newPcmByteCount] バイトまでに切り詰める */
    fun truncate(newPcmByteCount: Long) {
        pcmByteCount = newPcmByteCount
        output.setLength(VoiceAudioFormat.WAV_HEADER_BYTES + newPcmByteCount)
        output.seek(0)
        output.write(createHeader(pcmByteCount = newPcmByteCount))
    }

    override fun close() {
        output.close()
    }

    private fun getFrameAlignedPcmByteCount(file: File): Long {
        val existingByteCount = (file.length() - VoiceAudioFormat.WAV_HEADER_BYTES).coerceAtLeast(0)
        return existingByteCount - existingByteCount % VoiceAudioFormat.BYTES_PER_FRAME
    }

    private fun createHeader(pcmByteCount: Long): ByteArray {
        return ByteBuffer.allocate(VoiceAudioFormat.WAV_HEADER_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray(Charsets.US_ASCII))
            .putInt((VoiceAudioFormat.WAV_HEADER_BYTES - 8 + pcmByteCount).toInt())
            .put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
            .putInt(16)
            .putShort(1)
            .putShort(VoiceAudioFormat.CHANNEL_COUNT.toShort())
            .putInt(VoiceAudioFormat.SAMPLE_RATE)
            .putInt(VoiceAudioFormat.BYTES_PER_SECOND)
            .putShort(VoiceAudioFormat.BYTES_PER_FRAME.toShort())
            .putShort(VoiceAudioFormat.BITS_PER_SAMPLE.toShort())
            .put("data".toByteArray(Charsets.US_ASCII))
            .putInt(pcmByteCount.toInt())
            .array()
    }
}
