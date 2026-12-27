package net.matsudamper.gptclient.voice

import java.io.ByteArrayOutputStream

/** 上位ビットから順に詰めて書き込む */
internal class BitWriter {
    private val bytes = ByteArrayOutputStream()
    private var pendingBits = 0L
    private var pendingBitCount = 0

    /** @param value 下位 [bitCount] ビットだけを書き込む */
    fun write(value: Int, bitCount: Int) {
        if (bitCount == 0) return
        pendingBits = (pendingBits shl bitCount) or (value.toLong() and ((1L shl bitCount) - 1))
        pendingBitCount += bitCount
        while (pendingBitCount >= 8) {
            pendingBitCount -= 8
            bytes.write((pendingBits ushr pendingBitCount).toInt())
        }
        pendingBits = pendingBits and ((1L shl pendingBitCount) - 1)
    }

    fun writeZeros(count: Int) {
        repeat(count / Int.SIZE_BITS) { write(value = 0, bitCount = Int.SIZE_BITS) }
        write(value = 0, bitCount = count % Int.SIZE_BITS)
    }

    fun alignToByte() {
        if (pendingBitCount > 0) write(value = 0, bitCount = 8 - pendingBitCount)
    }

    fun toByteArray(): ByteArray = bytes.toByteArray()
}
