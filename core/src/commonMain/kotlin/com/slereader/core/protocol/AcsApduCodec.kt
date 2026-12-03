package com.slereader.core.protocol

/**
 * Pseudo-APDU builders (CLA = 0xFF) for ACS PC/SC synchronous memory card readers (ACR38/ACR39U).
 */
object AcsApduCodec {
    private const val CLA_ACS: Byte = 0xFF.toByte()

    private const val INS_SELECT_CARD: Byte = 0xA4.toByte()
    private const val INS_READ_BINARY: Byte = 0xB0.toByte()
    private const val INS_READ_SECURITY: Byte = 0xB1.toByte()
    private const val INS_READ_PROTECTION: Byte = 0xB2.toByte()
    private const val INS_VERIFY_PSC: Byte = 0x20.toByte()
    private const val INS_WRITE_BINARY: Byte = 0xD0.toByte()
    private const val INS_WRITE_PROTECTION: Byte = 0xD1.toByte()
    private const val INS_CHANGE_PSC_4442: Byte = 0xD2.toByte()

    /** Select synchronous memory card profile (`0x06` = SLE4442/5542, `0x05` = SLE4428). */
    fun selectCardType(cardTypeCode: Byte): ByteArray =
        byteArrayOf(CLA_ACS, INS_SELECT_CARD, 0x00, 0x00, 0x01, cardTypeCode)

    fun readBinary(addr: Int, length: Int): ByteArray {
        require(addr in 0..0xFFFF) { "Address out of 16-bit range: $addr" }
        require(length in 1..255) { "Read length must be 1..255, got $length" }
        return byteArrayOf(
            CLA_ACS,
            INS_READ_BINARY,
            ((addr shr 8) and 0xFF).toByte(),
            (addr and 0xFF).toByte(),
            (length and 0xFF).toByte(),
        )
    }

    fun readSecurityMemory4442(): ByteArray =
        byteArrayOf(CLA_ACS, INS_READ_SECURITY, 0x00, 0x00, 0x04)

    /** TODO: Verify `FF B1 00 00 03` support on physical ACR39U with SLE4428. */
    fun readPresentationErrorCounter4428(): ByteArray =
        byteArrayOf(CLA_ACS, INS_READ_SECURITY, 0x00, 0x00, 0x03)

    fun readProtection4442(): ByteArray =
        byteArrayOf(CLA_ACS, INS_READ_PROTECTION, 0x00, 0x00, 0x04)

    /** TODO: Verify `P1/P2` encoding for `FF B2` on physical ACR39U with SLE4428. */
    fun readProtection4428Page(page: Int): ByteArray {
        require(page in 0..3) { "SLE4428 protection page must be 0..3, got $page" }
        return byteArrayOf(CLA_ACS, INS_READ_PROTECTION, page.toByte(), 0x00, 0x20)
    }

    fun verifyPsc(psc: ByteArray): ByteArray {
        require(psc.size == 2 || psc.size == 3) { "PSC must be 2 or 3 bytes, got ${psc.size}" }
        return byteArrayOf(CLA_ACS, INS_VERIFY_PSC, 0x00, 0x00, psc.size.toByte()) + psc
    }

    fun writeBinary(addr: Int, data: ByteArray): ByteArray {
        require(addr in 0..0xFFFF) { "Address out of 16-bit range: $addr" }
        require(data.isNotEmpty() && data.size <= 255) { "Write chunk length must be 1..255, got ${data.size}" }
        return byteArrayOf(
            CLA_ACS,
            INS_WRITE_BINARY,
            ((addr shr 8) and 0xFF).toByte(),
            (addr and 0xFF).toByte(),
            data.size.toByte(),
        ) + data
    }

    /** Compare-and-protect byte `addr` (`0..31`): burns OTP bit (`1 -> 0`) only if `currentByte` matches EEPROM. */
    fun protectByte4442(addr: Int, currentByte: Byte): ByteArray {
        require(addr in 0 until 32) { "SLE4442 protectable address must be 0..31, got $addr" }
        return byteArrayOf(CLA_ACS, INS_WRITE_PROTECTION, 0x00, addr.toByte(), 0x01, currentByte)
    }

    /** Compare-and-protect contiguous range (max 16 bytes) outside SLE4428 security area (`0..1020`). */
    fun protectRange4428(addr: Int, currentData: ByteArray): ByteArray {
        require(addr in 0..1020) { "SLE4428 protectable address out of safe range (0..1020): $addr" }
        require(currentData.isNotEmpty() && currentData.size <= 16) {
            "Protect chunk size must be 1..16, got ${currentData.size}"
        }
        return byteArrayOf(
            CLA_ACS,
            INS_WRITE_PROTECTION,
            ((addr shr 8) and 0xFF).toByte(),
            (addr and 0xFF).toByte(),
            currentData.size.toByte(),
        ) + currentData
    }

    fun changePsc4442(newPsc: ByteArray): ByteArray {
        require(newPsc.size == 3) { "SLE4442 PSC must be 3 bytes, got ${newPsc.size}" }
        return byteArrayOf(CLA_ACS, INS_CHANGE_PSC_4442, 0x00, 0x01, 0x03) + newPsc
    }

    /**
     * Writes the 2-byte PSC at SLE4428 addresses `0x03FE..0x03FF`.
     * TODO: Verify on physical ACR39U whether `FF D0 03 FE 02` or `FF D2` is required.
     */
    fun changePsc4428(newPsc: ByteArray): ByteArray {
        require(newPsc.size == 2) { "SLE4428 PSC must be 2 bytes, got ${newPsc.size}" }
        return writeBinary(addr = 1022, data = newPsc)
    }
}
