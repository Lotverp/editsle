package com.slereader.core.protocol

/**
 * Raw APDU response returned by a [com.slereader.core.reader.CardConnection].
 */
data class ApduResponse(
    val data: ByteArray,
    val sw1: Int,
    val sw2: Int,
) {
    init {
        require(sw1 in 0..0xFF) { "sw1 out of range: $sw1" }
        require(sw2 in 0..0xFF) { "sw2 out of range: $sw2" }
    }

    val sw: Int get() = (sw1 shl 8) or sw2
    val isSw90xx: Boolean get() = sw1 == 0x90
    val isSw9000: Boolean get() = sw1 == 0x90 && sw2 == 0x00

    fun swHex(): String = "${sw1.toHexByte()}${sw2.toHexByte()}"

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ApduResponse) return false
        return data.contentEquals(other.data) && sw1 == other.sw1 && sw2 == other.sw2
    }

    override fun hashCode(): Int {
        var result = data.contentHashCode()
        result = 31 * result + sw1
        result = 31 * result + sw2
        return result
    }

    companion object {
        /**
         * Parses a full response buffer `[data..., sw1, sw2]` of length >= 2.
         */
        fun fromRawBytes(raw: ByteArray): ApduResponse {
            require(raw.size >= 2) { "APDU response must contain at least SW1 SW2 (2 bytes), got ${raw.size}" }
            val dataLen = raw.size - 2
            return ApduResponse(
                data = raw.copyOfRange(0, dataLen),
                sw1 = raw[dataLen].toInt() and 0xFF,
                sw2 = raw[dataLen + 1].toInt() and 0xFF,
            )
        }
    }
}

fun Int.toHexByte(): String = (this and 0xFF).toString(16).uppercase().padStart(2, '0')

fun ByteArray.toHexString(separator: String = " "): String =
    joinToString(separator) { (it.toInt() and 0xFF).toHexByte() }

fun String.parseHexBytes(): ByteArray {
    val clean = replace(" ", "").replace("-", "").trim()
    require(clean.isNotEmpty() && clean.length % 2 == 0) {
        "Hex string must have non-empty even length: '$this'"
    }
    return ByteArray(clean.length / 2) { i ->
        val value = clean.substring(i * 2, i * 2 + 2).toIntOrNull(16)
            ?: throw IllegalArgumentException("Invalid hex characters in '$this'")
        value.toByte()
    }
}
