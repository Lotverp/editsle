package com.slereader.core.card

import com.slereader.core.logging.CardLogger
import com.slereader.core.logging.LogLevel
import com.slereader.core.model.CardException
import com.slereader.core.model.CardSnapshot
import com.slereader.core.model.ChipInfo
import com.slereader.core.model.Page16
import com.slereader.core.model.ProtectionMap
import com.slereader.core.model.SecurityMemory
import com.slereader.core.protocol.AcsApduCodec
import com.slereader.core.protocol.ApduResponse
import com.slereader.core.protocol.ChipDataDecoder
import com.slereader.core.protocol.ProtectionCodec
import com.slereader.core.protocol.toHexString
import com.slereader.core.reader.CardConnection

abstract class BaseSleCard(
    protected val connection: CardConnection,
    protected val logger: CardLogger,
) : SleCard {

    protected abstract val maxReadChunk: Int
    protected abstract val readLabel: String

    protected var _isAuthenticated: Boolean = false
    override val isAuthenticated: Boolean get() = _isAuthenticated

    protected lateinit var _mainMemory: ByteArray
    override val mainMemory: ByteArray get() = _mainMemory.copyOf()

    protected var _pages: List<Page16> = emptyList()
    override val pages: List<Page16> get() = _pages

    protected var _protectionMap: ProtectionMap? = null
    override val protectionMap: ProtectionMap? get() = _protectionMap

    protected var _securityMemory: SecurityMemory? = null
    override val securityMemory: SecurityMemory? get() = _securityMemory

    protected suspend fun transmitRaw(apdu: ByteArray, description: String): ApduResponse {
        logger.log(LogLevel.APDU_TX, "<< $description: ${apdu.toHexString()}", "log.apdu_send")
        val response = try {
            connection.transmit(apdu)
        } catch (ce: CardException) {
            throw ce
        } catch (t: Throwable) {
            throw CardException.TransportError("APDU transmit failed ($description): ${t.message}", cause = t)
        }

        if (response.data.isNotEmpty()) {
            logger.log(
                LogLevel.APDU_RX,
                ">> DATA: ${response.data.toHexString()} | SW=${response.swHex()}",
                "log.apdu_recv",
            )
        } else {
            logger.log(
                LogLevel.APDU_RX,
                ">> SW=${response.swHex()}",
                if (response.isSw90xx) "log.sw_ok" else "log.sw_error",
            )
        }
        return response
    }

    protected suspend fun transmitExpect9000(apdu: ByteArray, description: String): ApduResponse {
        val response = transmitRaw(apdu, description)
        if (!response.isSw9000) {
            throw CardException.SwError(response.sw1, response.sw2, description)
        }
        return response
    }

    override suspend fun readRange(addr: Int, length: Int): ByteArray {
        if (addr < 0 || length <= 0 || addr + length > memorySize) {
            throw CardException.InvalidAddress("Read range [$addr, len=$length] out of 0..$memorySize")
        }
        val out = ByteArray(length)
        var pos = addr
        var offset = 0
        while (offset < length) {
            val chunk = minOf(length - offset, maxReadChunk)
            val resp = transmitExpect9000(
                AcsApduCodec.readBinary(pos, chunk),
                "$readLabel[$pos:$chunk]",
            )
            if (resp.data.isEmpty()) {
                throw CardException.TransportError("Empty read response at addr $pos", "msg.error_card_read")
            }
            val copied = minOf(resp.data.size, length - offset)
            resp.data.copyInto(out, destinationOffset = offset, startIndex = 0, endIndex = copied)
            pos += copied
            offset += copied
        }
        return out
    }

    override suspend fun readPage(addrFrom: Int): Page16 {
        if (addrFrom % Page16.PAGE_SIZE != 0 || addrFrom !in 0 until memorySize) {
            throw CardException.InvalidAddress(
                "Start address must be multiple of ${Page16.PAGE_SIZE} in 0..${memorySize - Page16.PAGE_SIZE}: $addrFrom",
            )
        }
        val data = readRange(addrFrom, Page16.PAGE_SIZE)
        updateMemorySlice(addrFrom, data)
        return _pages[addrFrom / Page16.PAGE_SIZE]
    }

    protected fun rebuildPages() {
        _pages = Page16.fromMemory(_mainMemory)
    }

    protected fun updateMemorySlice(addr: Int, bytes: ByteArray) {
        bytes.copyInto(_mainMemory, destinationOffset = addr)
        rebuildPages()
    }

    protected suspend fun writeChunks(addr: Int, data: ByteArray) {
        var offset = 0
        while (offset < data.size) {
            val len = minOf(MAX_WRITE_CHUNK, data.size - offset)
            writeChunkUnchecked(addr + offset, data.copyOfRange(offset, offset + len))
            offset += len
        }
    }

    override suspend fun writePage(page: Page16) {
        requireAuthenticated()
        logger.write("Writing page ${page.addrFrom}..${page.addrTo}", "msg.page_write")
        writeBytes(page.addrFrom, page.data)
    }

    override suspend fun writeChanges(newMemory: ByteArray): List<IntRange> {
        requireAuthenticated()
        if (newMemory.size != memorySize) {
            throw CardException.InvalidAddress("Expected $memorySize bytes, got ${newMemory.size}")
        }
        val changedIndices = (0 until memorySize).filter { _mainMemory[it] != newMemory[it] }
        if (changedIndices.isEmpty()) return emptyList()

        validateWritableAddresses(changedIndices)

        val ranges = ProtectionCodec.groupContiguousRanges(changedIndices, maxChunkSize = MAX_WRITE_CHUNK)
        for (range in ranges) {
            writeChunkUnchecked(range.first, newMemory.copyOfRange(range.first, range.last + 1))
        }
        return ranges
    }

    protected fun requireAuthenticated() {
        if (!_isAuthenticated) {
            throw CardException.NotAuthenticated()
        }
    }

    protected open suspend fun validateWritableAddresses(addresses: List<Int>) {
        if (addresses.isEmpty()) return
        for (addr in addresses) {
            if (addr !in 0 until memorySize) {
                throw CardException.InvalidAddress("Address $addr out of bounds (0..${memorySize - 1})")
            }
        }
        val pm = _protectionMap ?: readProtectionMap()
        val protectedTargets = addresses.filter { pm.isProtected(it) }
        if (protectedTargets.isNotEmpty()) {
            throw CardException.ProtectedByteWrite(protectedTargets)
        }
    }

    protected abstract suspend fun writeChunkUnchecked(addr: Int, chunk: ByteArray)

    override fun decodeChipInfo(): ChipInfo =
        ChipDataDecoder.decode(
            atr = connection.atr,
            detectedType = cardType,
            memory = _mainMemory,
            securityMemory = _securityMemory,
        )

    override fun snapshot(): CardSnapshot = CardSnapshot(
        cardType = cardType,
        atr = connection.atr.copyOf(),
        mainMemory = mainMemory,
        pages = pages,
        protectionMap = protectionMap,
        securityMemory = securityMemory,
        isAuthenticated = isAuthenticated,
        chipInfo = decodeChipInfo(),
    )

    companion object {
        const val MAX_WRITE_CHUNK = 16
    }
}
