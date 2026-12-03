package com.slereader.core.storage

import com.slereader.core.model.CardSnapshot
import com.slereader.core.model.CardType
import com.slereader.core.model.Page16
import com.slereader.core.protocol.ChipDataDecoder

object BinCodec {

    fun inferCardTypeFromSize(sizeBytes: Int): CardType = when (sizeBytes) {
        256 -> CardType.SLE4442
        1024 -> CardType.SLE4428
        else -> CardType.UNKNOWN
    }

    /**
     * Parses raw BIN bytes into a read-only [CardSnapshot] with decoded pages and ISO 7816-10 [ChipInfo].
     * Pads trailing incomplete page with `0xFF` only for page alignment if file size isn't a multiple of 16,
     * while preserving exact [CardSnapshot.mainMemory] length.
     */
    fun importBin(bytes: ByteArray, explicitType: CardType? = null): CardSnapshot {
        require(bytes.isNotEmpty()) { "BIN file is empty" }
        val cardType = explicitType ?: inferCardTypeFromSize(bytes.size)
        val paddedSize = ((bytes.size + Page16.PAGE_SIZE - 1) / Page16.PAGE_SIZE) * Page16.PAGE_SIZE
        val pageSource = if (bytes.size == paddedSize) {
            bytes
        } else {
            ByteArray(paddedSize) { idx -> if (idx < bytes.size) bytes[idx] else 0xFF.toByte() }
        }
        val pages = Page16.fromMemory(pageSource)
        val chipInfo = ChipDataDecoder.decode(
            atr = null,
            detectedType = cardType,
            memory = bytes,
            securityMemory = null,
        )
        return CardSnapshot(
            cardType = cardType,
            atr = null,
            mainMemory = bytes.copyOf(),
            pages = pages,
            protectionMap = null,
            securityMemory = null,
            isAuthenticated = false,
            chipInfo = chipInfo,
        )
    }

    fun exportBin(snapshot: CardSnapshot): ByteArray = snapshot.mainMemory.copyOf()
}
