package com.slereader.core.reader

import com.slereader.core.protocol.ApduResponse

/**
 * Active connection to a card inserted in a reader.
 */
interface CardConnection {
    val atr: ByteArray

    suspend fun transmit(apdu: ByteArray): ApduResponse

    suspend fun close()
}
