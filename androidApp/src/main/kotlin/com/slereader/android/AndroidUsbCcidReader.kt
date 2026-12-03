package com.slereader.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import com.slereader.core.model.CardException
import com.slereader.core.reader.CardConnection
import com.slereader.core.reader.CardReader
import com.slereader.core.reader.ReaderDevice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

class AndroidUsbCcidReader(
    private val context: Context,
    private val onDiagnostic: (String) -> Unit = {},
) : CardReader {

    private val usbManager: UsbManager? = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val permissionReqSeq = AtomicInteger(1)

    override suspend fun listReaders(): List<ReaderDevice> = withContext(Dispatchers.IO) {
        val manager = usbManager ?: run {
            onDiagnostic("Android UsbManager unavailable (USB Host not supported).")
            return@withContext emptyList()
        }
        val allDevices = manager.deviceList.values.toList()
        if (allDevices.isEmpty()) {
            onDiagnostic("USB Host: 0 USB devices detected (check OTG adapter / OTG setting).")
            return@withContext emptyList()
        }
        val ccidDevices = allDevices
            .filter { findCcidInterface(it) != null }
            .sortedBy { it.deviceName }
        if (ccidDevices.isEmpty()) {
            val summary = allDevices.joinToString { d ->
                "VID=0x${d.vendorId.toString(16)} PID=0x${d.productId.toString(16)}"
            }
            onDiagnostic("USB Host sees ${allDevices.size} device(s) [$summary], none with CCID interface.")
        }
        ccidDevices.map { device ->
            val mfg = runCatching { device.manufacturerName }.getOrNull()?.takeIf { it.isNotBlank() }
            val prod = runCatching { device.productName }.getOrNull()?.takeIf { it.isNotBlank() }
            val vidPid = "${device.vendorId.toString(16).padStart(4, '0')}:${device.productId.toString(16).padStart(4, '0')}"
            val label = listOfNotNull(mfg, prod).joinToString(" ").ifBlank { "USB CCID Reader ($vidPid)" }
            ReaderDevice(id = device.deviceName, name = label)
        }
    }

    override suspend fun connect(device: ReaderDevice): CardConnection = withContext(Dispatchers.IO) {
        val manager = usbManager ?: throw CardException.TransportError(
            "USB Manager unavailable on this device.",
            "msg.no_readers",
        )
        val usbDevice = manager.deviceList.values.firstOrNull { it.deviceName == device.id }
            ?: throw CardException.TransportError("Reader not found: ${device.name}", "msg.no_readers")

        val ccidInterface = findCcidInterface(usbDevice)
            ?: throw CardException.TransportError("No CCID interface on ${device.name}", "msg.error_connect")

        if (!manager.hasPermission(usbDevice)) {
            if (!requestUsbPermission(manager, usbDevice)) {
                throw CardException.TransportError("USB permission denied for ${device.name}", "msg.error_connect")
            }
        }

        var bulkIn: UsbEndpoint? = null
        var bulkOut: UsbEndpoint? = null
        for (i in 0 until ccidInterface.endpointCount) {
            val ep = ccidInterface.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN && bulkIn == null) {
                    bulkIn = ep
                } else if (ep.direction == UsbConstants.USB_DIR_OUT && bulkOut == null) {
                    bulkOut = ep
                }
            }
        }
        if (bulkIn == null || bulkOut == null) {
            throw CardException.TransportError("Missing CCID bulk endpoints on ${device.name}", "msg.error_connect")
        }

        val conn = manager.openDevice(usbDevice)
            ?: throw CardException.TransportError("Failed to open USB device ${device.name}", "msg.error_connect")
        if (!conn.claimInterface(ccidInterface, true)) {
            conn.close()
            throw CardException.TransportError("Failed to claim CCID interface", "msg.error_connect")
        }

        val ccidConn = UsbCcidConnection(conn, ccidInterface, bulkIn, bulkOut)
        try {
            ccidConn.powerOn()
            ccidConn
        } catch (t: Throwable) {
            runCatching { ccidConn.close() }
            throw t
        }
    }

    private fun findCcidInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == USB_CLASS_CCID) return iface
        }
        if (device.vendorId == ACS_VENDOR_ID && device.interfaceCount > 0) {
            return device.getInterface(0)
        }
        return null
    }

    private suspend fun requestUsbPermission(manager: UsbManager, device: UsbDevice): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val action = "${context.packageName}.USB_PERMISSION"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != action) return
                val eventDevice: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                }
                if (eventDevice != null && eventDevice.deviceId != device.deviceId) return
                deferred.complete(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
            }
        }
        val filter = IntentFilter(action)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
        return try {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val intent = Intent(action).setPackage(context.packageName)
            val pendingIntent = PendingIntent.getBroadcast(context, permissionReqSeq.getAndIncrement(), intent, flags)
            manager.requestPermission(device, pendingIntent)
            withTimeoutOrNull(30_000L) { deferred.await() } ?: false
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    companion object {
        private const val USB_CLASS_CCID = 11
        private const val ACS_VENDOR_ID = 0x072F
    }
}
