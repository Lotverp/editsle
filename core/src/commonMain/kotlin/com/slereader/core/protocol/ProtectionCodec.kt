package com.slereader.core.protocol

import com.slereader.core.model.ProtectionMap

/**
 * Decodes protection bytes (LSB-first per byte: bit=1 writable, bit=0 protected)
 * and groups contiguous indices into bounded chunks for `FF D1`.
 */
object ProtectionCodec {

    /**
     * Each byte encodes 8 consecutive addresses from LSB (bit 0) to MSB (bit 7):
     * bit `0` = OTP write-protected, bit `1` = writable.
     */
    fun decode(pmBytes: ByteArray): ProtectionMap {
        val bits = ArrayList<Boolean>(pmBytes.size * 8)
        for (raw in pmBytes) {
            val value = raw.toInt() and 0xFF
            for (bit in 0 until 8) {
                val isFree = ((value shr bit) and 1) != 0
                bits.add(!isFree)
            }
        }
        return ProtectionMap(raw = pmBytes.copyOf(), bits = bits)
    }

    /**
     * Groups sorted indices into contiguous [IntRange] slices of at most [maxChunkSize] bytes.
     */
    fun groupContiguousRanges(sortedIndices: List<Int>, maxChunkSize: Int = 16): List<IntRange> {
        require(maxChunkSize >= 1) { "maxChunkSize must be >= 1" }
        if (sortedIndices.isEmpty()) return emptyList()

        val ranges = mutableListOf<IntRange>()
        var start = sortedIndices[0]
        var end = start

        for (i in 1 until sortedIndices.size) {
            val idx = sortedIndices[i]
            val currentLen = end - start + 1
            if (idx == end + 1 && currentLen < maxChunkSize) {
                end = idx
            } else {
                ranges.add(start..end)
                start = idx
                end = idx
            }
        }
        ranges.add(start..end)
        return ranges
    }
}
