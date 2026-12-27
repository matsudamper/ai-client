package net.matsudamper.gptclient.voice

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 1 つの音声ストリームを Ogg のページに分けて書き込む (RFC 3533) */
internal class OggPacketWriter(
    private val output: OutputStream,
    private val streamSerialNumber: Int,
) {
    private val pageBody = ByteArrayOutputStream()
    private val segmentSizes = ByteArrayOutputStream()
    private var pageSequenceNumber = 0

    /** @param granulePosition このパケットの終わりまでのサンプル数 */
    fun write(packet: ByteArray, length: Int, granulePosition: Long, endsPage: Boolean, endsStream: Boolean) {
        repeat(length / MAX_SEGMENT_BYTES) { segmentSizes.write(MAX_SEGMENT_BYTES) }
        segmentSizes.write(length % MAX_SEGMENT_BYTES)
        pageBody.write(packet, 0, length)

        val nextPacketMayOverflow = segmentSizes.size() + MAX_SEGMENTS_PER_PACKET > MAX_SEGMENTS_PER_PAGE
        if (endsPage || endsStream || nextPacketMayOverflow) {
            flushPage(granulePosition = granulePosition, endsStream = endsStream)
        }
    }

    private fun flushPage(granulePosition: Long, endsStream: Boolean) {
        val startsStream = pageSequenceNumber == 0
        val headerType = (if (startsStream) FLAG_START_OF_STREAM else 0) or (if (endsStream) FLAG_END_OF_STREAM else 0)
        val page = ByteBuffer.allocate(FIXED_HEADER_BYTES + segmentSizes.size() + pageBody.size())
            .order(ByteOrder.LITTLE_ENDIAN)
            .put("OggS".toByteArray(Charsets.US_ASCII))
            .put(0)
            .put(headerType.toByte())
            .putLong(granulePosition)
            .putInt(streamSerialNumber)
            .putInt(pageSequenceNumber)
            .putInt(0)
            .put(segmentSizes.size().toByte())
            .put(segmentSizes.toByteArray())
            .put(pageBody.toByteArray())
        page.putInt(CHECKSUM_OFFSET, calculateChecksum(page.array()))
        output.write(page.array())

        pageSequenceNumber++
        pageBody.reset()
        segmentSizes.reset()
    }

    private fun calculateChecksum(page: ByteArray): Int {
        return page.fold(0) { checksum, byte ->
            (checksum shl 8) xor ChecksumTable[((checksum ushr 24) xor byte.toInt()) and 0xFF]
        }
    }

    private companion object {
        private const val MAX_SEGMENT_BYTES = 255
        private const val MAX_SEGMENTS_PER_PAGE = 255

        // Opus の 1 フレームは最大 1275 バイト
        private const val MAX_SEGMENTS_PER_PACKET = 1275 / MAX_SEGMENT_BYTES + 1
        private const val FIXED_HEADER_BYTES = 27
        private const val CHECKSUM_OFFSET = 22
        private const val FLAG_START_OF_STREAM = 0x02
        private const val FLAG_END_OF_STREAM = 0x04
        private const val CHECKSUM_POLYNOMIAL = 0x04C11DB7

        private val ChecksumTable = IntArray(256) { index ->
            (0 until 8).fold(index shl 24) { value, _ ->
                if (value < 0) (value shl 1) xor CHECKSUM_POLYNOMIAL else value shl 1
            }
        }
    }
}
