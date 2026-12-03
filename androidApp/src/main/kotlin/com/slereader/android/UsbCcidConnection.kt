package com.slereader.android

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import com.slereader.core.model.CardException
import com.slereader.core.protocol.ApduResponse
import com.slereader.core.reader.CardConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger

internal class UsbCcidConnection(
    private val usbConn: UsbDeviceConnection,
    private val ccidInterface: UsbInterface,
    private val bulkIn: UsbEndpoint,
    private val bulkOut: UsbEndpoint,
) : CardConnection {

    private val seq = AtomicInteger(0)
    private val ioLock = Any()

    @Volatile
    private var closed = false
    private var _atr: ByteArray = ByteArray(0)
    override val atr: ByteArray get() = _atr.copyOf()

    fun powerOn() {
        synchronized(ioLock) {
            runCatching {
                sendCcidCommand(messageType = MSG_GET_SLOT_STATUS, payload = ByteArray(0))
            }
            var lastError: Throwable? = null
            for (voltage in byteArrayOf(0x00, 0x01, 0x02)) { // Auto -> 5V -> 3V
                try {
                    _atr = sendCcidCommand(
                        messageType = MSG_ICC_POWER_ON,
                        payload = ByteArray(0),
                        param0 = voltage.toInt() and 0xFF,
                    )
                    return
                } catch (e: CardException.TransportError) {
                    if (e.messageKey == "msg.no_card_inserted") throw e
                    lastError = e
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            throw lastError ?: CardException.TransportError("Failed to power on smart card", "msg.error_connect")
        }
    }

    override suspend fun transmit(apdu: ByteArray): ApduResponse = withContext(Dispatchers.IO) {
        synchronized(ioLock) {
            if (closed) {
                throw CardException.TransportError("USB CCID connection closed", "error.no_active_connection")
            }
            val raw = sendCcidCommand(messageType = MSG_XFR_BLOCK, payload = apdu)
            ApduResponse.fromRawBytes(raw)
        }
    }

    override suspend fun close() = withContext(Dispatchers.IO) {
        synchronized(ioLock) {
            if (closed) return@withContext
            closed = true
            runCatching {
                sendCcidCommand(messageType = MSG_ICC_POWER_OFF, payload = ByteArray(0))
            }
            runCatching { usbConn.releaseInterface(ccidInterface) }
            runCatching { usbConn.close() }
        }
        Unit
    }

    private fun sendCcidCommand(
        messageType: Int,
        payload: ByteArray,
        param0: Int = 0,
    ): ByteArray {
        val seqByte = (seq.getAndIncrement() and 0xFF).toByte()
        val len = payload.size
        val packet = ByteArray(10 + len)
        packet[0] = messageType.toByte()
        packet[1] = (len and 0xFF).toByte()
        packet[2] = ((len ushr 8) and 0xFF).toByte()
        packet[3] = ((len ushr 16) and 0xFF).toByte()
        packet[4] = ((len ushr 24) and 0xFF).toByte()
        packet[5] = 0x00 // bSlot
        packet[6] = seqByte
        packet[7] = param0.toByte()
        payload.copyInto(packet, destinationOffset = 10)

        if (usbConn.bulkTransfer(bulkOut, packet, packet.size, IO_TIMEOUT_MS) < 0) {
            throw CardException.TransportError("USB CCID write failed", "error.transmit_apdu")
        }

        var staleReads = 0
        var timeExtensions = 0
        while (true) {
            val response = readCcidResponse()
            if (response.size < 10) {
                throw CardException.TransportError("Short CCID response (${response.size} bytes)", "error.transmit_apdu")
            }
            if (response[6] != seqByte) {
                if (++staleReads > MAX_STALE_PACKETS) {
                    throw CardException.TransportError(
                        "CCID sequence mismatch (expected ${seqByte.toInt() and 0xFF}, got ${response[6].toInt() and 0xFF})",
                        "error.transmit_apdu",
                    )
                }
                continue
            }
            val status = response[7].toInt() and 0xFF
            val iccStatus = status and 0x03
            val cmdStatus = (status ushr 6) and 0x03
            if (cmdStatus == 2) {
                if (++timeExtensions > MAX_TIME_EXTENSIONS) {
                    throw CardException.TransportError("CCID time extension limit exceeded", "error.transmit_apdu")
                }
                continue
            }
            if (iccStatus == 2) {
                throw CardException.TransportError("No card inserted in the reader.", "msg.no_card_inserted")
            }
            if (cmdStatus != 0) {
                val bError = response[8].toInt() and 0xFF
                throw CardException.TransportError(
                    "CCID command error (bStatus=0x${status.toString(16)}, bError=0x${bError.toString(16)})",
                    "error.transmit_apdu",
                )
            }
            val respLen = decodeLittleEndianInt(response, 1)
            if (respLen !in 0..MAX_CCID_PAYLOAD) {
                throw CardException.TransportError("Invalid CCID payload length ($respLen)", "error.transmit_apdu")
            }
            return response.copyOfRange(10, minOf(10 + respLen, response.size))
        }
    }

    private fun readCcidResponse(): ByteArray {
        val buffer = ByteArray(maxOf(bulkIn.maxPacketSize, 64))
        val out = ByteArrayOutputStream()
        var expectedTotal = -1

        while (true) {
            val read = usbConn.bulkTransfer(bulkIn, buffer, buffer.size, IO_TIMEOUT_MS)
            if (read < 0) {
                throw CardException.TransportError("USB CCID read timeout/failure", "error.transmit_apdu")
            }
            if (read == 0) break
            out.write(buffer, 0, read)
            if (expectedTotal < 0 && out.size() >= 10) {
                val respLen = decodeLittleEndianInt(out.toByteArray(), 1)
                if (respLen !in 0..MAX_CCID_PAYLOAD) {
                    throw CardException.TransportError("Invalid CCID response length ($respLen)", "error.transmit_apdu")
                }
                expectedTotal = 10 + respLen
            }
            if (expectedTotal in 10..out.size()) {
                return out.toByteArray()
            }
        }
        return out.toByteArray()
    }

    private fun decodeLittleEndianInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    companion object {
        private const val MSG_ICC_POWER_ON = 0x62
        private const val MSG_ICC_POWER_OFF = 0x63
        private const val MSG_GET_SLOT_STATUS = 0x65
        private const val MSG_XFR_BLOCK = 0x6F
        private const val IO_TIMEOUT_MS = 5000
        private const val MAX_CCID_PAYLOAD = 4096
        private const val MAX_STALE_PACKETS = 8
        private const val MAX_TIME_EXTENSIONS = 32
    }
}
