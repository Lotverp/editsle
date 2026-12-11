package com.slereader.reader.desktop

import com.slereader.core.controller.SleSessionManager
import com.slereader.core.logging.InMemoryCardLogger
import com.slereader.core.model.CardException
import com.slereader.core.model.CardType
import com.slereader.core.protocol.AcsApduCodec
import com.slereader.core.reader.MockSle4442CardState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import java.nio.ByteBuffer
import javax.smartcardio.ATR
import javax.smartcardio.Card
import javax.smartcardio.CardChannel
import javax.smartcardio.CardException as JavaxCardException
import javax.smartcardio.CardTerminal
import javax.smartcardio.CommandAPDU
import javax.smartcardio.ResponseAPDU
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmartCardIoReaderTest {

    private class FakeCardChannel(
        private val card: Card,
        private val mock4442: MockSle4442CardState,
    ) : CardChannel() {
        override fun getCard(): Card = card
        override fun getChannelNumber(): Int = 0

        override fun transmit(command: CommandAPDU): ResponseAPDU {
            val resp = mock4442.handleApdu(command.bytes)
            val raw = resp.data + byteArrayOf(resp.sw1.toByte(), resp.sw2.toByte())
            return ResponseAPDU(raw)
        }

        override fun transmit(command: ByteBuffer, response: ByteBuffer): Int =
            throw UnsupportedOperationException()

        override fun close() {}
    }

    private class FakeCard(mock4442: MockSle4442CardState) : Card() {
        private val atrObj = ATR(mock4442.atr)
        private val channel = FakeCardChannel(this, mock4442)
        var disconnected = false
            private set

        override fun getATR(): ATR = atrObj
        override fun getProtocol(): String = "T=0"
        override fun getBasicChannel(): CardChannel = channel
        override fun openLogicalChannel(): CardChannel = throw UnsupportedOperationException()
        override fun beginExclusive() {}
        override fun endExclusive() {}
        override fun transmitControlCommand(controlCode: Int, command: ByteArray): ByteArray =
            throw UnsupportedOperationException()

        override fun disconnect(reset: Boolean) {
            disconnected = true
        }
    }

    private class FakeCardTerminal(
        private val terminalName: String,
        private val cardPresent: Boolean,
        private val cardFactory: () -> Card,
    ) : CardTerminal() {
        override fun getName(): String = terminalName
        override fun isCardPresent(): Boolean = cardPresent
        override fun waitForCardPresent(timeout: Long): Boolean = cardPresent
        override fun waitForCardAbsent(timeout: Long): Boolean = !cardPresent
        override fun connect(protocol: String): Card {
            if (!cardPresent) throw JavaxCardException("No card")
            return cardFactory()
        }
    }

    @Test
    fun all_acs_apdus_are_valid_command_apdus() {
        val apdus = listOf(
            AcsApduCodec.selectCardType(0x06),
            AcsApduCodec.selectCardType(0x05),
            AcsApduCodec.readBinary(0, 240),
            AcsApduCodec.readBinary(0x0380, 128),
            AcsApduCodec.readSecurityMemory4442(),
            AcsApduCodec.readPresentationErrorCounter4428(),
            AcsApduCodec.readProtection4442(),
            AcsApduCodec.readProtection4428Page(0),
            AcsApduCodec.verifyPsc(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())),
            AcsApduCodec.verifyPsc(byteArrayOf(0xFF.toByte(), 0xFF.toByte())),
            AcsApduCodec.writeBinary(32, byteArrayOf(0x41, 0x42)),
            AcsApduCodec.protectByte4442(5, 0xFF.toByte()),
            AcsApduCodec.protectRange4428(100, byteArrayOf(0x01, 0x02)),
            AcsApduCodec.changePsc4442(byteArrayOf(0x11, 0x22, 0x33)),
            AcsApduCodec.changePsc4428(byteArrayOf(0x11, 0x22)),
        )
        for (raw in apdus) {
            val cmd = CommandAPDU(raw)
            assertContentEquals(raw, cmd.bytes)
        }
    }

    @Test
    fun lists_readers_prefers_acs_and_runs_session_without_real_hardware() = runTest {
        val mock4442 = MockSle4442CardState()
        val fakeCard = FakeCard(mock4442)
        val provider = DesktopTerminalProvider {
            listOf(
                FakeCardTerminal("Generic CCID Reader", cardPresent = false) { fakeCard },
                FakeCardTerminal("ACS ACR39U ICC Reader 00 00", cardPresent = true) { fakeCard },
            )
        }

        val reader = SmartCardIoReader(provider, Dispatchers.Unconfined)
        val session = SleSessionManager(reader, InMemoryCardLogger { 1000L })

        val readers = session.refreshReaders()
        assertEquals(2, readers.size)

        session.connect()
        assertEquals("ACS ACR39U ICC Reader 00 00", session.state.value.connectedReader?.name)

        val snap = session.readCard()
        assertEquals(CardType.SLE4442, snap.cardType)
        assertFalse(snap.isAuthenticated)

        // Verify 00 00 00 fails properly over SmartCardIoConnection too
        assertFailsWith<CardException.AuthenticationFailed> {
            session.authenticate(byteArrayOf(0x00, 0x00, 0x00))
        }
        assertFalse(session.state.value.isAuthenticated)
        assertEquals(2, session.state.value.snapshot?.securityMemory?.attemptsRemaining)

        // Valid PSC succeeds
        session.authenticate(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        assertTrue(session.state.value.isAuthenticated)

        session.disconnect()
        assertTrue(fakeCard.disconnected)
    }

    @Test
    fun connect_without_card_maps_to_transport_error() = runTest {
        val provider = DesktopTerminalProvider {
            listOf(FakeCardTerminal("ACS ACR39U", cardPresent = false) { error("No card") })
        }
        val reader = SmartCardIoReader(provider, Dispatchers.Unconfined)
        val device = reader.listReaders().single()

        val ex = assertFailsWith<CardException.TransportError> {
            reader.connect(device)
        }
        assertEquals("msg.no_card_inserted", ex.messageKey)
    }

    @Test
    fun list_readers_handles_pcsc_exception_gracefully() = runTest {
        val diagnostics = mutableListOf<String>()
        val provider = DesktopTerminalProvider {
            throw JavaxCardException("SCARD_E_NO_SERVICE")
        }
        val reader = SmartCardIoReader(provider, Dispatchers.Unconfined) { diagnostics += it }

        val readers = reader.listReaders()
        assertTrue(readers.isEmpty())
        assertEquals(1, diagnostics.size)
    }

    @Test
    fun connect_matches_duplicate_named_terminals_by_indexed_id() = runTest {
        val card1 = FakeCard(MockSle4442CardState())
        val card2 = FakeCard(MockSle4442CardState())
        val provider = DesktopTerminalProvider {
            listOf(
                FakeCardTerminal("ACS ACR39U", cardPresent = false) { card1 },
                FakeCardTerminal("ACS ACR39U", cardPresent = true) { card2 },
            )
        }
        val reader = SmartCardIoReader(provider, Dispatchers.Unconfined)
        val devices = reader.listReaders()
        assertEquals(2, devices.size)

        val conn = reader.connect(devices[1])
        assertContentEquals(MockSle4442CardState().atr, conn.atr)
        conn.close()
        assertTrue(card2.disconnected)
        assertFalse(card1.disconnected)
    }

    @Test
    fun acr38_recovers_via_direct_set_card_type_ioctl_and_reconnects_t0() = runTest {
        val mock4442 = MockSle4442CardState()
        val realCard = FakeCard(mock4442)
        var cardTypeConfigured = false
        val receivedControlCodes = mutableListOf<Int>()
        val receivedPayloads = mutableListOf<ByteArray>()

        val directCard = object : Card() {
            override fun getATR(): ATR = ATR(ByteArray(0))
            override fun getProtocol(): String = "DIRECT"
            override fun getBasicChannel(): CardChannel = throw UnsupportedOperationException()
            override fun openLogicalChannel(): CardChannel = throw UnsupportedOperationException()
            override fun beginExclusive() {}
            override fun endExclusive() {}
            override fun transmitControlCommand(controlCode: Int, command: ByteArray): ByteArray {
                receivedControlCodes += controlCode
                receivedPayloads += command.copyOf()
                if (command.isNotEmpty() && command[0] == 0x06.toByte()) {
                    cardTypeConfigured = true
                }
                return ByteArray(0)
            }
            override fun disconnect(reset: Boolean) {}
        }

        val acr38Terminal = object : CardTerminal() {
            override fun getName(): String = "ACS ACR38U 0"
            override fun isCardPresent(): Boolean = true
            override fun waitForCardPresent(timeout: Long): Boolean = true
            override fun waitForCardAbsent(timeout: Long): Boolean = false
            override fun connect(protocol: String): Card {
                if (protocol == "DIRECT") return directCard
                if (!cardTypeConfigured) {
                    throw JavaxCardException("connect() failed", RuntimeException("SCARD_W_UNRESPONSIVE_CARD"))
                }
                return realCard
            }
        }

        val diagnostics = mutableListOf<String>()
        val reader = SmartCardIoReader(DesktopTerminalProvider { listOf(acr38Terminal) }, Dispatchers.Unconfined) {
            diagnostics += it
        }
        val device = reader.listReaders().single()
        val conn = reader.connect(device)

        assertTrue(cardTypeConfigured)
        assertEquals(listOf(SmartCardIoReader.scardCtlCode(2060)), receivedControlCodes)
        assertContentEquals(byteArrayOf(0x06, 0x00, 0x00, 0x00), receivedPayloads.single())
        assertContentEquals(mock4442.atr, conn.atr)
        assertTrue(diagnostics.any { "IOCTL_SMARTCARD_SET_CARD_TYPE" in it })
        conn.close()
    }

    @Test
    fun never_returns_raw_direct_card_when_standard_protocols_always_fail() = runTest {
        var directResetCalled = false
        val directCard = object : Card() {
            override fun getATR(): ATR = ATR(ByteArray(0))
            override fun getProtocol(): String = "DIRECT"
            override fun getBasicChannel(): CardChannel = throw UnsupportedOperationException()
            override fun openLogicalChannel(): CardChannel = throw UnsupportedOperationException()
            override fun beginExclusive() {}
            override fun endExclusive() {}
            override fun transmitControlCommand(controlCode: Int, command: ByteArray): ByteArray {
                throw JavaxCardException("Unsupported IOCTL")
            }
            override fun disconnect(reset: Boolean) {
                if (reset) directResetCalled = true
            }
        }

        val brokenTerminal = object : CardTerminal() {
            override fun getName(): String = "ACS ACR38U 0"
            override fun isCardPresent(): Boolean = true
            override fun waitForCardPresent(timeout: Long): Boolean = true
            override fun waitForCardAbsent(timeout: Long): Boolean = false
            override fun connect(protocol: String): Card {
                if (protocol == "DIRECT") return directCard
                throw JavaxCardException("connect() failed", RuntimeException("SCARD_W_UNRESPONSIVE_CARD"))
            }
        }

        val reader = SmartCardIoReader(DesktopTerminalProvider { listOf(brokenTerminal) }, Dispatchers.Unconfined)
        val device = reader.listReaders().single()

        val ex = assertFailsWith<CardException.TransportError> {
            reader.connect(device)
        }
        assertEquals("msg.error_connect", ex.messageKey)
        assertTrue(ex.message.contains("SCARD_W_UNRESPONSIVE_CARD"))
        assertTrue(directResetCalled)
    }
}
