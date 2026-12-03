package com.slereader.core.model

data class Page16(
    val addrFrom: Int,
    private val bytes: ByteArray,
    val dirty: Boolean = false,
    val isAscii: Boolean = false,
) {
    init {
        require(addrFrom >= 0 && addrFrom % PAGE_SIZE == 0) {
            "Start address must be a non-negative multiple of $PAGE_SIZE, was $addrFrom"
        }
        require(bytes.size == PAGE_SIZE) {
            "Page data must be exactly $PAGE_SIZE bytes, was ${bytes.size}"
        }
    }

    val addrTo: Int get() = addrFrom + PAGE_SIZE - 1

    val data: ByteArray get() = bytes.copyOf()

    fun byteAt(index: Int): Byte {
        require(index in 0 until PAGE_SIZE) { "Index out of range: $index" }
        return bytes[index]
    }

    fun withByte(index: Int, value: Byte): Page16 {
        require(index in 0 until PAGE_SIZE) { "Index out of range: $index" }
        val updated = bytes.copyOf()
        updated[index] = value
        return copy(bytes = updated, dirty = updated[index] != bytes[index] || dirty)
    }

    fun refreshedFrom(fullMemory: ByteArray, startAddr: Int = addrFrom): Page16 {
        require(startAddr >= 0 && startAddr + PAGE_SIZE <= fullMemory.size) {
            "Memory slice [$startAddr..${startAddr + PAGE_SIZE - 1}] out of bounds (${fullMemory.size})"
        }
        return Page16(
            addrFrom = addrFrom,
            bytes = fullMemory.copyOfRange(startAddr, startAddr + PAGE_SIZE),
            dirty = false,
            isAscii = isAscii,
        )
    }

    fun markClean(): Page16 = copy(dirty = false)

    fun toHex(): String = bytes.joinToString(" ") { b ->
        (b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')
    }

    fun toAscii(): String = buildString(PAGE_SIZE) {
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            append(if (v in 32..126) v.toChar() else '.')
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Page16) return false
        return addrFrom == other.addrFrom &&
            bytes.contentEquals(other.bytes) &&
            dirty == other.dirty &&
            isAscii == other.isAscii
    }

    override fun hashCode(): Int {
        var result = addrFrom
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + dirty.hashCode()
        result = 31 * result + isAscii.hashCode()
        return result
    }

    companion object {
        const val PAGE_SIZE = 16

        fun fromMemory(memory: ByteArray): List<Page16> {
            require(memory.size % PAGE_SIZE == 0) {
                "Memory length (${memory.size}) must be a multiple of $PAGE_SIZE"
            }
            return (0 until memory.size step PAGE_SIZE).map { addr ->
                Page16(addrFrom = addr, bytes = memory.copyOfRange(addr, addr + PAGE_SIZE))
            }
        }

        fun deserialize(addr: Int, textLine: String): Page16 {
            val parts = textLine.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            require(parts.size == PAGE_SIZE) {
                "Line must contain exactly $PAGE_SIZE hex bytes, found ${parts.size}"
            }
            val parsed = ByteArray(PAGE_SIZE) { idx ->
                val v = parts[idx].toIntOrNull(16)
                    ?: throw IllegalArgumentException("Invalid hex byte: '${parts[idx]}'")
                require(v in 0..0xFF) { "Hex byte out of range: '${parts[idx]}'" }
                v.toByte()
            }
            return Page16(addrFrom = addr, bytes = parsed)
        }
    }
}
