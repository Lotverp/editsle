package com.slereader.reader.desktop

import com.slereader.core.model.CardException
import com.slereader.core.protocol.ApduResponse
import com.slereader.core.reader.CardConnection
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.smartcardio.Card
import javax.smartcardio.CardException as JavaxCardException
import javax.smartcardio.CardNotPresentException
import javax.smartcardio.CommandAPDU

/**
 * [CardConnection] backed by `javax.smartcardio.Card`.
 */
class SmartCardIoConnection(
    private val card: Card,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : CardConnection {

    override val atr: ByteArray = card.atr.bytes.copyOf()

    override suspend fun transmit(apdu: ByteArray): ApduResponse = withContext(ioDispatcher) {
        try {
            val cmd = CommandAPDU(apdu)
            val resp = card.basicChannel.transmit(cmd)
            ApduResponse(
                data = resp.data.copyOf(),
                sw1 = resp.getSW1(),
                sw2 = resp.getSW2(),
            )
        } catch (e: CardNotPresentException) {
            throw CardException.TransportError(
                message = "No card inserted.",
                messageKey = "error.no_card_inserted",
                cause = e,
            )
        } catch (e: IllegalArgumentException) {
            throw CardException.TransportError(
                message = "Invalid APDU format: ${e.message}",
                messageKey = "error.transmit_apdu",
                cause = e,
            )
        } catch (e: JavaxCardException) {
            throw CardException.TransportError(
                message = "Error transmitting APDU: ${e.message}",
                messageKey = "error.transmit_apdu",
                cause = e,
            )
        }
    }

    override suspend fun close() {
        withContext(ioDispatcher) {
            runCatching { card.disconnect(true) }
        }
    }
}
