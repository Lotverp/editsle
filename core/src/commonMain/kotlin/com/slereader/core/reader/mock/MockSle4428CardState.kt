package com.slereader.core.reader

import com.slereader.core.protocol.ApduResponse

/**
 * In-memory SLE4428 state machine simulating 1024-byte EEPROM, 1024-bit OTP protection,
 * 8-bit error counter at 0x03FD, and 2-byte PSC at 0x03FE..0x03FF.
 */
class MockSle4428CardState(
    initialMemory: ByteArray = ByteArray(1024) { 0xFF.toByte() },
    initialProtection: ByteArray = ByteArray(128) { 0xFF.toByte() },
    initialPsc: ByteArray = byteArrayOf(0xFF.toByte(), 0xFF.toByte()),
    initialErrorCounter: UByte = 0xFFu,
    val atr: ByteArray = byteArrayOf(0x3B, 0x04, 0x92.toByte(), 0x23, 0x10, 0x91.toByte()),
    var verifySwMode: MockVerifySwMode = MockVerifySwMode.PAYLOAD_EC_9000,
    var unauthWriteMode: MockUnauthWriteMode = MockUnauthWriteMode.REJECT_6982,
) {
    init {
        require(initialMemory.size == 1024) { "SLE4428 main memory must be 1024 bytes" }
        require(initialProtection.size == 128) { "SLE4428 protection memory must be 128 bytes" }
        require(initialPsc.size == 2) { "SLE4428 PSC must be 2 bytes" }
    }

    val mainMemory: ByteArray = initialMemory.copyOf()
    val protectionMemory: ByteArray = initialProtection.copyOf()
    val psc: ByteArray = initialPsc.copyOf()
    var errorCounter: UByte = initialErrorCounter
        private set
    var authenticated: Boolean = false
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
            0xA4 -> if (p3 == 1 && apdu.size >= 6 && apdu[5] == 0x05.toByte()) {
                ApduResponse(ByteArray(0), 0x90, 0x00)
            } else {
                ApduResponse(ByteArray(0), 0x6A, 0x80)
            }
            0xB0 -> handleReadMain((p1 shl 8) or p2, p3)
            0xB1 -> handleReadErrorCounter(p3)
            0xB2 -> handleReadProtectionPage(p1, p3)
            0x20 -> handleVerify(apdu, p3)
            0xD0 -> handleWriteMain(apdu, (p1 shl 8) or p2, p3)
            0xD1 -> handleProtect(apdu, (p1 shl 8) or p2, p3)
            else -> ApduResponse(ByteArray(0), 0x6D, 0x00)
        }
    }

    private fun handleReadMain(addr: Int, le: Int): ApduResponse {
        if (le == 0 || addr + le > mainMemory.size) return ApduResponse(ByteArray(0), 0x6B, 0x00)
        val out = ByteArray(le)
        for (i in 0 until le) {
            val a = addr + i
            out[i] = when (a) {
                1022 -> if (authenticated) psc[0] else 0x00
                1023 -> if (authenticated) psc[1] else 0x00
                1021 -> errorCounter.toByte()
                else -> mainMemory[a]
            }
        }
        return ApduResponse(out, 0x90, 0x00)
    }

    private fun handleReadErrorCounter(le: Int): ApduResponse {
        if (le != 3) return ApduResponse(ByteArray(0), 0x67, 0x00)
        return ApduResponse(byteArrayOf(errorCounter.toByte(), 0x00, 0x00), 0x90, 0x00)
    }

    private fun handleReadProtectionPage(page: Int, le: Int): ApduResponse {
        if (page !in 0..3 || le != 32) return ApduResponse(ByteArray(0), 0x6B, 0x00)
        val start = page * 32
        return ApduResponse(protectionMemory.copyOfRange(start, start + 32), 0x90, 0x00)
    }

    private fun handleVerify(apdu: ByteArray, lc: Int): ApduResponse {
        if (lc != 2 || apdu.size < 7) return ApduResponse(ByteArray(0), 0x67, 0x00)
        val candidate = apdu.copyOfRange(5, 7)
        if (errorCounter.toInt() == 0) {
            authenticated = false
            return verifyFailureResponse(0)
        }
        return if (candidate.contentEquals(psc)) {
            errorCounter = 0xFFu
            authenticated = true
            when (verifySwMode) {
                MockVerifySwMode.PAYLOAD_EC_9000 -> ApduResponse(byteArrayOf(0xFF.toByte()), 0x90, 0x00)
                MockVerifySwMode.SW2_EC_90XX -> ApduResponse(ByteArray(0), 0x90, 0xFF)
                MockVerifySwMode.ISO_63CX -> ApduResponse(ByteArray(0), 0x90, 0x00)
            }
        } else {
            val nextEc = (errorCounter.toInt() shr 1) and 0xFF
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
            MockVerifySwMode.ISO_63CX -> ApduResponse(ByteArray(0), 0x63, 0xC0 or (attempts and 0x0F))
        }
    }

    private fun handleWriteMain(apdu: ByteArray, addr: Int, lc: Int): ApduResponse {
        if (lc == 0 || apdu.size < 5 + lc || addr + lc > mainMemory.size) {
            return ApduResponse(ByteArray(0), 0x6B, 0x00)
        }
        if (!authenticated) return unauthenticatedResponse()
        for (i in 0 until lc) {
            val a = addr + i
            if (isAddressProtected(a)) continue
            when (a) {
                1022 -> psc[0] = apdu[5 + i]
                1023 -> psc[1] = apdu[5 + i]
                1021 -> {}
                else -> mainMemory[a] = apdu[5 + i]
            }
        }
        return ApduResponse(ByteArray(0), 0x90, 0x00)
    }

    private fun handleProtect(apdu: ByteArray, addr: Int, lc: Int): ApduResponse {
        if (lc == 0 || apdu.size < 5 + lc || addr + lc > mainMemory.size) {
            return ApduResponse(ByteArray(0), 0x6B, 0x00)
        }
        if (!authenticated) return unauthenticatedResponse()
        for (i in 0 until lc) {
            val a = addr + i
            if (mainMemory[a] == apdu[5 + i]) {
                val byteIdx = a / 8
                val bitIdx = a % 8
                val cur = protectionMemory[byteIdx].toInt() and 0xFF
                protectionMemory[byteIdx] = (cur and (1 shl bitIdx).inv()).toByte()
            }
        }
        return ApduResponse(ByteArray(0), 0x90, 0x00)
    }

    private fun unauthenticatedResponse(): ApduResponse = when (unauthWriteMode) {
        MockUnauthWriteMode.REJECT_6982 -> ApduResponse(ByteArray(0), 0x69, 0x82)
        MockUnauthWriteMode.SILENT_9000_NOOP -> ApduResponse(ByteArray(0), 0x90, 0x00)
    }

    fun isAddressProtected(addr: Int): Boolean {
        if (addr !in 0 until 1024) return false
        val byteVal = protectionMemory[addr / 8].toInt() and 0xFF
        return ((byteVal shr (addr % 8)) and 1) == 0
    }
}
