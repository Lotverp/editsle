package com.slereader.core.card

import com.slereader.core.logging.CardLogger
import com.slereader.core.model.CardException
import com.slereader.core.model.CardType
import com.slereader.core.model.ProtectionMap
import com.slereader.core.model.SecurityMemory
import com.slereader.core.protocol.AcsApduCodec
import com.slereader.core.protocol.ProtectionCodec
import com.slereader.core.protocol.toHexString
import com.slereader.core.reader.CardConnection

class Sle4428Card(
    connection: CardConnection,
    logger: CardLogger,
) : BaseSleCard(connection, logger) {

    init {
        _mainMemory = ByteArray(MEMORY_SIZE) { 0xFF.toByte() }
        rebuildPages()
    }

    override val cardType: CardType = CardType.SLE4428
    override val memorySize: Int = MEMORY_SIZE
    override val pscLength: Int = PSC_LENGTH
    override val maxReadChunk: Int = MAX_READ_CHUNK
    override val readLabel: String = "READ_4428"

    override suspend fun readAll(): ByteArray {
        _isAuthenticated = false
        runCatching {
            val selectCode = cardType.acsSelectCode ?: 0x05
            transmitRaw(AcsApduCodec.selectCardType(selectCode), "SELECT_SLE4428")
        }
        val data = readRange(0, MEMORY_SIZE)
        _mainMemory = data.copyOf()
        rebuildPages()
        runCatching { readProtectionMap() }
            .onFailure { logger.warn("Could not read protection memory: ${it.message}") }
        runCatching { readSecurityMemory() }
            .onFailure { logger.warn("Could not read security memory: ${it.message}") }
        return data
    }

    override suspend fun readProtectionMap(): ProtectionMap {
        val rawPm = ByteArray(PROTECTION_BYTES)
        for (page in 0 until 4) {
            val resp = transmitExpect9000(
                AcsApduCodec.readProtection4428Page(page),
                "READ_PROT_PAGE_$page",
            )
            if (resp.data.size < 32) {
                throw CardException.TransportError(
                    "Short protection page $page response (${resp.data.size} bytes, expected 32)",
                    "msg.error_card_read",
                )
            }
            resp.data.copyInto(rawPm, destinationOffset = page * 32, startIndex = 0, endIndex = 32)
        }
        val decoded = ProtectionCodec.decode(rawPm)
        _protectionMap = decoded
        logger.info("Protection bits decoded (${decoded.size} bits)", "log.pm_decoded")
        return decoded
    }

    override suspend fun readSecurityMemory(): SecurityMemory? {
        // TODO: Verify whether ACR39U supports `FF B1 00 00 03` on SLE4428.
        return try {
            val resp = transmitRaw(
                AcsApduCodec.readPresentationErrorCounter4428(),
                "READ_EC_4428",
            )
            if (!resp.isSw9000 || resp.data.isEmpty()) {
                null
            } else {
                val ec = (resp.data[0].toInt() and 0xFF).toUByte()
                val sm = SecurityMemory.fromSle4428ErrorCounter(ec)
                _securityMemory = sm
                sm
            }
        } catch (_: Throwable) {
            null
        }
    }

    override suspend fun authenticate(psc: ByteArray): SecurityMemory {
        if (psc.size != PSC_LENGTH) {
            throw CardException.InvalidPscFormat(PSC_LENGTH, psc.size)
        }
        _isAuthenticated = false

        val smBefore = readSecurityMemory()
        if (smBefore != null && smBefore.isLocked) {
            throw CardException.CardLocked()
        }

        val verifyResp = transmitRaw(AcsApduCodec.verifyPsc(psc), "VERIFY_PSC_4428")
        val swFailure = !verifyResp.isSw90xx || (verifyResp.sw2 != 0x00 && verifyResp.sw2 != 0xFF)
        val payloadEcByte = if (verifyResp.data.size == 1) {
            (verifyResp.data[0].toInt() and 0xFF).toUByte()
        } else {
            null
        }
        val payloadFailure = payloadEcByte != null && payloadEcByte != SecurityMemory.SLE4428_FULL_EC

        val smAfter = readSecurityMemory()
        val postEcFailure = smAfter != null && smAfter.rawErrorCounter != SecurityMemory.SLE4428_FULL_EC

        if (swFailure || payloadFailure || postEcFailure) {
            _isAuthenticated = false
            val resolvedSm = smAfter ?: payloadEcByte?.let { SecurityMemory.fromSle4428ErrorCounter(it) }
            logger.security("SLE4428 authentication failed (SW=${verifyResp.swHex()})", "log.auth_fail")
            throw CardException.AuthenticationFailed(
                attemptsRemaining = resolvedSm?.attemptsRemaining,
                rawErrorCounter = resolvedSm?.rawErrorCounter,
                sw1 = verifyResp.sw1,
                sw2 = verifyResp.sw2,
            )
        }

        _isAuthenticated = true
        val finalSm = smAfter ?: SecurityMemory.fromSle4428ErrorCounter(SecurityMemory.SLE4428_FULL_EC)
        _securityMemory = finalSm
        logger.security("SLE4428 PIN accepted.", "log.auth_ok")
        return finalSm
    }

    override suspend fun recoverPscSafe(): SecurityMemory {
        throw CardException.UnsupportedCardType(
            cardType = CardType.SLE4428,
            message = "Read-only safe PSC recovery is only supported on SLE4442/SLE5542.",
            messageKey = "msg.psc_recovery_not_supported",
        )
    }

    override suspend fun validateWritableAddresses(addresses: List<Int>) {
        guardSecurityArea(addresses)
        super.validateWritableAddresses(addresses)
    }

    override suspend fun writeBytes(addr: Int, data: ByteArray) {
        requireAuthenticated()
        if (data.isEmpty()) return
        if (addr < 0 || addr + data.size > MEMORY_SIZE) {
            throw CardException.InvalidAddress("Write range [$addr, len=${data.size}] out of 0..$MEMORY_SIZE")
        }
        validateWritableAddresses((addr until addr + data.size).toList())
        writeChunks(addr, data)
    }

    override suspend fun writeChunkUnchecked(addr: Int, chunk: ByteArray) {
        transmitExpect9000(AcsApduCodec.writeBinary(addr, chunk), "WRITE_4428[$addr:${chunk.size}]")
        logger.write("Wrote ${chunk.size} bytes at $addr: ${chunk.toHexString()}", "log.write")
        updateMemorySlice(addr, chunk)
    }

    override suspend fun protectBytes(indices: List<Int>, confirmed: Boolean) {
        if (!confirmed) throw CardException.ConfirmationRequired()
        requireAuthenticated()
        if (indices.isEmpty()) return

        for (addr in indices) {
            if (addr !in 0 until MEMORY_SIZE) {
                throw CardException.InvalidAddress("SLE4428 address must be 0..1023, got $addr")
            }
        }
        guardSecurityArea(indices)

        val pm = readProtectionMap()
        val targets = pm.filterWritableTargets(indices)
        if (targets.isEmpty()) return

        val ranges = ProtectionCodec.groupContiguousRanges(targets, maxChunkSize = MAX_WRITE_CHUNK)
        for (range in ranges) {
            val currentData = _mainMemory.copyOfRange(range.first, range.last + 1)
            transmitExpect9000(
                AcsApduCodec.protectRange4428(range.first, currentData),
                "PROTECT_4428[${range.first}:${currentData.size}]",
            )
            logger.write("Protected bytes ${range.first}..${range.last} (irreversible)", "log.protect")
        }
        readProtectionMap()
    }

    override suspend fun changePsc(newPsc: ByteArray) {
        requireAuthenticated()
        if (newPsc.size != PSC_LENGTH) {
            throw CardException.InvalidPscFormat(PSC_LENGTH, newPsc.size)
        }
        transmitExpect9000(AcsApduCodec.changePsc4428(newPsc), "CHANGE_PSC_4428")
        logger.security("SLE4428 PIN changed successfully.", "log.change_psc_ok")
    }

    private fun guardSecurityArea(addresses: List<Int>) {
        val forbidden = addresses.filter { it >= SECURITY_AREA_START }
        if (forbidden.isNotEmpty()) {
            throw CardException.SecurityAreaProtected(forbidden)
        }
    }

    companion object {
        const val MEMORY_SIZE = 1024
        const val PSC_LENGTH = 2
        const val PROTECTION_BYTES = 128
        const val MAX_READ_CHUNK = 128
        const val SECURITY_AREA_START = 1021 // 0x03FD (EC), 0x03FE..0x03FF (PSC1..PSC2)
    }
}
