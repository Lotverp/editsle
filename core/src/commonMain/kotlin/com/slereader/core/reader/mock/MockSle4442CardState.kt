package com.slereader.core.reader

import com.slereader.core.protocol.ApduResponse

enum class MockVerifySwMode {
    PAYLOAD_EC_9000,
    SW2_EC_90XX,
    ISO_63CX,
}

enum class MockUnauthWriteMode {
    REJECT_6982,
    SILENT_9000_NOOP,
}

/**
 * In-memory SLE4442 state machine simulating EEPROM, 32-bit OTP protection memory,
 * and 3-bit error counter / 3-byte PSC masking.
 */
class MockSle4442CardState(
    initialMemory: ByteArray = ByteArray(256) { 0xFF.toByte() },
    initialProtection: ByteArray = ByteArray(4) { 0xFF.toByte() },
    initialPsc: ByteArray = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()),
    initialErrorCounter: UByte = 0x07u,
    val atr: ByteArray = byteArrayOf(0x3B, 0x04, 0xA2.toByte(), 0x13, 0x10, 0x91.toByte()),
    var verifySwMode: MockVerifySwMode = MockVerifySwMode.PAYLOAD_EC_9000,
    var unauthWriteMode: MockUnauthWriteMode = MockUnauthWriteMode.REJECT_6982,
) {
    init {
        require(initialMemory.size == 256) { "SLE4442 main memory must be 256 bytes" }
        require(initialProtection.size == 4) { "SLE4442 protection memory must be 4 bytes" }
        require(initialPsc.size == 3) { "SLE4442 PSC must be 3 bytes" }
    }

    val mainMemory: ByteArray = initialMemory.copyOf()
    val protectionMemory: ByteArray = initialProtection.copyOf()
    val psc: ByteArray = initialPsc.copyOf()
    var errorCounter: UByte = (initialErrorCounter.toInt() and 0x07).toUByte()
        private set
    var authenticated: Boolean = false
        private set
    var cardSelected: Boolean = false
        private set

    fun resetSession() {
        authenticated = false
    }

    fun handleApdu(apdu: ByteArray): ApduResponse {
        if (apdu.size < 4) return ApduResponse(ByteArray(0), 0x67, 0x00)
        val cla = apdu[0].toInt() and 0xFF
        val ins = apdu[1].toInt() and 0xFF
        val p1 = apdu[2].toInt() and 0xFF
        val p2 = apdu[3].toInt() and 0xFF
        val p3 = if (apdu.size >= 5) apdu[4].toInt() and 0xFF else 0

        if (cla != 0xFF) return ApduResponse(ByteArray(0), 0x6E, 0x00)

        return when (ins) {
            0xA4 -> handleSelect(apdu, p3)
            0xB0 -> handleReadMain(p1, p2, p3)
            0xB1 -> handleReadSecurity(p3)
            0xB2 -> handleReadProtection(p3)
            0x20 -> handleVerify(apdu, p3)
            0xD0 -> handleWriteMain(apdu, p1, p2, p3)
            0xD1 -> handleProtect(apdu, p2, p3)
            0xD2 -> handleChangePsc(apdu, p1, p2, p3)
            else -> ApduResponse(ByteArray(0), 0x6D, 0x00)
        }
    }

    private fun handleSelect(apdu: ByteArray, lc: Int): ApduResponse {
        if (lc != 1 || apdu.size < 6 || apdu[5] != 0x06.toByte()) {
            return ApduResponse(ByteArray(0), 0x6A, 0x80)
        }
        cardSelected = true
        return ApduResponse(ByteArray(0), 0x90, 0x00)
    }

    private fun handleReadMain(p1: Int, p2: Int, le: Int): ApduResponse {
        if (p1 != 0 || le == 0 || p2 + le > mainMemory.size) {
            return ApduResponse(ByteArray(0), 0x6B, 0x00)
        }
        return ApduResponse(mainMemory.copyOfRange(p2, p2 + le), 0x90, 0x00)
    }

    private fun handleReadSecurity(le: Int): ApduResponse {
        if (le != 4) return ApduResponse(ByteArray(0), 0x67, 0x00)
        val out = ByteArray(4)
        out[0] = errorCounter.toByte()
        if (authenticated) {
            psc.copyInto(out, destinationOffset = 1)
        }
        return ApduResponse(out, 0x90, 0x00)
    }

    private fun handleReadProtection(le: Int): ApduResponse {
        if (le != 4) return ApduResponse(ByteArray(0), 0x67, 0x00)
        return ApduResponse(protectionMemory.copyOf(), 0x90, 0x00)
    }

    private fun handleVerify(apdu: ByteArray, lc: Int): ApduResponse {
        if (lc != 3 || apdu.size < 8) return ApduResponse(ByteArray(0), 0x67, 0x00)
        val candidate = apdu.copyOfRange(5, 8)
        if (errorCounter.toInt() == 0) {
            authenticated = false
            return verifyFailureResponse(0)
        }
        return if (candidate.contentEquals(psc)) {
            errorCounter = 0x07u
            authenticated = true
            when (verifySwMode) {
                MockVerifySwMode.PAYLOAD_EC_9000 -> ApduResponse(byteArrayOf(0x07), 0x90, 0x00)
                MockVerifySwMode.SW2_EC_90XX -> ApduResponse(ByteArray(0), 0x90, 0x07)
                MockVerifySwMode.ISO_63CX -> ApduResponse(ByteArray(0), 0x90, 0x00)
            }
        } else {
            val nextEc = (errorCounter.toInt() shr 1) and 0x07
            errorCounter = nextEc.toUByte()
            authenticated = false
            verifyFailureResponse(nextEc)
        }
    }

    private fun verifyFailureResponse(ecAfter: Int): ApduResponse {
        val attempts = ecAfter.countOneBits()
        return when (verifySwMode) {
            MockVerifySwMode.PAYLOAD_EC_9000 -> ApduResponse(byteArrayOf(ecAfter.toByte()), 0x90, 0x00)
            MockVerifySwMode.SW2_EC_90XX -> ApduResponse(ByteArray(0), 0x90, ecAfter)
            MockVerifySwMode.ISO_63CX -> ApduResponse(ByteArray(0), 0x63, 0xC0 or attempts)
        }
    }

    private fun handleWriteMain(apdu: ByteArray, p1: Int, p2: Int, lc: Int): ApduResponse {
        if (p1 != 0 || lc == 0 || apdu.size < 5 + lc || p2 + lc > mainMemory.size) {
            return ApduResponse(ByteArray(0), 0x6B, 0x00)
        }
        if (!authenticated) return unauthenticatedResponse()
        for (i in 0 until lc) {
            val addr = p2 + i
            if (!isAddressProtected(addr)) {
                mainMemory[addr] = apdu[5 + i]
            }
        }
        return ApduResponse(ByteArray(0), 0x90, 0x00)
    }

    private fun handleProtect(apdu: ByteArray, addr: Int, lc: Int): ApduResponse {
        if (lc != 1 || apdu.size < 6 || addr !in 0 until 32) {
            return ApduResponse(ByteArray(0), 0x6B, 0x00)
        }
        if (!authenticated) return unauthenticatedResponse()
        // Compare-and-protect: burn protection bit (1 -> 0) only if byte matches EEPROM.
        if (mainMemory[addr] == apdu[5]) {
            val byteIdx = addr / 8
            val bitIdx = addr % 8
            val current = protectionMemory[byteIdx].toInt() and 0xFF
            protectionMemory[byteIdx] = (current and (1 shl bitIdx).inv()).toByte()
        }
        return ApduResponse(ByteArray(0), 0x90, 0x00)
    }

    private fun handleChangePsc(apdu: ByteArray, p1: Int, p2: Int, lc: Int): ApduResponse {
        if (p1 != 0 || p2 != 1 || lc != 3 || apdu.size < 8) {
            return ApduResponse(ByteArray(0), 0x6B, 0x00)
        }
        if (!authenticated) return unauthenticatedResponse()
        apdu.copyInto(psc, destinationOffset = 0, startIndex = 5, endIndex = 8)
        return ApduResponse(ByteArray(0), 0x90, 0x00)
    }

    private fun unauthenticatedResponse(): ApduResponse = when (unauthWriteMode) {
        MockUnauthWriteMode.REJECT_6982 -> ApduResponse(ByteArray(0), 0x69, 0x82)
        MockUnauthWriteMode.SILENT_9000_NOOP -> ApduResponse(ByteArray(0), 0x90, 0x00)
    }

    fun isAddressProtected(addr: Int): Boolean {
        if (addr !in 0 until 32) return false
        val byteVal = protectionMemory[addr / 8].toInt() and 0xFF
        return ((byteVal shr (addr % 8)) and 1) == 0
    }
}
