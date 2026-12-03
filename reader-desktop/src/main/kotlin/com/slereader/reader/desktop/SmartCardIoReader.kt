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
            val terminals = terminalProvider.listTerminals()
            onDiagnostic("PC/SC enumerated ${terminals.size} reader(s): ${terminals.joinToString { it.name }}")
            terminals.mapIndexed { idx, terminal ->
                val cardPresent = runCatching { terminal.isCardPresent }.getOrElse { err ->
                    onDiagnostic("PC/SC '${terminal.name}' isCardPresent check failed: ${formatExceptionDetails(err)}")
                    false
                }
                onDiagnostic("PC/SC reader[$idx]: '${terminal.name}', cardPresent=$cardPresent")
                ReaderDevice(
                    id = "${terminal.name}#$idx",
                    name = terminal.name,
                )
            }
        } catch (e: JavaxCardException) {
            // SCARD_E_NO_READERS_AVAILABLE is reported as CardException by SunPCSC.
            onDiagnostic("PC/SC reader enumeration note: ${formatExceptionDetails(e)}")
            emptyList()
        } catch (t: Throwable) {
            onDiagnostic("PC/SC error enumerating readers: ${formatExceptionDetails(t)}")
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
            val cardPresent = terminal.isCardPresent
            onDiagnostic("PC/SC connecting to '${terminal.name}' (id=${device.id}, cardPresent=$cardPresent)")
            if (!cardPresent) {
                throw CardException.TransportError(
                    message = "No card inserted in the reader.",
                    messageKey = "msg.no_card_inserted",
                )
            }
            val card = connectWithProtocolFallback(terminal)
            val atrHex = runCatching {
                card.atr.bytes.joinToString(" ") { "%02X".format(it) }
            }.getOrDefault("unavailable")
            onDiagnostic("PC/SC connected to '${terminal.name}': protocol=${card.protocol}, ATR=[$atrHex]")
            SmartCardIoConnection(card, ioDispatcher)
        } catch (e: CardException) {
            throw e
        } catch (e: CardNotPresentException) {
            onDiagnostic("PC/SC card not present for '${terminal.name}': ${formatExceptionDetails(e)}")
            throw CardException.TransportError(
                message = "No card inserted in the reader.",
                messageKey = "msg.no_card_inserted",
                cause = e,
            )
        } catch (e: JavaxCardException) {
            onDiagnostic("PC/SC connect failed for '${terminal.name}': ${formatExceptionDetails(e)}")
            throw CardException.TransportError(
                message = "Error connecting: ${e.message}",
                messageKey = "msg.error_connect",
                cause = e,
            )
        }
    }

    private fun connectWithProtocolFallback(terminal: CardTerminal): Card {
        var lastError: JavaxCardException? = null
        for (protocol in listOf("*", "T=0", "T=1", "DIRECT")) {
            try {
                onDiagnostic("PC/SC trying terminal.connect(\"$protocol\") on '${terminal.name}'...")
                return terminal.connect(protocol)
            } catch (e: CardNotPresentException) {
                onDiagnostic("PC/SC terminal.connect(\"$protocol\") reported CardNotPresentException: ${formatExceptionDetails(e)}")
                throw e
            } catch (e: JavaxCardException) {
                onDiagnostic("PC/SC terminal.connect(\"$protocol\") failed: ${formatExceptionDetails(e)}")
                lastError = e
            }
        }
        throw lastError ?: JavaxCardException("Failed to connect to ${terminal.name}")
    }

    private fun formatExceptionDetails(t: Throwable): String = buildString {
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
}
