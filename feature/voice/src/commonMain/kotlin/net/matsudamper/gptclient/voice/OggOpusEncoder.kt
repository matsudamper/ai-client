package net.matsudamper.gptclient.voice

import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusEncoder
import io.github.jaredmdobson.concentus.OpusSignal

/** 音質を少し落として小さく圧縮する (RFC 7845) */
object OggOpusEncoder : VoiceAudioEncoder {
    override val mimeType: String = "audio/ogg"
    override val fileExtension: String = ".ogg"

    private const val BITRATE = 24000
    private const val COMPLEXITY = 5
    private const val FRAME_SAMPLES = VoiceAudioFormat.SAMPLE_RATE / 50
    private const val FRAMES_PER_PAGE = 50
    private const val MAX_PACKET_BYTES = 1275

    // Ogg Opus の位置は、入力の周波数によらず 48kHz で数える
    private const val GRANULE_PER_SAMPLE = 48000 / VoiceAudioFormat.SAMPLE_RATE
    private const val STREAM_SERIAL_NUMBER = 1

    override suspend fun encode(wavFile: File, outputFile: File) {
        withContext(Dispatchers.IO) {
            val encoder = OpusEncoder(
                VoiceAudioFormat.SAMPLE_RATE,
                VoiceAudioFormat.CHANNEL_COUNT,
                OpusApplication.OPUS_APPLICATION_VOIP,
            ).apply {
                setBitrate(BITRATE)
                setComplexity(COMPLEXITY)
                setSignalType(OpusSignal.OPUS_SIGNAL_VOICE)
            }
            val sampleCount = (wavFile.length() - VoiceAudioFormat.WAV_HEADER_BYTES).coerceAtLeast(0) / VoiceAudioFormat.BYTES_PER_FRAME
            // エンコーダーの遅延の分だけ末尾が押し出されるため、その分も含めて変換する
            val frameCount = ((sampleCount + encoder.lookahead + FRAME_SAMPLES - 1) / FRAME_SAMPLES).coerceAtLeast(1)
            val preSkip = encoder.lookahead * GRANULE_PER_SAMPLE

            wavFile.inputStream().buffered().use { input ->
                input.skipNBytes(VoiceAudioFormat.WAV_HEADER_BYTES.toLong())
                outputFile.outputStream().buffered().use { output ->
                    val writer = OggPacketWriter(output = output, streamSerialNumber = STREAM_SERIAL_NUMBER)
                    writer.writeHeader(createIdentificationHeader(preSkip = preSkip))
                    writer.writeHeader(createCommentHeader())

                    val packet = ByteArray(MAX_PACKET_BYTES)
                    for (frameNumber in 1..frameCount) {
                        ensureActive()
                        val packetSize = encoder.encode(input.readFrame(), 0, FRAME_SAMPLES, packet, 0, packet.size)
                        val isLastFrame = frameNumber == frameCount
                        writer.write(
                            packet = packet,
                            length = packetSize,
                            granulePosition = if (isLastFrame) {
                                preSkip + sampleCount * GRANULE_PER_SAMPLE
                            } else {
                                frameNumber * FRAME_SAMPLES * GRANULE_PER_SAMPLE
                            },
                            endsPage = frameNumber % FRAMES_PER_PAGE == 0L,
                            endsStream = isLastFrame,
                        )
                    }
                }
            }
        }
    }

    /** 音声が足りない分は無音にする */
    private fun InputStream.readFrame(): ShortArray {
        val bytes = readNBytes(FRAME_SAMPLES * VoiceAudioFormat.BYTES_PER_FRAME).copyOf(FRAME_SAMPLES * VoiceAudioFormat.BYTES_PER_FRAME)
        return ShortArray(FRAME_SAMPLES).also { samples ->
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        }
    }

    private fun OggPacketWriter.writeHeader(header: ByteArray) {
        write(packet = header, length = header.size, granulePosition = 0, endsPage = true, endsStream = false)
    }

    private fun createIdentificationHeader(preSkip: Int): ByteArray {
        return ByteBuffer.allocate(19)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusHead".toByteArray(Charsets.US_ASCII))
            .put(1)
            .put(VoiceAudioFormat.CHANNEL_COUNT.toByte())
            .putShort(preSkip.toShort())
            .putInt(VoiceAudioFormat.SAMPLE_RATE)
            .putShort(0)
            .put(0)
            .array()
    }

    private fun createCommentHeader(): ByteArray {
        val vendor = "concentus".toByteArray(Charsets.US_ASCII)
        return ByteBuffer.allocate(8 + 4 + vendor.size + 4)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusTags".toByteArray(Charsets.US_ASCII))
            .putInt(vendor.size)
            .put(vendor)
            .putInt(0)
            .array()
    }
}
