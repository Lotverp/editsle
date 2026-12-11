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
                    onDiagnostic("PC/SC '${terminal.name}' isCardPresent check failed: ${formatPcscThrowable(err)}")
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
            onDiagnostic("PC/SC reader enumeration note: ${formatPcscThrowable(e)}")
            emptyList()
        } catch (t: Throwable) {
            onDiagnostic("PC/SC error enumerating readers: ${formatPcscThrowable(t)}")
            emptyList()
        }
    }

    override suspend fun connect(device: ReaderDevice): CardConnection = withContext(ioDispatcher) {
        val terminals = try {
            terminalProvider.listTerminals()
        } catch (e: JavaxCardException) {
            onDiagnostic("PC/SC listTerminals failed during connect: ${formatPcscThrowable(e)}")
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
            SmartCardIoConnection(card, ioDispatcher, onDiagnostic)
        } catch (e: CardException) {
            throw e
        } catch (e: CardNotPresentException) {
            onDiagnostic("PC/SC card not present for '${terminal.name}': ${formatPcscThrowable(e)}")
            throw CardException.TransportError(
                message = "No card inserted in the reader.",
                messageKey = "msg.no_card_inserted",
                cause = e,
            )
        } catch (e: JavaxCardException) {
            val detail = formatPcscThrowable(e)
            onDiagnostic("PC/SC connect failed for '${terminal.name}': $detail")
            throw CardException.TransportError(
                message = "Error connecting: $detail",
                messageKey = "msg.error_connect",
                cause = e,
            )
        }
    }

    private fun connectWithProtocolFallback(terminal: CardTerminal): Card {
        tryStandardProtocols(terminal)?.let { return it }

        // Standard T=0/T=1 negotiation failed (e.g., SCARD_W_UNRESPONSIVE_CARD on ACR38U with SLE4442/SLE4428).
        // Attempt reader-level recovery via DIRECT mode (SCARD_SHARE_DIRECT), without ever returning
        // a raw DIRECT handle (protocol=0) that cannot execute SCardTransmit.
        tryDirectRecovery(terminal)?.let { return it }

        // Final attempt to capture the exact PC/SC exception from standard connect.
        var lastError: JavaxCardException? = null
        for (protocol in STANDARD_PROTOCOLS) {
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

    private fun tryStandardProtocols(terminal: CardTerminal): Card? {
        for (protocol in STANDARD_PROTOCOLS) {
            try {
                onDiagnostic("PC/SC trying terminal.connect(\"$protocol\") on '${terminal.name}'...")
                return terminal.connect(protocol)
            } catch (e: CardNotPresentException) {
                onDiagnostic("PC/SC terminal.connect(\"$protocol\") reported CardNotPresentException: ${formatPcscThrowable(e)}")
                throw e
            } catch (e: JavaxCardException) {
                onDiagnostic("PC/SC terminal.connect(\"$protocol\") failed: ${formatPcscThrowable(e)}")
            }
        }
        return null
    }

    private fun tryDirectRecovery(terminal: CardTerminal): Card? {
        val isAcs = isAcsReader(terminal.name)
        val ioctlSetCardType = scardCtlCode(ACR38_IOCTL_SET_CARD_TYPE)

        if (isAcs) {
            for ((label, cardTypeCode) in ACR38_CARD_TYPES) {
                val directCard = openDirect(terminal) ?: return null
                var ioctlSucceeded = false
                try {
                    val payload = byteArrayOf(cardTypeCode.toByte(), 0x00, 0x00, 0x00)
                    onDiagnostic(
                        "PC/SC ACS recovery: sending IOCTL_SMARTCARD_SET_CARD_TYPE " +
                            "(0x${ioctlSetCardType.toString(16)}) for $label (0x${cardTypeCode.toString(16).padStart(2, '0')})"
                    )
                    val resp = directCard.transmitControlCommand(ioctlSetCardType, payload)
                    val respHex = resp.joinToString(" ") { "%02X".format(it) }
                    onDiagnostic("PC/SC ACS IOCTL_SMARTCARD_SET_CARD_TYPE ($label) succeeded, resp=[$respHex]")
                    ioctlSucceeded = true
                } catch (t: Throwable) {
                    onDiagnostic("PC/SC ACS IOCTL_SMARTCARD_SET_CARD_TYPE ($label) unsupported/failed: ${formatPcscThrowable(t)}")
                } finally {
                    runCatching { directCard.disconnect(false) }
                        .onFailure { err -> onDiagnostic("PC/SC DIRECT disconnect warning: ${formatPcscThrowable(err)}") }
                }
                if (ioctlSucceeded) {
                    tryStandardProtocols(terminal)?.let { return it }
                }
            }
        }

        // Generic recovery: open DIRECT and disconnect with reset=true to clear cached mute/unpowered state, then retry.
        val directCard = openDirect(terminal) ?: return null
        onDiagnostic("PC/SC DIRECT recovery: resetting card via disconnect(reset=true) on '${terminal.name}'")
        runCatching { directCard.disconnect(true) }
            .onFailure { err -> onDiagnostic("PC/SC DIRECT reset disconnect warning: ${formatPcscThrowable(err)}") }
        return tryStandardProtocols(terminal)
    }

    private fun openDirect(terminal: CardTerminal): Card? = try {
        onDiagnostic("PC/SC opening temporary DIRECT connection on '${terminal.name}'...")
        terminal.connect("DIRECT")
    } catch (e: CardNotPresentException) {
        onDiagnostic("PC/SC DIRECT reported CardNotPresentException: ${formatPcscThrowable(e)}")
        throw e
    } catch (t: Throwable) {
        onDiagnostic("PC/SC DIRECT connection failed: ${formatPcscThrowable(t)}")
        null
    }

    companion object {
        private val STANDARD_PROTOCOLS = listOf("*", "T=0", "T=1")
        private const val ACR38_IOCTL_SET_CARD_TYPE = 2060

        // ACS ACR38U card type identifiers:
        // 0x06 = SLE4432/SLE4442/SLE5542, 0x05 = SLE4418/SLE4428/SLE5528, 0x00 = Auto-detect
        private val ACR38_CARD_TYPES = listOf(
            "SLE4442/5542" to 0x06,
            "SLE4428/5528" to 0x05,
            "Auto" to 0x00,
        )

        internal fun isAcsReader(name: String): Boolean {
            val upper = name.uppercase()
            return "ACS" in upper || "ACR38" in upper || "ACR39" in upper || "BIT4ID" in upper
        }

        internal fun scardCtlCode(code: Int, isWindows: Boolean = isWindowsOs()): Int =
            if (isWindows) {
                0x00310000 + (code shl 2)
            } else {
                0x42000000 + code
            }

        private fun isWindowsOs(): Boolean =
            System.getProperty("os.name", "").lowercase().contains("win")
    }
}
