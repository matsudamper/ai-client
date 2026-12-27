package net.matsudamper.gptclient.voice

import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 音の情報を失わずに圧縮する (RFC 9639)。
 * JVM には標準の FLAC エンコーダーが無いため、Android と共通の処理として持つ。
 */
object FlacEncoder : VoiceAudioEncoder {
    override val mimeType: String = "audio/flac"
    override val fileExtension: String = ".flac"

    private const val BLOCK_SAMPLES = 4096
    private const val MAX_PREDICTOR_ORDER = 4
    private const val MAX_PARTITION_ORDER = 6
    private const val MAX_RICE_PARAMETER = 14
    private const val FRAME_SYNC_CODE = 0xFFF8
    private const val BLOCK_SIZE_CODE_4096 = 0b1100
    private const val BLOCK_SIZE_CODE_EXPLICIT_16BIT = 0b0111
    private const val SAMPLE_RATE_CODE_16KHZ = 0b0101
    private const val SAMPLE_SIZE_CODE_16BIT = 0b100
    private const val SUBFRAME_TYPE_VERBATIM = 0b000001
    private const val SUBFRAME_TYPE_FIXED = 0b001000

    override suspend fun encode(wavFile: File, outputFile: File) {
        withContext(Dispatchers.IO) {
            val sampleCount = (wavFile.length() - VoiceAudioFormat.WAV_HEADER_BYTES).coerceAtLeast(0) / VoiceAudioFormat.BYTES_PER_FRAME
            wavFile.inputStream().buffered().use { input ->
                input.skipNBytes(VoiceAudioFormat.WAV_HEADER_BYTES.toLong())
                outputFile.outputStream().buffered().use { output ->
                    output.write("fLaC".toByteArray(Charsets.US_ASCII))
                    output.write(createStreamInfo(sampleCount = sampleCount))
                    var frameNumber = 0
                    while (true) {
                        ensureActive()
                        val samples = input.readBlock()
                        if (samples.isEmpty()) break
                        output.write(encodeFrame(samples = samples, frameNumber = frameNumber))
                        frameNumber++
                    }
                }
            }
        }
    }

    private fun InputStream.readBlock(): IntArray {
        val bytes = readNBytes(BLOCK_SAMPLES * VoiceAudioFormat.BYTES_PER_FRAME)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return IntArray(buffer.remaining()) { index -> buffer.get(index).toInt() }
    }

    private fun createStreamInfo(sampleCount: Long): ByteArray {
        val unknownFrameBytes = 0
        return BitWriter().apply {
            val isLastMetadataBlock = 1
            val streamInfoType = 0
            val streamInfoBytes = 34
            write(isLastMetadataBlock, 1)
            write(streamInfoType, 7)
            write(streamInfoBytes, 24)
            write(BLOCK_SAMPLES, 16)
            write(BLOCK_SAMPLES, 16)
            write(unknownFrameBytes, 24)
            write(unknownFrameBytes, 24)
            write(VoiceAudioFormat.SAMPLE_RATE, 20)
            write(VoiceAudioFormat.CHANNEL_COUNT - 1, 3)
            write(VoiceAudioFormat.BITS_PER_SAMPLE - 1, 5)
            write((sampleCount ushr Int.SIZE_BITS).toInt(), 4)
            write(sampleCount.toInt(), Int.SIZE_BITS)
            val omittedChecksumBits = 128
            writeZeros(omittedChecksumBits)
        }.toByteArray()
    }

    private fun encodeFrame(samples: IntArray, frameNumber: Int): ByteArray {
        val writer = BitWriter()
        val isFullBlock = samples.size == BLOCK_SAMPLES
        writer.write(FRAME_SYNC_CODE, 16)
        writer.write(if (isFullBlock) BLOCK_SIZE_CODE_4096 else BLOCK_SIZE_CODE_EXPLICIT_16BIT, 4)
        writer.write(SAMPLE_RATE_CODE_16KHZ, 4)
        writer.write(VoiceAudioFormat.CHANNEL_COUNT - 1, 4)
        writer.write(SAMPLE_SIZE_CODE_16BIT, 3)
        writer.write(0, 1)
        writer.writeFrameNumber(frameNumber)
        if (!isFullBlock) writer.write(samples.size - 1, 16)
        writer.write(calculateCrc8(writer.toByteArray()), 8)

        writer.writeSubframe(samples)
        writer.alignToByte()
        writer.write(calculateCrc16(writer.toByteArray()), 16)
        return writer.toByteArray()
    }

    /** UTF-8 と同じ方式の可変長で書き込む */
    private fun BitWriter.writeFrameNumber(frameNumber: Int) {
        if (frameNumber < 0x80) {
            write(frameNumber, 8)
            return
        }
        val significantBits = Int.SIZE_BITS - frameNumber.countLeadingZeroBits()
        val continuationByteCount = (1..5).first { count -> significantBits <= count * 6 + (6 - count) }
        val leadingOnes = continuationByteCount + 1
        write((1 shl leadingOnes) - 1, leadingOnes)
        write(0, 1)
        write(frameNumber ushr (continuationByteCount * 6), 7 - leadingOnes)
        for (index in continuationByteCount - 1 downTo 0) {
            write(0b10, 2)
            write(frameNumber ushr (index * 6), 6)
        }
    }

    private fun BitWriter.writeSubframe(samples: IntArray) {
        val (order, residual) = selectPredictor(samples)
        val partitioning = selectPartitioning(residual = residual, blockSize = samples.size, order = order)
        val verbatimBits = samples.size.toLong() * VoiceAudioFormat.BITS_PER_SAMPLE
        val usesPredictor = partitioning.estimatedBits + order * VoiceAudioFormat.BITS_PER_SAMPLE < verbatimBits

        write(0, 1)
        write(if (usesPredictor) SUBFRAME_TYPE_FIXED or order else SUBFRAME_TYPE_VERBATIM, 6)
        write(0, 1)
        if (usesPredictor) {
            for (index in 0 until order) write(samples[index], VoiceAudioFormat.BITS_PER_SAMPLE)
            writeResidual(residual = residual, blockSize = samples.size, order = order, partitioning = partitioning)
        } else {
            for (sample in samples) write(sample, VoiceAudioFormat.BITS_PER_SAMPLE)
        }
    }

    /** 差分を繰り返し取り、残りが最も小さくなる次数を選ぶ */
    private fun selectPredictor(samples: IntArray): Pair<Int, IntArray> {
        return generateSequence(0 to samples) { (order, differences) ->
            val next = order + 1
            if (next > MAX_PREDICTOR_ORDER || next >= samples.size) {
                null
            } else {
                next to IntArray(differences.size - 1) { index -> differences[index + 1] - differences[index] }
            }
        }.minBy { (_, differences) -> differences.sumOf { abs(it).toLong() } }
    }

    private fun selectPartitioning(residual: IntArray, blockSize: Int, order: Int): Partitioning {
        return (0..MAX_PARTITION_ORDER)
            .filter { partitionOrder -> blockSize % (1 shl partitionOrder) == 0 && (blockSize shr partitionOrder) > order }
            .map { partitionOrder -> createPartitioning(residual = residual, blockSize = blockSize, order = order, partitionOrder = partitionOrder) }
            .minBy { it.estimatedBits }
    }

    private fun createPartitioning(residual: IntArray, blockSize: Int, order: Int, partitionOrder: Int): Partitioning {
        var estimatedBits = 0L
        val riceParameters = IntArray(1 shl partitionOrder) { partition ->
            val range = getPartitionRange(blockSize = blockSize, order = order, partitionOrder = partitionOrder, partition = partition)
            val count = range.last - range.first + 1
            var sum = 0L
            for (index in range) sum += toUnsigned(residual[index])
            var parameter = 0
            while (parameter < MAX_RICE_PARAMETER && (count.toLong() shl (parameter + 1)) <= sum) parameter++
            estimatedBits += 4 + count * (parameter + 1L) + (sum shr parameter)
            parameter
        }
        return Partitioning(order = partitionOrder, riceParameters = riceParameters, estimatedBits = estimatedBits)
    }

    private fun BitWriter.writeResidual(residual: IntArray, blockSize: Int, order: Int, partitioning: Partitioning) {
        val riceCodingWith4BitParameter = 0
        write(riceCodingWith4BitParameter, 2)
        write(partitioning.order, 4)
        partitioning.riceParameters.forEachIndexed { partition, parameter ->
            write(parameter, 4)
            val range = getPartitionRange(blockSize = blockSize, order = order, partitionOrder = partitioning.order, partition = partition)
            for (index in range) {
                val value = toUnsigned(residual[index])
                writeZeros(value ushr parameter)
                write(1, 1)
                write(value, parameter)
            }
        }
    }

    /** 最初の区間は、予測に使う先頭のサンプルの分だけ短い */
    private fun getPartitionRange(blockSize: Int, order: Int, partitionOrder: Int, partition: Int): IntRange {
        val partitionSize = blockSize shr partitionOrder
        val start = (partition * partitionSize - order).coerceAtLeast(0)
        return start until (partition + 1) * partitionSize - order
    }

    /** 正負の値を、絶対値の小さい順に 0, 1, 2... へ対応させる */
    private fun toUnsigned(value: Int): Int = (value shl 1) xor (value shr 31)

    private fun calculateCrc8(bytes: ByteArray): Int {
        return bytes.fold(0) { crc, byte -> Crc8Table[crc xor (byte.toInt() and 0xFF)] }
    }

    private fun calculateCrc16(bytes: ByteArray): Int {
        return bytes.fold(0) { crc, byte -> ((crc shl 8) and 0xFFFF) xor Crc16Table[(crc ushr 8) xor (byte.toInt() and 0xFF)] }
    }

    private val Crc8Table = createCrcTable(polynomial = 0x07, bitCount = 8)
    private val Crc16Table = createCrcTable(polynomial = 0x8005, bitCount = 16)

    private fun createCrcTable(polynomial: Int, bitCount: Int): IntArray {
        val topBit = 1 shl (bitCount - 1)
        val mask = (1 shl bitCount) - 1
        return IntArray(256) { index ->
            (0 until 8).fold(index shl (bitCount - 8)) { value, _ ->
                (if (value and topBit != 0) (value shl 1) xor polynomial else value shl 1) and mask
            }
        }
    }

    private class Partitioning(
        val order: Int,
        val riceParameters: IntArray,
        val estimatedBits: Long,
    )
}
