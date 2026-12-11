package com.slereader.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.slereader.core.logging.InMemoryCardLogger
import com.slereader.core.storage.I18nCatalog
import com.slereader.reader.desktop.SmartCardIoReader
import com.slereader.ui.SleMainScreen
import com.slereader.ui.state.SleAppState
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import javax.imageio.ImageIO
import kotlin.math.roundToInt

internal data class WindowMetrics(
    val widthDp: Int,
    val heightDp: Int,
    val minWidthDp: Int,
    val minHeightDp: Int,
)

internal fun computeInitialWindowMetrics(
    usableWidth: Int,
    usableHeight: Int,
): WindowMetrics {
    val safeW = usableWidth.coerceAtLeast(360)
    val safeH = usableHeight.coerceAtLeast(300)
    val maxAllowedW = (safeW - 24).coerceAtLeast(320)
    val maxAllowedH = (safeH - 24).coerceAtLeast(260)

    val isSmallOrMediumScreen = safeW <= 1400 || safeH <= 860
    val widthRatio = if (isSmallOrMediumScreen) 0.92f else 0.72f
    val heightRatio = if (isSmallOrMediumScreen) 0.90f else 0.80f

    val idealW = (safeW * widthRatio)
        .roundToInt()
        .coerceIn(minOf(980, maxAllowedW), minOf(1280, maxAllowedW))
    val idealH = (safeH * heightRatio)
        .roundToInt()
        .coerceIn(minOf(660, maxAllowedH), minOf(820, maxAllowedH))

    return WindowMetrics(
        widthDp = idealW,
        heightDp = idealH,
        minWidthDp = minOf(420, maxAllowedW),
        minHeightDp = minOf(360, maxAllowedH),
    )
}

private fun detectScreenWindowMetrics(): WindowMetrics {
    return runCatching {
        val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val gc = ge.defaultScreenDevice.defaultConfiguration
        val bounds = gc.bounds
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(gc)
        val usableW = (bounds.width - insets.left - insets.right).coerceAtLeast(360)
        val usableH = (bounds.height - insets.top - insets.bottom).coerceAtLeast(300)
        computeInitialWindowMetrics(usableW, usableH)
    }.getOrElse {
        computeInitialWindowMetrics(1280, 800)
    }
}

fun main() {
    val platform = DesktopPlatformBridge()
    val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        platform.logException("Thread ${thread.name}", throwable)
        previousHandler?.uncaughtException(thread, throwable)
    }

    application {
    val initialMetrics = remember { detectScreenWindowMetrics() }
    val windowState = rememberWindowState(
        width = initialMetrics.widthDp.dp,
        height = initialMetrics.heightDp.dp,
        position = WindowPosition(Alignment.Center),
    )
    val iconPainter = remember {
        runCatching {
            DesktopI18nSource::class.java.classLoader
                .getResourceAsStream("assets/logo.png")
                ?.use { ImageIO.read(it) }
                ?.toComposeImageBitmap()
                ?.let { BitmapPainter(it) }
        }.getOrNull()
    }

    var appStateRef: SleAppState? = null
    val shutdownAndExit: () -> Unit = {
        appStateRef?.disconnectReader()
        exitApplication()
    }

    Window(
        onCloseRequest = shutdownAndExit,
        state = windowState,
        title = "Editsle",
        icon = iconPainter,
    ) {
        LaunchedEffect(initialMetrics) {
            window.minimumSize = Dimension(initialMetrics.minWidthDp, initialMetrics.minHeightDp)
        }

        val scope = rememberCoroutineScope()
        val appState = remember {
            val logger = InMemoryCardLogger()
            val catalog = I18nCatalog(
                source = DesktopI18nSource(),
                initialLanguage = "en",
            )
            val pcscReader = SmartCardIoReader(
                onDiagnostic = { diag -> logger.warn(diag) },
            )
            SleAppState(
                hardwareReader = pcscReader,
                catalog = catalog,
                platform = platform,
                scope = scope,
                logger = logger,
            ).also { appStateRef = it }
        }

        val baseDensity = LocalDensity.current
        val scaledDensity = remember(baseDensity) {
            // XWayland/Linux often reports 96 DPI (density=1.0) on HiDPI monitors; boost scale for readability.
            if (baseDensity.density <= 1.15f) {
                Density(
                    density = baseDensity.density * 1.35f,
                    fontScale = baseDensity.fontScale * 1.12f,
                )
            } else {
                baseDensity
            }
        }

        CompositionLocalProvider(LocalDensity provides scaledDensity) {
            SleMainScreen(
                state = appState,
                appIcon = iconPainter,
                onExitRequested = shutdownAndExit,
            )
        }
    }
    }
}
