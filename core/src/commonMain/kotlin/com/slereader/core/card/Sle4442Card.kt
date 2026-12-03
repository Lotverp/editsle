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

class Sle4442Card(
    override val cardType: CardType,
    connection: CardConnection,
    logger: CardLogger,
) : BaseSleCard(connection, logger) {

    init {
        require(cardType == CardType.SLE4442 || cardType == CardType.SLE5542) {
            "Sle4442Card only supports SLE4442/SLE5542, got $cardType"
        }
        _mainMemory = ByteArray(MEMORY_SIZE) { 0xFF.toByte() }
        rebuildPages()
    }

    override val memorySize: Int = MEMORY_SIZE
    override val pscLength: Int = PSC_LENGTH
    override val maxReadChunk: Int = MAX_READ_CHUNK
    override val readLabel: String = "READ"

    override suspend fun readAll(): ByteArray {
        _isAuthenticated = false
        runCatching {
            val selectCode = cardType.acsSelectCode ?: 0x06
            transmitRaw(AcsApduCodec.selectCardType(selectCode), "SELECT_${cardType.displayName}")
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
        val resp = transmitExpect9000(AcsApduCodec.readProtection4442(), "READ_PROTECTION_4442")
        val decoded = ProtectionCodec.decode(resp.data)
        _protectionMap = decoded
        logger.info("Protection bits decoded (${decoded.size} bits)", "log.pm_decoded")
        return decoded
    }

    override suspend fun readSecurityMemory(): SecurityMemory {
        val resp = transmitExpect9000(AcsApduCodec.readSecurityMemory4442(), "READ_SECURITY_4442")
        if (resp.data.size < 4) {
            throw CardException.TransportError("Security memory read < 4 bytes", "error.security_memory_short")
        }
        val sm = SecurityMemory.fromSle4442(resp.data, authenticated = _isAuthenticated)
        _securityMemory = sm
        return sm
    }

    override suspend fun authenticate(psc: ByteArray): SecurityMemory {
        if (psc.size != PSC_LENGTH) {
            throw CardException.InvalidPscFormat(PSC_LENGTH, psc.size)
        }
        _isAuthenticated = false

        val smBefore = readSecurityMemory()
        logger.security(
            "Security counter before AUTH: raw=0x${smBefore.rawErrorCounter.toString(16)} (${smBefore.attemptsRemaining} attempts)",
            "log.security_before_auth",
        )
        if (smBefore.isLocked) {
            throw CardException.CardLocked()
        }

        val verifyResp = transmitRaw(AcsApduCodec.verifyPsc(psc), "VERIFY_PSC_4442")
        val swIndicatesFailure = !verifyResp.isSw90xx ||
            (verifyResp.sw2 != 0x00 && verifyResp.sw2 != 0x07) ||
            (verifyResp.data.size == 1 && (verifyResp.data[0].toInt() and 0x07) != 0x07)

        // Always re-read security memory: ACS readers may return SW1=90 even on failure,
        // and an unauthenticated card masks PSC bytes as 00 00 00.
        val smAfter = readSecurityMemory()

        if (swIndicatesFailure) {
            _isAuthenticated = false
            logger.security("Authentication rejected (SW=${verifyResp.swHex()}, attempts=${smAfter.attemptsRemaining})", "log.auth_fail")
            throw CardException.AuthenticationFailed(
                attemptsRemaining = smAfter.attemptsRemaining,
                rawErrorCounter = smAfter.rawErrorCounter,
                sw1 = verifyResp.sw1,
                sw2 = verifyResp.sw2,
            )
        }

        val ecIsReset = smAfter.rawErrorCounter == SecurityMemory.SLE4442_FULL_EC
        val pscMatches = smAfter.rawPscBytes.contentEquals(psc)
        if (!ecIsReset || !pscMatches) {
            _isAuthenticated = false
            logger.security(
                "Authentication post-check failed (EC=0x${smAfter.rawErrorCounter.toString(16)}, attempts=${smAfter.attemptsRemaining})",
                "log.auth_fail",
            )
            throw CardException.AuthenticationFailed(
                attemptsRemaining = smAfter.attemptsRemaining,
                rawErrorCounter = smAfter.rawErrorCounter,
                sw1 = verifyResp.sw1,
                sw2 = verifyResp.sw2,
            )
        }

        _isAuthenticated = true
        _securityMemory = SecurityMemory.fromSle4442(smAfter.rawBytes, authenticated = true)
        logger.security("PIN accepted. Attempts left=${smAfter.attemptsRemaining}", "log.auth_ok")
        return _securityMemory!!
    }

    override suspend fun recoverPscSafe(): SecurityMemory {
        logger.security("Safe recovery (read only)...", "log.psc_recovery_safe")
        val sm = readSecurityMemory()
        if (sm.isLocked) {
            throw CardException.CardLocked()
        }
        if (sm.rawPscBytes.all { it == 0.toByte() }) {
            throw CardException.PscUnreadable()
        }
        logger.security("PSC visible in security memory: ${sm.rawPscBytes.toHexString()}", "log.psc_visible")
        return sm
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
        transmitExpect9000(AcsApduCodec.writeBinary(addr, chunk), "WRITE_4442[$addr:${chunk.size}]")
        logger.write("Wrote ${chunk.size} bytes at $addr: ${chunk.toHexString()}", "log.write_chunk")
        updateMemorySlice(addr, chunk)
    }

    override suspend fun protectBytes(indices: List<Int>, confirmed: Boolean) {
        if (!confirmed) throw CardException.ConfirmationRequired()
        requireAuthenticated()
        if (indices.isEmpty()) return

        for (addr in indices) {
            if (addr !in 0 until PROTECTABLE_BYTES) {
                throw CardException.InvalidAddress("SLE4442 protectable address must be 0..31, got $addr")
            }
        }

        val pm = readProtectionMap()
        val targets = pm.filterWritableTargets(indices)
        for (addr in targets) {
            transmitExpect9000(AcsApduCodec.protectByte4442(addr, _mainMemory[addr]), "PROTECT_4442[$addr]")
            logger.write("Protected byte $addr (irreversible)", "log.protect_byte")
        }
        readProtectionMap()
    }

    override suspend fun changePsc(newPsc: ByteArray) {
        requireAuthenticated()
        if (newPsc.size != PSC_LENGTH) {
            throw CardException.InvalidPscFormat(PSC_LENGTH, newPsc.size)
        }
        transmitExpect9000(AcsApduCodec.changePsc4442(newPsc), "CHANGE_PSC_4442")
        logger.security("PIN changed successfully.", "log.change_psc_ok")
        readSecurityMemory()
    }

    companion object {
        const val MEMORY_SIZE = 256
        const val PSC_LENGTH = 3
        const val PROTECTABLE_BYTES = 32
        const val MAX_READ_CHUNK = 240
    }
}
