package com.slereader.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.painterResource
import com.slereader.core.logging.InMemoryCardLogger
import com.slereader.core.storage.I18nCatalog
import com.slereader.ui.SleMainScreen
import com.slereader.ui.state.SleAppState

class MainActivity : ComponentActivity() {

    private lateinit var platformBridge: AndroidPlatformBridge
    private var appStateRef: SleAppState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        platformBridge = AndroidPlatformBridge(this)

        setContent {
            val scope = rememberCoroutineScope()
            val appState = remember {
                val logger = InMemoryCardLogger()
                val catalog = I18nCatalog(
                    source = AndroidI18nSource(assets),
                    initialLanguage = "en",
                )
                val usbReader = AndroidUsbCcidReader(
                    context = applicationContext,
                    onDiagnostic = { diag -> logger.warn(diag) },
                )
                SleAppState(
                    hardwareReader = usbReader,
                    catalog = catalog,
                    platform = platformBridge,
                    scope = scope,
                    logger = logger,
                ).also { appStateRef = it }
            }

            DisposableEffect(Unit) {
                val filter = IntentFilter().apply {
                    addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                    addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
                }
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        if (intent?.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                            val detached: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                            } else {
                                @Suppress("DEPRECATION")
                                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                            }
                            appState.handleHardwareDeviceDetached(detached?.deviceName)
                        } else {
                            appState.refreshReaders()
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(receiver, filter, RECEIVER_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    registerReceiver(receiver, filter)
                }
                onDispose {
                    runCatching { unregisterReceiver(receiver) }
                }
            }

            SleMainScreen(
                state = appState,
                appIcon = painterResource(R.drawable.ic_launcher_foreground),
                onExitRequested = { finish() },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        appStateRef?.refreshReaders()
    }

    override fun onDestroy() {
        appStateRef?.disconnectReader()
        super.onDestroy()
    }
}
