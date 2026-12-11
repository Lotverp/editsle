package com.slereader.ui.state

import com.slereader.core.protocol.toHexByte

internal data class SearchResult(
    val matches: List<IntRange>,
    val formatError: Boolean = false,
)

internal data class ReplaceOutcome(
    val updatedMemory: ByteArray,
    val writtenCount: Int,
)

enum class DumpApplyScope {
    ALL_WRITABLE,
    DATA_AREA_ONLY,
}

internal data class DumpApplyPlan(
    val sourceFileName: String,
    val scope: DumpApplyScope,
    val previewMemory: ByteArray,
    val writableChangedIndices: List<Int>,
    val skippedChangedIndices: List<Int>,
    val identicalCount: Int,
) {
    val writeCount: Int get() = writableChangedIndices.size
    val skippedCount: Int get() = skippedChangedIndices.size
    val writeRangesSummary: String get() = MemoryEditorEngine.formatAddressRanges(writableChangedIndices.toSet())
    val skippedRangesSummary: String get() = MemoryEditorEngine.formatAddressRanges(skippedChangedIndices.toSet())

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DumpApplyPlan) return false
        return sourceFileName == other.sourceFileName &&
            scope == other.scope &&
            previewMemory.contentEquals(other.previewMemory) &&
            writableChangedIndices == other.writableChangedIndices &&
            skippedChangedIndices == other.skippedChangedIndices &&
            identicalCount == other.identicalCount
    }

    override fun hashCode(): Int {
        var result = sourceFileName.hashCode()
        result = 31 * result + scope.hashCode()
        result = 31 * result + previewMemory.contentHashCode()
        result = 31 * result + writableChangedIndices.hashCode()
        result = 31 * result + skippedChangedIndices.hashCode()
        result = 31 * result + identicalCount
        return result
    }
}

/**
 * Pure memory-buffer helpers for hex parsing, pattern search, bulk replacement,
 * dirty tracking, and human-readable address formatting.
 */
internal object MemoryEditorEngine {

    fun parseFlexibleHexBytes(raw: String): ByteArray? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ByteArray(0)

        val hasSeparators = trimmed.any { it.isWhitespace() || it == '-' || it == ',' }
        if (hasSeparators) {
            val tokens = trimmed.split(Regex("[\\s,-]+")).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return ByteArray(0)
            val result = mutableListOf<Byte>()
            for (token in tokens) {
                val hasPrefix = token.startsWith("0x", ignoreCase = true)
                val digits = if (hasPrefix) token.substring(2) else token
                if (digits.isEmpty() || !digits.all(::isHexDigit)) return null
                val normalized = when {
                    digits.length == 1 && hasPrefix -> "0$digits"
                    digits.length % 2 != 0 -> return null
                    else -> digits
                }
                for (i in 0 until normalized.length step 2) {
                    result += normalized.substring(i, i + 2).toInt(16).toByte()
                }
            }
            return result.toByteArray()
        }

        val hasPrefix = trimmed.startsWith("0x", ignoreCase = true)
        val cleaned = if (hasPrefix) trimmed.substring(2) else trimmed
        if (cleaned.isEmpty()) return ByteArray(0)
        if (!cleaned.all(::isHexDigit)) return null
        val normalized = if (cleaned.length == 1 && hasPrefix) {
            "0$cleaned"
        } else {
            if (cleaned.length % 2 != 0) return null
            cleaned
        }
        return ByteArray(normalized.length / 2) { i ->
            normalized.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun search(
        memory: ByteArray,
        query: String,
        mode: SearchMode,
        caseSensitive: Boolean,
    ): SearchResult {
        if (query.isEmpty()) return SearchResult(emptyList())

        return when (mode) {
            SearchMode.HEX -> {
                if (query.isBlank()) return SearchResult(emptyList())
                val needle = parseFlexibleHexBytes(query)
                    ?: return SearchResult(emptyList(), formatError = true)
                if (needle.isEmpty() || needle.size > memory.size) return SearchResult(emptyList())

                val matches = mutableListOf<IntRange>()
                for (start in 0..(memory.size - needle.size)) {
                    var found = true
                    for (k in needle.indices) {
                        if (memory[start + k] != needle[k]) {
                            found = false
                            break
                        }
                    }
                    if (found) matches += start..(start + needle.size - 1)
                }
                SearchResult(matches)
            }
            SearchMode.ASCII -> {
                val needle = query.encodeToByteArray()
                if (needle.isEmpty() || needle.size > memory.size) return SearchResult(emptyList())

                val matches = mutableListOf<IntRange>()
                for (start in 0..(memory.size - needle.size)) {
                    var found = true
                    for (k in needle.indices) {
                        val memByte = memory[start + k].toInt() and 0xFF
                        val patByte = needle[k].toInt() and 0xFF
                        val eq = if (caseSensitive) {
                            memByte == patByte
                        } else {
                            asciiLower(memByte) == asciiLower(patByte)
                        }
                        if (!eq) {
                            found = false
                            break
                        }
                    }
                    if (found) matches += start..(start + needle.size - 1)
                }
                SearchResult(matches)
            }
        }
    }

    fun applyReplace(
        memory: ByteArray,
        targets: List<Int>,
        payload: ByteArray,
        padByte: Byte?,
        repeatFill: Boolean,
    ): ReplaceOutcome {
        val updated = memory.copyOf()
        var writtenCount = 0
        if (repeatFill && payload.isNotEmpty()) {
            for (i in targets.indices) {
                updated[targets[i]] = payload[i % payload.size]
                writtenCount++
            }
        } else {
            val directCount = minOf(payload.size, targets.size)
            for (i in 0 until directCount) {
                updated[targets[i]] = payload[i]
                writtenCount++
            }
            if (padByte != null && directCount < targets.size) {
                for (i in directCount until targets.size) {
                    updated[targets[i]] = padByte
                    writtenCount++
                }
            }
        }
        return ReplaceOutcome(updatedMemory = updated, writtenCount = writtenCount)
    }

    fun computeDirtyIndices(edited: ByteArray, original: ByteArray): Set<Int> =
        (0 until minOf(edited.size, original.size))
            .filterTo(mutableSetOf()) { edited[it] != original[it] }

    fun formatDirtyLines(
        dirtyIndices: Set<Int>,
        original: ByteArray,
        edited: ByteArray,
    ): List<String> = dirtyIndices.sorted().mapNotNull { idx ->
        if (idx !in original.indices || idx !in edited.indices) return@mapNotNull null
        val addrHex = idx.toString(16).uppercase().padStart(4, '0')
        val oldHex = (original[idx].toInt() and 0xFF).toHexByte()
        val newHex = (edited[idx].toInt() and 0xFF).toHexByte()
        "0x$addrHex: $oldHex -> $newHex"
    }

    fun formatAddressRanges(indices: Set<Int>, maxSegments: Int = 5): String {
        if (indices.isEmpty()) return ""
        val sorted = indices.sorted()
        val segments = mutableListOf<String>()
        var start = sorted.first()
        var prev = start
        for (i in 1 until sorted.size) {
            val curr = sorted[i]
            if (curr == prev + 1) {
                prev = curr
            } else {
                segments += formatSingleOrRange(start, prev)
                start = curr
                prev = curr
            }
        }
        segments += formatSingleOrRange(start, prev)
        return if (segments.size <= maxSegments) {
            segments.joinToString(", ")
        } else {
            segments.take(maxSegments).joinToString(", ") + " … (+${segments.size - maxSegments})"
        }
    }

    private fun formatSingleOrRange(start: Int, end: Int): String {
        val startHex = "0x${start.toString(16).uppercase().padStart(4, '0')}"
        return if (start == end) {
            startHex
        } else {
            "$startHex–0x${end.toString(16).uppercase().padStart(4, '0')}"
        }
    }

    fun buildDumpApplyPlan(
        sourceFileName: String,
        sourceMemory: ByteArray,
        targetMemory: ByteArray,
        scope: DumpApplyScope,
        is2WireFamily: Boolean,
        isAddressWritable: (Int) -> Boolean,
    ): DumpApplyPlan {
        require(sourceMemory.size == targetMemory.size) {
            "Dump size (${sourceMemory.size} B) does not match card size (${targetMemory.size} B)."
        }
        val preview = targetMemory.copyOf()
        val writableChanged = mutableListOf<Int>()
        val skippedChanged = mutableListOf<Int>()
        var identical = 0

        for (idx in targetMemory.indices) {
            val srcByte = sourceMemory[idx]
            val dstByte = targetMemory[idx]
            if (srcByte == dstByte) {
                identical++
                continue
            }
            val excludedByScope = scope == DumpApplyScope.DATA_AREA_ONLY && is2WireFamily && idx in 0x00..0x1F
            if (!excludedByScope && isAddressWritable(idx)) {
                preview[idx] = srcByte
                writableChanged += idx
            } else {
                skippedChanged += idx
            }
        }

        return DumpApplyPlan(
            sourceFileName = sourceFileName,
            scope = scope,
            previewMemory = preview,
            writableChangedIndices = writableChanged,
            skippedChangedIndices = skippedChanged,
            identicalCount = identical,
        )
    }

    private fun isHexDigit(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    private fun asciiLower(byteVal: Int): Int =
        if (byteVal in 'A'.code..'Z'.code) byteVal + 32 else byteVal
}
