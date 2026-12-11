package com.slereader.core.storage

import com.slereader.core.model.CardException
import com.slereader.core.model.CardSnapshot
import com.slereader.core.model.CardType
import com.slereader.core.model.ChipData
import com.slereader.core.protocol.parseHexBytes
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
        ignoreUnknownKeys = true
    }

    fun detectFormat(fileName: String, bytes: ByteArray): TagDumpFormat {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "hex" -> TagDumpFormat.HEX
            "json" -> TagDumpFormat.JSON
            "txt" -> TagDumpFormat.TXT
            "bin" -> TagDumpFormat.BIN
            else -> {
                val preview = bytes.decodeToString().trimStart()
                when {
                    preview.startsWith("{") -> TagDumpFormat.JSON
                    preview.startsWith(":") -> TagDumpFormat.HEX
                    else -> TagDumpFormat.BIN
                }
            }
        }
    }

    fun import(
        fileName: String,
        bytes: ByteArray,
        explicitType: CardType? = null,
    ): CardSnapshot {
        val format = detectFormat(fileName, bytes)
        return when (format) {
            TagDumpFormat.BIN -> BinCodec.importBin(bytes, explicitType)
            TagDumpFormat.HEX -> {
                val raw = importIntelHex(bytes.decodeToString())
                BinCodec.importBin(raw, explicitType)
            }
            TagDumpFormat.JSON -> {
                val (raw, jsonType) = importJson(bytes.decodeToString())
                BinCodec.importBin(raw, explicitType ?: jsonType)
            }
            TagDumpFormat.TXT -> {
                val raw = importTextHex(bytes.decodeToString())
                BinCodec.importBin(raw, explicitType)
            }
        }
    }

    fun importIntelHex(text: String): ByteArray {
        val memory = mutableMapOf<Int, Byte>()
        var extendedSegment = 0
        var maxAddr = -1
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (!line.startsWith(":")) continue
            val payload = line.substring(1).parseHexBytes()
            if (payload.size < 5) throw CardException.TransportError("Invalid Intel HEX record: $line")
            val count = payload[0].toInt() and 0xFF
            val addr = ((payload[1].toInt() and 0xFF) shl 8) or (payload[2].toInt() and 0xFF)
            val type = payload[3].toInt() and 0xFF
            if (payload.size != count + 5) throw CardException.TransportError("Invalid Intel HEX length: $line")
            val sum = payload.sumOf { it.toInt() and 0xFF } and 0xFF
            if (sum != 0) throw CardException.TransportError("Intel HEX checksum mismatch: $line")

            when (type) {
                0x00 -> {
                    for (i in 0 until count) {
                        val abs = extendedSegment + addr + i
                        memory[abs] = payload[4 + i]
                        if (abs > maxAddr) maxAddr = abs
                    }
                }
                0x01 -> break
                0x02 -> if (count == 2) {
                    extendedSegment = (((payload[4].toInt() and 0xFF) shl 8) or (payload[5].toInt() and 0xFF)) shl 4
                }
                0x04 -> if (count == 2) {
                    extendedSegment = (((payload[4].toInt() and 0xFF) shl 8) or (payload[5].toInt() and 0xFF)) shl 16
                }
            }
        }
        if (maxAddr < 0) throw CardException.TransportError("Empty Intel HEX file")
        val targetSize = if (maxAddr + 1 <= 256) 256 else 1024
        val out = ByteArray(targetSize) { 0xFF.toByte() }
        for ((addr, b) in memory) {
            if (addr in out.indices) out[addr] = b
        }
        return out
    }

    fun importJson(text: String): Pair<ByteArray, CardType?> {
        val doc = try {
            prettyJson.decodeFromString<TagDumpJsonDocument>(text)
        } catch (t: Throwable) {
            throw CardException.TransportError("Invalid JSON dump: ${t.message}", cause = t)
        }
        val raw = doc.mainMemoryHex.parseHexBytes()
        val parsedType = CardType.entries.firstOrNull { it.displayName.equals(doc.cardType, ignoreCase = true) }
        return raw to parsedType
    }

    fun importTextHex(text: String): ByteArray {
        val bytes = mutableListOf<Byte>()
        val hexLineRegex = Regex("""^[0-9A-Fa-f]{4}:\s+([0-9A-Fa-f\s]+?)(?:\s+\|.*)?$""")
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            val match = hexLineRegex.matchEntire(line)
            if (match != null) {
                bytes.addAll(match.groupValues[1].parseHexBytes().toList())
            }
        }
        if (bytes.isEmpty()) {
            // Fallback: try parsing plain hex dump
            val fallback = runCatching { text.parseHexBytes() }.getOrNull()
            if (fallback != null && (fallback.size == 256 || fallback.size == 1024)) {
                return fallback
            }
            throw CardException.TransportError("No valid hex memory found in TXT file")
        }
        return bytes.toByteArray()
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
