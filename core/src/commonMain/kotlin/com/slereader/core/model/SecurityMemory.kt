package com.slereader.core.model

/**
 * Decoded error counter and PSC visibility state.
 * SLE4442: 3-bit EC (`0x07` = 3 attempts .. `0x00` = locked) + 3-byte PSC (masked as `00 00 00` when unauthenticated).
 * SLE4428: 8-bit EC at `0x03FD` (`0xFF` = 8 attempts .. `0x00` = locked).
 */
data class SecurityMemory(
    private val raw: ByteArray,
    val rawErrorCounter: UByte,
    val attemptsRemaining: Int,
    private val pscRaw: ByteArray,
    val isPscVisible: Boolean,
) {
    val rawBytes: ByteArray get() = raw.copyOf()
    val rawPscBytes: ByteArray get() = pscRaw.copyOf()
    val isLocked: Boolean get() = attemptsRemaining == 0

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SecurityMemory) return false
        return raw.contentEquals(other.raw) &&
            rawErrorCounter == other.rawErrorCounter &&
            attemptsRemaining == other.attemptsRemaining &&
            pscRaw.contentEquals(other.pscRaw) &&
            isPscVisible == other.isPscVisible
    }

    override fun hashCode(): Int {
        var result = raw.contentHashCode()
        result = 31 * result + rawErrorCounter.hashCode()
        result = 31 * result + attemptsRemaining
        result = 31 * result + pscRaw.contentHashCode()
        result = 31 * result + isPscVisible.hashCode()
        return result
    }

    companion object {
        const val SLE4442_FULL_EC: UByte = 0x07u
        const val SLE4428_FULL_EC: UByte = 0xFFu

        fun fromSle4442(bytes: ByteArray, authenticated: Boolean = false): SecurityMemory {
            require(bytes.size >= 4) { "SLE4442 security memory must be 4 bytes, got ${bytes.size}" }
            val ecRaw = (bytes[0].toInt() and 0x07).toUByte()
            val attempts = ecRaw.toInt().countOneBits()
            val psc = bytes.copyOfRange(1, 4)
            val nonZero = psc.any { it != 0.toByte() }
            return SecurityMemory(
                raw = bytes.copyOfRange(0, 4),
                rawErrorCounter = ecRaw,
                attemptsRemaining = attempts,
                pscRaw = psc,
                isPscVisible = authenticated || nonZero,
            )
        }

        fun fromSle4428ErrorCounter(ecByte: UByte): SecurityMemory {
            val attempts = ecByte.toInt().countOneBits()
            return SecurityMemory(
                raw = byteArrayOf(ecByte.toByte()),
                rawErrorCounter = ecByte,
                attemptsRemaining = attempts,
                pscRaw = ByteArray(0),
                isPscVisible = false,
            )
        }
    }
}
