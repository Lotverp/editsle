package com.slereader.core.storage

import com.slereader.core.model.CardSnapshot
import com.slereader.core.model.CardType

data class TagDiffRow(
    val offset: Int,
    val leftBytes: ByteArray?,
    val rightBytes: ByteArray?,
    val changedCols: Set<Int>,
) {
    val hasChanges: Boolean get() = changedCols.isNotEmpty()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TagDiffRow) return false
        return offset == other.offset &&
            (leftBytes?.contentEquals(other.leftBytes) ?: (other.leftBytes == null)) &&
            (rightBytes?.contentEquals(other.rightBytes) ?: (other.rightBytes == null)) &&
            changedCols == other.changedCols
    }

    override fun hashCode(): Int {
        var result = offset
        result = 31 * result + (leftBytes?.contentHashCode() ?: 0)
        result = 31 * result + (rightBytes?.contentHashCode() ?: 0)
        result = 31 * result + changedCols.hashCode()
        return result
    }
}

data class TagDiffResult(
    val leftName: String,
    val rightName: String,
    val leftType: CardType,
    val rightType: CardType,
    val leftSize: Int,
    val rightSize: Int,
    val totalBytesCompared: Int,
    val changedIndices: Set<Int>,
    val rows: List<TagDiffRow>,
) {
    val changedCount: Int get() = changedIndices.size
    val identicalCount: Int get() = (totalBytesCompared - changedIndices.size).coerceAtLeast(0)
    val hasSizeMismatch: Boolean get() = leftSize != rightSize
}

object TagDiffCodec {
    fun compute(
        leftName: String,
        leftSnapshot: CardSnapshot,
        rightName: String,
        rightSnapshot: CardSnapshot,
    ): TagDiffResult {
        val left = leftSnapshot.mainMemory
        val right = rightSnapshot.mainMemory
        val maxSize = maxOf(left.size, right.size)
        val changedIndices = mutableSetOf<Int>()
        val rows = mutableListOf<TagDiffRow>()

        var offset = 0
        while (offset < maxSize) {
            val leftEnd = minOf(offset + 16, left.size)
            val rightEnd = minOf(offset + 16, right.size)
            val leftSlice = if (offset < left.size) left.copyOfRange(offset, leftEnd) else null
            val rightSlice = if (offset < right.size) right.copyOfRange(offset, rightEnd) else null

            val rowCols = minOf(16, maxSize - offset)
            val changedCols = mutableSetOf<Int>()
            for (col in 0 until rowCols) {
                val idx = offset + col
                val lb = if (idx < left.size) left[idx] else null
                val rb = if (idx < right.size) right[idx] else null
                if (lb != rb) {
                    changedCols += col
                    changedIndices += idx
                }
            }

            rows += TagDiffRow(
                offset = offset,
                leftBytes = leftSlice,
                rightBytes = rightSlice,
                changedCols = changedCols,
            )
            offset += 16
        }

        return TagDiffResult(
            leftName = leftName,
            rightName = rightName,
            leftType = leftSnapshot.cardType,
            rightType = rightSnapshot.cardType,
            leftSize = left.size,
            rightSize = right.size,
            totalBytesCompared = maxSize,
            changedIndices = changedIndices,
            rows = rows,
        )
    }
}
