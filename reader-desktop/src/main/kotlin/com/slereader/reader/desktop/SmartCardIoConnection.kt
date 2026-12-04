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
    private val onDiagnostic: (String) -> Unit = {},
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
            onDiagnostic("PC/SC transmit CardNotPresentException: ${formatPcscThrowable(e)}")
            throw CardException.TransportError(
                message = "No card inserted.",
                messageKey = "error.no_card_inserted",
                cause = e,
            )
        } catch (e: IllegalArgumentException) {
            onDiagnostic("PC/SC transmit IllegalArgumentException: ${formatPcscThrowable(e)}")
            throw CardException.TransportError(
                message = "Invalid APDU format: ${e.message}",
                messageKey = "error.transmit_apdu",
                cause = e,
            )
        } catch (e: JavaxCardException) {
            onDiagnostic("PC/SC transmit failed: ${formatPcscThrowable(e)}")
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
                .onFailure { err -> onDiagnostic("PC/SC disconnect warning: ${formatPcscThrowable(err)}") }
        }
    }
}

internal fun formatPcscThrowable(t: Throwable): String = buildString {
    var current: Throwable? = t
    var depth = 0
    while (current != null && depth < 8) {
        if (depth > 0) append(" | caused by: ")
        append(current::class.simpleName ?: "Throwable")
        append(": ")
        append(current.message ?: "<no message>")
        current = current.cause
        depth++
    }
}
