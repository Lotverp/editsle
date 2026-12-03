package com.slereader.core.storage

import com.slereader.core.model.CardSnapshot
import com.slereader.core.model.ChipData
import com.slereader.core.protocol.toHexByte
import com.slereader.core.protocol.toHexString
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class TagDumpFormat(
    val extension: String,
    val label: String,
) {
    BIN("bin", "Binary (.bin)"),
    HEX("hex", "Intel HEX (.hex)"),
    JSON("json", "Full Tag JSON (.json)"),
    TXT("txt", "Text Report + Hex/ASCII (.txt)"),
}

@Serializable
private data class TagDumpJsonPage(
    val offset: String,
    val hex: String,
    val ascii: String,
)

@Serializable
private data class TagDumpJsonSecurity(
    val rawHex: String,
    val rawErrorCounterHex: String,
    val attemptsRemaining: Int,
    val isLocked: Boolean,
    val isAuthenticated: Boolean,
    val pscHex: String?,
)

@Serializable
private data class TagDumpJsonChipField(
    val pos: String,
    val key: String,
    val value: String,
    val descKey: String,
)

@Serializable
private data class TagDumpJsonDocument(
    val cardType: String,
    val atrHex: String?,
    val memorySizeBytes: Int,
    val mainMemoryHex: String,
    val pages: List<TagDumpJsonPage>,
    val protectionMemoryHex: String?,
    val protectedAddresses: List<Int>?,
    val securityMemory: TagDumpJsonSecurity?,
    val chipHeader: List<TagDumpJsonChipField>,
    val chipManufacturer: List<TagDumpJsonChipField>,
    val chipIc: List<TagDumpJsonChipField>,
    val chipDir: List<TagDumpJsonChipField>,
)

/**
 * Multi-format tag dump exporter supporting raw `.bin`, Intel `.hex`, structured `.json`,
 * and human-readable `.txt` reports across all Kotlin Multiplatform targets.
 */
object TagDumpCodec {

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    fun defaultFileName(snapshot: CardSnapshot, format: TagDumpFormat): String {
        val base = snapshot.cardType.displayName.lowercase()
        return "${base}_dump.${format.extension}"
    }

    fun export(snapshot: CardSnapshot, format: TagDumpFormat): ByteArray = when (format) {
        TagDumpFormat.BIN -> BinCodec.exportBin(snapshot)
        TagDumpFormat.HEX -> exportIntelHex(snapshot.mainMemory).encodeToByteArray()
        TagDumpFormat.JSON -> exportJson(snapshot).encodeToByteArray()
        TagDumpFormat.TXT -> exportTextReport(snapshot).encodeToByteArray()
    }

    fun exportIntelHex(memory: ByteArray, bytesPerRecord: Int = 16): String {
        require(bytesPerRecord in 1..255) { "Record size must be 1..255" }
        require(memory.size <= 0x10000) { "Intel HEX 16-bit addressing supports up to 64 KiB, got ${memory.size}" }
        return buildString {
            var addr = 0
            while (addr < memory.size) {
                val count = minOf(bytesPerRecord, memory.size - addr)
                val addrHi = (addr ushr 8) and 0xFF
                val addrLo = addr and 0xFF
                var sum = count + addrHi + addrLo
                append(':')
                append(count.toHexByte())
                append(addrHi.toHexByte())
                append(addrLo.toHexByte())
                append("00")
                for (i in 0 until count) {
                    val b = memory[addr + i].toInt() and 0xFF
                    sum += b
                    append(b.toHexByte())
                }
                val checksum = (-sum) and 0xFF
                append(checksum.toHexByte())
                append('\n')
                addr += count
            }
            append(":00000001FF\n")
        }
    }

    fun exportJson(snapshot: CardSnapshot): String {
        val memory = snapshot.mainMemory
        val pages = buildMemoryLines(memory).map { line ->
            TagDumpJsonPage(offset = line.offsetHex, hex = line.hex, ascii = line.ascii)
        }
        val pm = snapshot.protectionMap
        val protectedAddrs = pm?.bits?.mapIndexedNotNull { idx, isProt -> if (isProt) idx else null }
        val sm = snapshot.securityMemory
        val secJson = sm?.let {
            TagDumpJsonSecurity(
                rawHex = it.rawBytes.toHexString(" "),
                rawErrorCounterHex = "0x${it.rawErrorCounter.toInt().toHexByte()}",
                attemptsRemaining = it.attemptsRemaining,
                isLocked = it.isLocked,
                isAuthenticated = snapshot.isAuthenticated,
                pscHex = if (it.isPscVisible && it.rawPscBytes.isNotEmpty()) it.rawPscBytes.toHexString(" ") else null,
            )
        }

        val doc = TagDumpJsonDocument(
            cardType = snapshot.cardType.displayName,
            atrHex = snapshot.atr?.toHexString(" "),
            memorySizeBytes = memory.size,
            mainMemoryHex = memory.toHexString(" "),
            pages = pages,
            protectionMemoryHex = pm?.rawBytes?.toHexString(" "),
            protectedAddresses = protectedAddrs,
            securityMemory = secJson,
            chipHeader = snapshot.chipInfo.headerItems.map(::toJsonChipField),
            chipManufacturer = snapshot.chipInfo.manufacturerItems.map(::toJsonChipField),
            chipIc = snapshot.chipInfo.icItems.map(::toJsonChipField),
            chipDir = snapshot.chipInfo.dirItems.map(::toJsonChipField),
        )
        return prettyJson.encodeToString(doc) + "\n"
    }

    fun exportTextReport(snapshot: CardSnapshot): String = buildString {
        appendLine("============================================================")
        appendLine("editsle — Tag Dump Report")
        appendLine("============================================================")
        appendLine("Card Type      : ${snapshot.cardType.displayName}")
        appendLine("ATR            : ${snapshot.atr?.toHexString(" ") ?: "(none / BIN)"}")
        appendLine("Memory Size    : ${snapshot.mainMemory.size} bytes")
        appendLine("Authenticated  : ${snapshot.isAuthenticated}")

        snapshot.securityMemory?.let { sm ->
            appendLine()
            appendLine("--- Security Memory ---")
            appendLine("Raw Bytes      : ${sm.rawBytes.toHexString(" ")}")
            appendLine("Error Counter  : 0x${sm.rawErrorCounter.toInt().toHexByte()} (${sm.attemptsRemaining} attempts left)")
            if (sm.isPscVisible && sm.rawPscBytes.isNotEmpty()) {
                appendLine("PIN / PSC      : ${sm.rawPscBytes.toHexString(" ")}")
            }
        }

        snapshot.protectionMap?.let { pm ->
            val protectedAddrs = pm.bits.mapIndexedNotNull { idx, isProt -> if (isProt) idx else null }
            val addrHexWidth = if (snapshot.mainMemory.size > 256) 4 else 2
            appendLine()
            appendLine("--- Protection Memory ---")
            appendLine("Raw Bytes      : ${pm.rawBytes.toHexString(" ")}")
            appendLine(
                "Protected Addr : ${
                    if (protectedAddrs.isEmpty()) {
                        "(none)"
                    } else {
                        protectedAddrs.joinToString(", ") {
                            "0x${it.toString(16).uppercase().padStart(addrHexWidth, '0')}"
                        }
                    }
                }",
            )
        }

        appendChipSection("Header (ISO/IEC 7816-10)", snapshot.chipInfo.headerItems)
        appendChipSection("Manufacturer", snapshot.chipInfo.manufacturerItems)
        appendChipSection("IC Info", snapshot.chipInfo.icItems)
        appendChipSection("DIR Info", snapshot.chipInfo.dirItems)

        appendLine()
        appendLine("--- Main Memory (HEX + ASCII) ---")
        for (line in buildMemoryLines(snapshot.mainMemory)) {
            appendLine("${line.offsetHex}: ${line.hex.padEnd(47, ' ')}  | ${line.ascii}")
        }
    }

    private fun StringBuilder.appendChipSection(title: String, items: List<ChipData>) {
        if (items.isEmpty()) return
        appendLine()
        appendLine("--- $title ---")
        for (item in items) {
            val extra = listOf(item.descKey, item.extraSuffix).filter { it.isNotBlank() }.joinToString(" ")
            val suffix = if (extra.isNotEmpty()) " ($extra)" else ""
            appendLine("${item.pos.padEnd(8)} ${item.nameKey.padEnd(28)} = ${item.value}$suffix")
        }
    }

    private fun toJsonChipField(item: ChipData): TagDumpJsonChipField = TagDumpJsonChipField(
        pos = item.pos,
        key = item.nameKey,
        value = item.value,
        descKey = item.descKey,
    )

    private data class MemoryLine(
        val offsetHex: String,
        val hex: String,
        val ascii: String,
    )

    private fun buildMemoryLines(memory: ByteArray): List<MemoryLine> {
        val lines = mutableListOf<MemoryLine>()
        var offset = 0
        while (offset < memory.size) {
            val end = minOf(offset + 16, memory.size)
            val slice = memory.copyOfRange(offset, end)
            val offsetHex = ((offset ushr 8) and 0xFF).toHexByte() + (offset and 0xFF).toHexByte()
            val ascii = buildString(slice.size) {
                for (b in slice) {
                    val v = b.toInt() and 0xFF
                    append(if (v in 32..126) v.toChar() else '.')
                }
            }
            lines += MemoryLine(
                offsetHex = offsetHex,
                hex = slice.toHexString(" "),
                ascii = ascii,
            )
            offset += 16
        }
        return lines
    }
}
