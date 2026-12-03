package com.slereader.core

import com.slereader.core.controller.SleSessionManager
import com.slereader.core.logging.InMemoryCardLogger
import com.slereader.core.model.CardType
import com.slereader.core.model.Page16
import com.slereader.core.protocol.AtrDetector
import com.slereader.core.protocol.ChipDataDecoder
import com.slereader.core.protocol.ProtectionCodec
import com.slereader.core.reader.MockCardBackend
import com.slereader.core.reader.MockCardReader
import com.slereader.core.reader.MockSle4442CardState
import com.slereader.core.reader.ReaderDevice
import com.slereader.core.storage.BinCodec
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProtocolAndModelTest {

    @Test
    fun atr_detector_identifies_all_known_patterns() {
        assertEquals(CardType.SLE4442, AtrDetector.detect(byteArrayOf(0x3B, 0x04, 0xA2.toByte(), 0x13)))
        assertEquals(CardType.SLE4428, AtrDetector.detect(byteArrayOf(0x3B, 0x04, 0x92.toByte(), 0x23)))
        assertEquals(CardType.SLE4442, AtrDetector.detect(byteArrayOf(0xA2.toByte(), 0x13, 0x10, 0x91.toByte())))
        assertEquals(CardType.SLE4428, AtrDetector.detect(byteArrayOf(0x92.toByte(), 0x23, 0x10, 0x91.toByte())))
        assertEquals(
            CardType.SLE5542,
            AtrDetector.detect(byteArrayOf(0x3B, 0x05, 0x00, 0x00, 0xA2.toByte(), 0x13, 0x10, 0x91.toByte(), 0x00)),
        )
        assertEquals(
            CardType.SLE5528,
            AtrDetector.detect(byteArrayOf(0x3B, 0x05, 0x00, 0x00, 0x28, 0x13, 0x10, 0x91.toByte(), 0x00)),
        )
        assertEquals(CardType.UNKNOWN, AtrDetector.detect(byteArrayOf(0x3B, 0x00)))
    }

    @Test
    fun page16_formats_hex_ascii_and_deserializes() {
        val line = "48 65 6C 6C 6F 20 53 4C 45 21 00 01 02 7F FF 2A"
        val page = Page16.deserialize(16, line)
        assertEquals(16, page.addrFrom)
        assertEquals(31, page.addrTo)
        assertEquals(line, page.toHex())
        assertEquals("Hello SLE!.....*", page.toAscii())

        val edited = page.withByte(10, 0x41)
        assertTrue(edited.dirty)
        assertEquals(0x41.toByte(), edited.byteAt(10))
    }

    @Test
    fun chip_data_decoder_matches_iso7816_10_layout() {
        val mem = ByteArray(256) { 0xFF.toByte() }
        // B0: A2 -> proto=A (2-wire), struct=2 (general)
        mem[0] = 0xA2.toByte()
        // B1: 0b0_0010_011 = 0x13 -> read_mode=0, data_units=2 (256), unit_len=3 (8 bits)
        mem[1] = 0x13
        mem[2] = 0x10
        mem[3] = 0x91.toByte() // dir_ref = 0x91 & 0x7F = 0x11

        val info = ChipDataDecoder.decode(null, CardType.SLE4442, mem)
        val byPos = info.headerItems.associateBy { it.pos }
        assertEquals("A", byPos["B0-H1"]?.value)
        assertEquals("desc.protocol_2wire", byPos["B0-H1"]?.descKey)
        assertEquals("02", byPos["B0-H2"]?.value)
        assertEquals("0", byPos["B1-R"]?.value)
        assertEquals("02", byPos["B1-N"]?.value)
        assertEquals("desc.256", byPos["B1-N"]?.descKey)
        assertEquals("03", byPos["B1-L"]?.value)
        assertEquals("8", byPos["B1-L"]?.extraSuffix)
        assertEquals("11", byPos["B3"]?.value)
    }

    @Test
    fun protection_codec_decodes_bits_and_groups_chunks() {
        // 0xFE = 1111_1110 -> bit 0 is protected (0), bits 1..7 free (1)
        val pm = ProtectionCodec.decode(byteArrayOf(0xFE.toByte(), 0xFF.toByte()))
        assertTrue(pm.isProtected(0))
        assertFalse(pm.isProtected(1))
        assertFalse(pm.isProtected(8))

        val ranges = ProtectionCodec.groupContiguousRanges((0..34).toList(), maxChunkSize = 16)
        assertEquals(listOf(0..15, 16..31, 32..34), ranges)
    }

    @Test
    fun bin_codec_imports_and_exports_without_hardware() {
        val raw = ByteArray(256) { (it and 0xFF).toByte() }
        val snap = BinCodec.importBin(raw)
        assertEquals(CardType.SLE4442, snap.cardType)
        assertEquals(16, snap.pages.size)
        assertFalse(snap.isAuthenticated)
        assertContentEquals(raw, BinCodec.exportBin(snap))
    }

    @Test
    fun session_manager_prefers_acs_reader_and_never_uses_0x7F_auth_shortcut() = runTest {
        // Deliberately craft a card whose EC happens to be 0x7F (would trigger old load_card bug if 4428)
        val generic = ReaderDevice("r1", "Generic CCID Reader")
        val acs = ReaderDevice("r2", "ACS ACR39U 00 00")
        val mock4442 = MockSle4442CardState()
        val reader = MockCardReader(
            readers = listOf(generic, acs),
            handlerByReaderId = mapOf(acs.id to MockCardBackend.Sle4442(mock4442)),
        )
        val session = SleSessionManager(reader, InMemoryCardLogger { 1000L })

        val readers = session.refreshReaders()
        assertEquals(2, readers.size)
        session.connect() // Should auto-pick ACS ACR39U
        assertEquals(acs, session.state.value.connectedReader)

        val snap = session.readCard()
        assertEquals(CardType.SLE4442, snap.cardType)
        assertFalse(snap.isAuthenticated)

        session.authenticate(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        assertTrue(session.state.value.isAuthenticated)

        session.disconnect()
        assertFalse(session.state.value.isConnected)
        assertFalse(session.state.value.isAuthenticated)
    }

    @Test
    fun in_memory_logger_caps_entries_at_max_limit() {
        val logger = InMemoryCardLogger { 1000L }
        repeat(InMemoryCardLogger.MAX_ENTRIES + 50) { idx ->
            logger.info("entry-$idx")
        }
        val entries = logger.entries.value
        assertEquals(InMemoryCardLogger.MAX_ENTRIES, entries.size)
        assertEquals("entry-50", entries.first().message)
        assertEquals("entry-${InMemoryCardLogger.MAX_ENTRIES + 49}", entries.last().message)
    }
}
