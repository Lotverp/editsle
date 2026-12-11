package com.slereader.core.controller

import com.slereader.core.card.CardFactory
import com.slereader.core.card.SleCard
import com.slereader.core.logging.CardLogger
import com.slereader.core.logging.InMemoryCardLogger
import com.slereader.core.model.CardException
import com.slereader.core.model.CardSnapshot
import com.slereader.core.model.CardType
import com.slereader.core.model.Page16
import com.slereader.core.model.ProtectionMap
import com.slereader.core.model.SecurityMemory
import com.slereader.core.protocol.AtrDetector
import com.slereader.core.protocol.toHexString
import com.slereader.core.reader.CardConnection
import com.slereader.core.reader.CardReader
import com.slereader.core.reader.ReaderDevice
import com.slereader.core.storage.BinCodec
import com.slereader.core.storage.TagDumpCodec
import com.slereader.core.storage.TagDumpFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SessionState(
    val readers: List<ReaderDevice> = emptyList(),
    val connectedReader: ReaderDevice? = null,
    val atr: ByteArray? = null,
    val detectedType: CardType? = null,
    val snapshot: CardSnapshot? = null,
    val isBusy: Boolean = false,
) {
    val isConnected: Boolean get() = connectedReader != null
    val isAuthenticated: Boolean get() = snapshot?.isAuthenticated == true

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SessionState) return false
        return readers == other.readers &&
            connectedReader == other.connectedReader &&
            (atr?.contentEquals(other.atr) ?: (other.atr == null)) &&
            detectedType == other.detectedType &&
            snapshot == other.snapshot &&
            isBusy == other.isBusy
    }

    override fun hashCode(): Int {
        var result = readers.hashCode()
        result = 31 * result + (connectedReader?.hashCode() ?: 0)
        result = 31 * result + (atr?.contentHashCode() ?: 0)
        result = 31 * result + (detectedType?.hashCode() ?: 0)
        result = 31 * result + (snapshot?.hashCode() ?: 0)
        result = 31 * result + isBusy.hashCode()
        return result
    }
}

/**
 * Pure Kotlin Multiplatform controller coordinating reader lifecycle, card detection,
 * authentication, read/write/protect operations, and BIN import/export.
 */
class SleSessionManager(
    private val reader: CardReader?,
    val logger: CardLogger = InMemoryCardLogger(),
) {
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val opMutex = Mutex()
    private var connection: CardConnection? = null
    private var activeCard: SleCard? = null

    suspend fun refreshReaders(interactive: Boolean = false): List<ReaderDevice> =
        opMutex.withLock {
            withBusy { refreshReadersInternal(interactive) }
        }

    private suspend fun refreshReadersInternal(interactive: Boolean): List<ReaderDevice> {
        val r = reader ?: return emptyList()
        val found = if (interactive) r.requestReaderPermission() else r.listReaders()
        _state.value = _state.value.copy(readers = found)
        logger.info("Found ${found.size} reader(s)", if (found.isEmpty()) "msg.no_readers" else "msg.readers_found")
        return found
    }

    suspend fun connect(device: ReaderDevice? = null): ByteArray = opMutex.withLock {
        withBusy {
            val r = reader ?: throw CardException.TransportError("No reader provider available")
            disconnectInternal()

            val target = device ?: r.selectPreferredReader(refreshReadersInternal(interactive = false))
                ?: throw CardException.TransportError("No readers found.", "msg.no_readers")

            val conn = r.connect(target)
            connection = conn
            val detected = AtrDetector.detect(conn.atr)
            logger.info("Connected to ${target.name} | ATR: ${conn.atr.toHexString()}", "msg.connected_to")
            logger.info("ATR detected type: ${detected.displayName}", "log.atr_received")

            _state.value = _state.value.copy(
                connectedReader = target,
                atr = conn.atr.copyOf(),
                detectedType = detected,
                snapshot = null,
            )
            conn.atr.copyOf()
        }
    }

    suspend fun disconnect() = opMutex.withLock {
        disconnectInternal()
    }

    private suspend fun disconnectInternal() {
        val wasConnected = connection != null || _state.value.connectedReader != null
        runCatching { connection?.close() }
        connection = null
        activeCard = null
        _state.value = _state.value.copy(
            connectedReader = null,
            atr = null,
            detectedType = null,
            snapshot = null,
            isBusy = false,
        )
        if (wasConnected) {
            logger.info("Reader disconnected.", "msg.reader_disconnected")
        }
    }

    suspend fun readCard(overrideType: CardType? = null): CardSnapshot = opMutex.withLock {
        val conn = connection ?: throw CardException.TransportError("No active connection.", "error.no_active_connection")
        withBusy {
            val detected = overrideType ?: AtrDetector.detect(conn.atr)
            val type = if (detected == CardType.UNKNOWN) {
                logger.warn("ATR unknown (${conn.atr.toHexString()}); falling back to SLE4442.", "msg.fallback_4442")
                CardType.SLE4442
            } else {
                detected
            }
            val card = CardFactory.create(type, conn, logger)
            activeCard = card
            card.readAll()
            val snap = card.snapshot()
            _state.value = _state.value.copy(detectedType = type, snapshot = snap)
            logger.info("Card read successfully.", "msg.card_ok")
            snap
        }
    }

    suspend fun reloadProtectionMap(): ProtectionMap = opMutex.withLock {
        val card = activeCard ?: throw CardException.TransportError("No card loaded.", "error.no_card_loaded")
        withBusy {
            val pm = card.readProtectionMap()
            refreshSnapshot()
            pm
        }
    }

    suspend fun readRange(addr: Int, length: Int): ByteArray = opMutex.withLock {
        val card = activeCard ?: throw CardException.TransportError("No card loaded.", "error.no_card_loaded")
        withBusy {
            val data = card.readRange(addr, length)
            logger.info("Read range [$addr:$length] (${data.size} bytes)", "log.read_chunk")
            data
        }
    }

    suspend fun authenticate(psc: ByteArray): SecurityMemory = opMutex.withLock {
        val card = activeCard ?: throw CardException.TransportError("No card loaded.", "error.no_card_loaded")
        withBusy {
            try {
                val sm = card.authenticate(psc)
                refreshSnapshot()
                sm
            } catch (t: Throwable) {
                refreshSnapshot()
                throw t
            }
        }
    }

    suspend fun recoverPscSafe(): SecurityMemory = opMutex.withLock {
        val card = activeCard ?: throw CardException.TransportError("No card loaded.", "error.no_card_loaded")
        withBusy { card.recoverPscSafe() }
    }

    suspend fun writeBytes(addr: Int, data: ByteArray) = opMutex.withLock {
        val card = activeCard ?: throw CardException.TransportError("No card loaded.", "error.no_card_loaded")
        withBusy {
            try {
                card.writeBytes(addr, data)
            } finally {
                refreshSnapshot()
            }
        }
    }

    suspend fun writePage(page: Page16) = opMutex.withLock {
        val card = activeCard ?: throw CardException.TransportError("No card loaded.", "error.no_card_loaded")
        withBusy {
            try {
                card.writePage(page)
            } finally {
                refreshSnapshot()
            }
        }
    }

    suspend fun writeChanges(newMemory: ByteArray): List<IntRange> = opMutex.withLock {
        val card = activeCard ?: throw CardException.TransportError("No card loaded.", "error.no_card_loaded")
        withBusy {
            try {
                card.writeChanges(newMemory)
            } finally {
                refreshSnapshot()
            }
        }
    }

    suspend fun protectBytes(indices: List<Int>, confirmed: Boolean) = opMutex.withLock {
        val card = activeCard ?: throw CardException.TransportError("No card loaded.", "error.no_card_loaded")
        withBusy {
            try {
                card.protectBytes(indices, confirmed)
            } finally {
                refreshSnapshot()
            }
        }
    }

    suspend fun changePsc(newPsc: ByteArray) = opMutex.withLock {
        val card = activeCard ?: throw CardException.TransportError("No card loaded.", "error.no_card_loaded")
        withBusy {
            try {
                card.changePsc(newPsc)
            } finally {
                refreshSnapshot()
            }
        }
    }

    fun loadBinViewer(bytes: ByteArray, explicitType: CardType? = null): CardSnapshot {
        val snap = BinCodec.importBin(bytes, explicitType)
        activeCard = null
        _state.value = _state.value.copy(
            detectedType = snap.cardType,
            snapshot = snap,
        )
        logger.info("BIN imported (${bytes.size} bytes)", "msg.import_ok")
        return snap
    }

    fun loadTagDumpViewer(fileName: String, bytes: ByteArray, explicitType: CardType? = null): CardSnapshot {
        val snap = TagDumpCodec.import(fileName, bytes, explicitType)
        activeCard = null
        _state.value = _state.value.copy(
            detectedType = snap.cardType,
            snapshot = snap,
        )
        logger.info("Imported $fileName (${snap.mainMemory.size} bytes)", "msg.import_ok")
        return snap
    }

    fun exportCurrentBin(): ByteArray = exportTagDump(TagDumpFormat.BIN)

    fun exportTagDump(format: TagDumpFormat): ByteArray {
        val snap = _state.value.snapshot
            ?: throw CardException.TransportError("No memory loaded to export.", "error.no_memory_export")
        return TagDumpCodec.export(snap, format)
    }

    private fun refreshSnapshot() {
        val card = activeCard ?: return
        _state.value = _state.value.copy(snapshot = card.snapshot())
    }

    private inline fun <T> withBusy(block: () -> T): T {
        _state.value = _state.value.copy(isBusy = true)
        return try {
            block()
        } finally {
            _state.value = _state.value.copy(isBusy = false)
        }
    }
}
