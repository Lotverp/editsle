package com.slereader.core.model

/**
 * Decoded write-protection bitmask where `bits[addr] == true` means byte `addr`
 * is permanently write-protected (hardware bit = 0).
 */
data class ProtectionMap(
    private val raw: ByteArray,
    val bits: List<Boolean>,
) {
    val rawBytes: ByteArray get() = raw.copyOf()
    val size: Int get() = bits.size

    fun isProtected(addr: Int): Boolean {
        if (addr !in bits.indices) return false
        return bits[addr]
    }

    /**
     * Filters [requestedIndices] to only valid, currently unprotected indices,
     * sorted ascending and deduplicated.
     */
    fun filterWritableTargets(requestedIndices: Iterable<Int>): List<Int> =
        requestedIndices
            .asSequence()
            .filter { it in bits.indices && !bits[it] }
            .distinct()
            .sorted()
            .toList()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProtectionMap) return false
        return raw.contentEquals(other.raw) && bits == other.bits
    }

    override fun hashCode(): Int = 31 * raw.contentHashCode() + bits.hashCode()
}
