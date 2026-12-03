package com.slereader.core.reader

import com.slereader.core.model.CardException
import com.slereader.core.protocol.ApduResponse

class MockCardReader(
    private val readers: List<ReaderDevice> = listOf(ReaderDevice("mock-acr39u", "ACS ACR39U ICC Reader [Mock]")),
    private val handlerByReaderId: Map<String, MockCardBackend> = emptyMap(),
) : CardReader {

    constructor(
        sle4442: MockSle4442CardState,
        readerDevice: ReaderDevice = ReaderDevice("mock-acr39u", "ACS ACR39U ICC Reader [Mock]"),
    ) : this(
        readers = listOf(readerDevice),
        handlerByReaderId = mapOf(readerDevice.id to MockCardBackend.Sle4442(sle4442)),
    )

    constructor(
        sle4428: MockSle4428CardState,
        readerDevice: ReaderDevice = ReaderDevice("mock-acr39u", "ACS ACR39U ICC Reader [Mock]"),
    ) : this(
        readers = listOf(readerDevice),
        handlerByReaderId = mapOf(readerDevice.id to MockCardBackend.Sle4428(sle4428)),
    )

    constructor(
        customAtr: ByteArray,
        customHandler: (ByteArray) -> ApduResponse,
        readerDevice: ReaderDevice = ReaderDevice("mock-acr39u", "ACS ACR39U ICC Reader [Mock]"),
    ) : this(
        readers = listOf(readerDevice),
        handlerByReaderId = mapOf(readerDevice.id to MockCardBackend.Custom(customAtr, customHandler)),
    )

    private val _transmittedApdus = mutableListOf<ByteArray>()
    val transmittedApdus: List<ByteArray> get() = _transmittedApdus

    override suspend fun listReaders(): List<ReaderDevice> = readers

    override suspend fun connect(device: ReaderDevice): CardConnection {
        val backend = handlerByReaderId[device.id]
            ?: throw CardException.TransportError("No mock card inserted in reader '${device.name}'")

        val atr = when (backend) {
            is MockCardBackend.Sle4442 -> {
                backend.state.resetSession()
                backend.state.atr
            }
            is MockCardBackend.Sle4428 -> {
                backend.state.resetSession()
                backend.state.atr
            }
            is MockCardBackend.Custom -> backend.atr
        }

        return object : CardConnection {
            private var closed = false
            override val atr: ByteArray = atr.copyOf()

            override suspend fun transmit(apdu: ByteArray): ApduResponse {
                if (closed) throw CardException.TransportError("Mock connection already closed")
                _transmittedApdus += apdu.copyOf()
                return when (backend) {
                    is MockCardBackend.Sle4442 -> backend.state.handleApdu(apdu)
                    is MockCardBackend.Sle4428 -> backend.state.handleApdu(apdu)
                    is MockCardBackend.Custom -> backend.handler(apdu)
                }
            }

            override suspend fun close() {
                closed = true
                when (backend) {
                    is MockCardBackend.Sle4442 -> backend.state.resetSession()
                    is MockCardBackend.Sle4428 -> backend.state.resetSession()
                    is MockCardBackend.Custom -> {}
                }
            }
        }
    }
}

sealed class MockCardBackend {
    data class Sle4442(val state: MockSle4442CardState) : MockCardBackend()
    data class Sle4428(val state: MockSle4428CardState) : MockCardBackend()
    data class Custom(
        val atr: ByteArray,
        val handler: (ByteArray) -> ApduResponse,
    ) : MockCardBackend() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Custom) return false
            return atr.contentEquals(other.atr) && handler == other.handler
        }

        override fun hashCode(): Int = 31 * atr.contentHashCode() + handler.hashCode()
    }
}
