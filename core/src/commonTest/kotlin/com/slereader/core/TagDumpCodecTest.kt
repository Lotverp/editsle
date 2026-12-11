package com.slereader.core

import com.slereader.core.model.CardSnapshot
import com.slereader.core.model.CardType
import com.slereader.core.model.Page16
import com.slereader.core.model.ProtectionMap
import com.slereader.core.model.SecurityMemory
import com.slereader.core.protocol.ChipDataDecoder
import com.slereader.core.storage.BinCodec
import com.slereader.core.storage.TagDiffCodec
import com.slereader.core.storage.TagDumpCodec
import com.slereader.core.storage.TagDumpFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TagDumpCodecTest {

    private fun sampleSnapshot(): CardSnapshot {
        val mem = ByteArray(256) { idx ->
            when (idx) {
                0 -> 0xA2.toByte()
                1 -> 0x13
                2 -> 0x10
                3 -> 0x91.toByte()
                in 32..36 -> "HELLO".encodeToByteArray()[idx - 32]
                else -> 0xFF.toByte()
            }
        }
        val atr = byteArrayOf(0x3B, 0x04, 0xA2.toByte(), 0x13, 0x10, 0x91.toByte())
        val pm = ProtectionMap(
            raw = byteArrayOf(0xF0.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()),
            bits = List(32) { it < 4 },
        )
        val sm = SecurityMemory.fromSle4442(
            byteArrayOf(0x07, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()),
            authenticated = true,
        )
        return CardSnapshot(
            cardType = CardType.SLE4442,
            atr = atr,
            mainMemory = mem,
            pages = Page16.fromMemory(mem),
            protectionMap = pm,
            securityMemory = sm,
            isAuthenticated = true,
            chipInfo = ChipDataDecoder.decode(atr, CardType.SLE4442, mem, sm),
        )
    }

    @Test
    fun exports_bin_intel_hex_json_and_text_report() {
        val snap = sampleSnapshot()

        // 1. BIN
        val bin = TagDumpCodec.export(snap, TagDumpFormat.BIN)
        assertContentEquals(snap.mainMemory, bin)
        assertEquals("sle4442_dump.bin", TagDumpCodec.defaultFileName(snap, TagDumpFormat.BIN))

        // 2. Intel HEX: 16 data records (256 / 16) + 1 EOF record, valid checksums
        val hexText = TagDumpCodec.export(snap, TagDumpFormat.HEX).decodeToString()
        val lines = hexText.trim().lines()
        assertEquals(17, lines.size)
        assertEquals(":00000001FF", lines.last())
        for (line in lines) {
            assertTrue(line.startsWith(":"))
            val bytes = line.drop(1).chunked(2).map { it.toInt(16) }
            val sumMod256 = bytes.sum() and 0xFF
            assertEquals(0, sumMod256, "Invalid Intel HEX checksum in $line")
        }

        // 3. JSON
        val jsonText = TagDumpCodec.export(snap, TagDumpFormat.JSON).decodeToString()
        val jsonObj = Json.parseToJsonElement(jsonText).jsonObject
        assertEquals("SLE4442", jsonObj["cardType"]?.jsonPrimitive?.content)
        assertEquals("256", jsonObj["memorySizeBytes"]?.jsonPrimitive?.content)
        assertEquals("3B 04 A2 13 10 91", jsonObj["atrHex"]?.jsonPrimitive?.content)
        assertTrue(jsonText.contains("FF FF FF"))

        // 4. Text report
        val report = TagDumpCodec.export(snap, TagDumpFormat.TXT).decodeToString()
        assertTrue(report.contains("Card Type      : SLE4442"))
        assertTrue(report.contains("0020: 48 45 4C 4C 4F"))
        assertTrue(report.contains("| HELLO"))
    }

    @Test
    fun text_report_formats_sle4428_protected_addresses_above_0xFF_without_truncation() {
        val mem = ByteArray(1024) { 0xFF.toByte() }
        val rawPm = ByteArray(128) { 0xFF.toByte() }
        // Protect address 0x0105 (261) and 0x03FC (1020)
        val bits = MutableList(1024) { false }
        bits[0x0105] = true
        bits[0x03FC] = true
        val pm = ProtectionMap(raw = rawPm, bits = bits)
        val snap = CardSnapshot(
            cardType = CardType.SLE4428,
            atr = byteArrayOf(0x3B, 0x04, 0x92.toByte(), 0x23, 0x10, 0x91.toByte()),
            mainMemory = mem,
            pages = Page16.fromMemory(mem),
            protectionMap = pm,
            securityMemory = null,
            isAuthenticated = false,
            chipInfo = ChipDataDecoder.decode(null, CardType.SLE4428, mem),
        )
        val report = TagDumpCodec.exportTextReport(snap)
        assertTrue(report.contains("0x0105"), "Expected 0x0105 in report:\n$report")
        assertTrue(report.contains("0x03FC"), "Expected 0x03FC in report:\n$report")
    }

    @Test
    fun imports_bin_hex_json_and_txt_round_trips() {
        val mem = ByteArray(256) { 0xFF.toByte() }.apply {
            this[0] = 0xA2.toByte()
            this[1] = 0x13
            this[2] = 0x10
            this[3] = 0x91.toByte()
            this[0x20] = 0x48
            this[0x21] = 0x49
        }
        val snap = CardSnapshot(
            cardType = CardType.SLE4442,
            atr = null,
            mainMemory = mem,
            pages = Page16.fromMemory(mem),
            protectionMap = null,
            securityMemory = null,
            isAuthenticated = false,
            chipInfo = ChipDataDecoder.decode(null, CardType.SLE4442, mem),
        )

        for (format in TagDumpFormat.entries) {
            val exported = TagDumpCodec.export(snap, format)
            val reimported = TagDumpCodec.import("dump.${format.extension}", exported)
            assertEquals(CardType.SLE4442, reimported.cardType, "Format $format")
            assertContentEquals(mem, reimported.mainMemory, "Format $format")
        }
    }

    @Test
    fun computes_byte_diff_between_two_snapshots() {
        val memA = ByteArray(256) { 0xFF.toByte() }
        val memB = ByteArray(256) { 0xFF.toByte() }.apply {
            this[0x20] = 0x41
            this[0x25] = 0x42
        }
        val snapA = BinCodec.importBin(memA, CardType.SLE4442)
        val snapB = BinCodec.importBin(memB, CardType.SLE4442)

        val diff = TagDiffCodec.compute("a.bin", snapA, "b.bin", snapB)
        assertEquals(2, diff.changedCount)
        assertEquals(254, diff.identicalCount)
        assertEquals(setOf(0x20, 0x25), diff.changedIndices)
        val changedRows = diff.rows.filter { it.hasChanges }
        assertEquals(1, changedRows.size)
        assertEquals(0x20, changedRows.first().offset)
        assertEquals(setOf(0, 5), changedRows.first().changedCols)
    }
}
