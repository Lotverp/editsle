package com.slereader.reader.desktop

import com.slereader.core.model.CardException
import com.slereader.core.reader.CardConnection
import com.slereader.core.reader.CardReader
import com.slereader.core.reader.ReaderDevice
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.smartcardio.Card
import javax.smartcardio.CardException as JavaxCardException
import javax.smartcardio.CardNotPresentException
import javax.smartcardio.CardTerminal
import javax.smartcardio.TerminalFactory

/**
 * Abstraction over `TerminalFactory.getDefault().terminals()` to allow pure unit testing
 * without requiring physical PC/SC hardware or `pcscd`.
 */
fun interface DesktopTerminalProvider {
    fun listTerminals(): List<CardTerminal>
}

class DefaultDesktopTerminalProvider : DesktopTerminalProvider {
    override fun listTerminals(): List<CardTerminal> =
        TerminalFactory.getDefault().terminals().list()
}

/**
 * Desktop (Linux / Windows / macOS) [CardReader] implementation using `javax.smartcardio`.
 */
class SmartCardIoReader(
    private val terminalProvider: DesktopTerminalProvider = DefaultDesktopTerminalProvider(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onDiagnostic: (String) -> Unit = {},
) : CardReader {

    override suspend fun listReaders(): List<ReaderDevice> = withContext(ioDispatcher) {
        try {
            terminalProvider.listTerminals().mapIndexed { idx, terminal ->
                ReaderDevice(
                    id = "${terminal.name}#$idx",
                    name = terminal.name,
                )
            }
        } catch (e: JavaxCardException) {
            // SCARD_E_NO_READERS_AVAILABLE is reported as CardException by SunPCSC.
            onDiagnostic("PC/SC reader enumeration note: ${e.message}")
            emptyList()
        } catch (t: Throwable) {
            onDiagnostic("PC/SC error enumerating readers: ${t.message}")
            emptyList()
        }
    }

    override suspend fun connect(device: ReaderDevice): CardConnection = withContext(ioDispatcher) {
        val terminals = try {
            terminalProvider.listTerminals()
        } catch (e: JavaxCardException) {
            throw CardException.TransportError(
                message = "No readers found: ${e.message}",
                messageKey = "msg.no_readers",
                cause = e,
            )
        }

        val terminal = terminals.withIndex()
            .firstOrNull { (idx, terminal) -> "${terminal.name}#$idx" == device.id }
            ?.value
            ?: terminals.firstOrNull { it.name == device.name }
            ?: throw CardException.TransportError(
                message = "Reader not found: ${device.name}",
                messageKey = "msg.no_readers",
            )

        try {
            if (!terminal.isCardPresent) {
                throw CardException.TransportError(
                    message = "No card inserted in the reader.",
                    messageKey = "msg.no_card_inserted",
                )
            }
            val card = connectWithProtocolFallback(terminal)
            SmartCardIoConnection(card, ioDispatcher)
        } catch (e: CardException) {
            throw e
        } catch (e: CardNotPresentException) {
            throw CardException.TransportError(
                message = "No card inserted in the reader.",
                messageKey = "msg.no_card_inserted",
                cause = e,
            )
        } catch (e: JavaxCardException) {
            throw CardException.TransportError(
                message = "Error connecting: ${e.message}",
                messageKey = "msg.error_connect",
                cause = e,
            )
        }
    }

    private fun connectWithProtocolFallback(terminal: CardTerminal): Card {
        var lastError: JavaxCardException? = null
        for (protocol in listOf("*", "T=0", "T=1")) {
            try {
                return terminal.connect(protocol)
            } catch (e: CardNotPresentException) {
                throw e
            } catch (e: JavaxCardException) {
                lastError = e
            }
        }
        throw lastError ?: JavaxCardException("Failed to connect to ${terminal.name}")
    }
}
