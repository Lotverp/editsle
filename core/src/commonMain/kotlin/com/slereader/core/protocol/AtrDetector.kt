package com.slereader.core.protocol

import com.slereader.core.model.CardType

object AtrDetector {
    fun detect(atr: ByteArray): CardType {
        if (atr.size >= 4) {
            val b0 = atr[0].toInt() and 0xFF
            val b1 = atr[1].toInt() and 0xFF
            val b2 = atr[2].toInt() and 0xFF
            val b3 = atr[3].toInt() and 0xFF

            if (b0 == 0x3B && b1 == 0x04 && b2 == 0xA2 && b3 == 0x13) {
                return CardType.SLE4442
            }
            if (b0 == 0x3B && b1 == 0x04 && b2 == 0x92 && b3 == 0x23) {
                return CardType.SLE4428
            }
            // Some USB/CCID bridges expose raw 4-byte synchronous ATR without 3B 04 prefix.
            if (b0 == 0xA2 && b1 == 0x13 && b2 == 0x10 && b3 == 0x91) {
                return CardType.SLE4442
            }
            if (b0 == 0x92 && b1 == 0x23 && b2 == 0x10 && b3 == 0x91) {
                return CardType.SLE4428
            }
        }

        if (atr.size >= 6) {
            val hist0 = atr[atr.size - 5].toInt() and 0xFF
            if (hist0 == 0xA2) return CardType.SLE5542
            if (hist0 == 0x28) return CardType.SLE5528
        }

        return CardType.UNKNOWN
    }
}
