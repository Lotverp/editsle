package com.slereader.desktop

import com.slereader.ui.platform.AppSettings
import com.slereader.ui.platform.OpenedBinFile
import com.slereader.ui.platform.PlatformBridge
import com.slereader.ui.state.AppUpdateInfo
import com.slereader.ui.state.AppVersion
import com.slereader.ui.state.UpdateHttpClient
import com.slereader.ui.state.UpdateTargetPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FilenameFilter
import java.io.PrintWriter
import java.io.StringWriter
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class DesktopPlatformBridge : PlatformBridge {
    override val supportsReaderHardware: Boolean = true
    override val supportsAutoUpdateCheck: Boolean = true

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
        .withZone(ZoneId.systemDefault())

    private val baseDir: File by lazy {
        val os = System.getProperty("os.name").lowercase()
        val dir = if ("win" in os) {
            val appData = System.getenv("APPDATA") ?: System.getProperty("user.home")
            File(appData, "sle_suite")
        } else {
            File(System.getProperty("user.home"), ".config/sle_suite")
        }
        dir.mkdirs()
        dir
    }

    private val settingsFile: File by lazy {
        File(baseDir, "settings.json")
    }

    private val pinVaultFile: File by lazy {
        File(baseDir, "pin_vault.json")
    }

    private val logLock = Any()
    private var sessionHeaderWritten = false

    private val logFile: File by lazy {
        val logsDir = File(baseDir, "logs")
        logsDir.mkdirs()
        File(logsDir, "editsle.log")
    }

    override val logFilePath: String get() = logFile.absolutePath

    private fun ensureSessionHeaderLocked() {
        if (sessionHeaderWritten) return
        sessionHeaderWritten = true
        val started = DateTimeFormatter.ISO_OFFSET_DATE_TIME
            .withZone(ZoneId.systemDefault())
            .format(Instant.now())
        val os = "${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")})"
        val javaInfo = "Java ${System.getProperty("java.version")} (${System.getProperty("java.vendor")})"
        logFile.appendText("\n=== editsle session started $started | $os | $javaInfo ===\n")
    }

    override fun appendLogLine(line: String) {
        synchronized(logLock) {
            runCatching {
                ensureSessionHeaderLocked()
                logFile.appendText("$line\n")
            }
        }
    }

    fun logException(context: String, throwable: Throwable) {
        synchronized(logLock) {
            runCatching {
                ensureSessionHeaderLocked()
                val ts = formatTimestamp(System.currentTimeMillis())
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                logFile.appendText("[$ts] UNCAUGHT ERROR ($context):\n$sw\n")
            }
        }
    }

    override suspend fun pickBinToOpen(): OpenedBinFile? =
        pickTagFileToOpen(listOf("bin"))

    override suspend fun pickTagFileToOpen(extensions: List<String>): OpenedBinFile? = withContext(Dispatchers.Main) {
        val exts = extensions.map { it.trimStart('.').lowercase() }.toSet()
        val dialog = FileDialog(null as Frame?, "Import Tag Dump", FileDialog.LOAD)
        val (dir, fileName) = try {
            if (exts.isNotEmpty()) {
                dialog.filenameFilter = FilenameFilter { _, name ->
                    val ext = name.substringAfterLast('.', "").lowercase()
                    ext in exts
                }
            }
            dialog.isVisible = true
            dialog.directory to dialog.file
        } finally {
            dialog.dispose()
        }
        if (dir == null || fileName == null) return@withContext null
        val file = File(dir, fileName)
        if (!file.isFile) return@withContext null
        val bytes = withContext(Dispatchers.IO) { file.readBytes() }
        OpenedBinFile(fileName = file.name, bytes = bytes)
    }

    override suspend fun pickBinToSave(defaultFileName: String, bytes: ByteArray): String? =
        pickFileToSave(
            defaultFileName = defaultFileName,
            extension = "bin",
            dialogTitle = "Export .bin",
            bytes = bytes,
        )

    override suspend fun pickFileToSave(
        defaultFileName: String,
        extension: String,
        dialogTitle: String,
        bytes: ByteArray,
    ): String? = withContext(Dispatchers.Main) {
        val normalizedExt = extension.trimStart('.').lowercase()
        val dialog = FileDialog(null as Frame?, dialogTitle, FileDialog.SAVE)
        val (dir, rawName) = try {
            dialog.file = defaultFileName
            if (normalizedExt.isNotEmpty()) {
                dialog.filenameFilter = FilenameFilter { _, name -> name.lowercase().endsWith(".$normalizedExt") }
            }
            dialog.isVisible = true
            dialog.directory to dialog.file
        } finally {
            dialog.dispose()
        }
        if (dir == null || rawName == null) return@withContext null
        val finalName = if (normalizedExt.isEmpty() || rawName.lowercase().endsWith(".$normalizedExt")) {
            rawName
        } else {
            "$rawName.$normalizedExt"
        }
        val target = File(dir, finalName)
        withContext(Dispatchers.IO) { target.writeBytes(bytes) }
        target.absolutePath
    }

    override fun loadSettings(): AppSettings {
        if (!settingsFile.isFile) return AppSettings()
        return runCatching {
            json.decodeFromString<AppSettings>(settingsFile.readText(Charsets.UTF_8))
        }.getOrElse { AppSettings() }
    }

    override fun saveSettings(settings: AppSettings) {
        runCatching {
            settingsFile.parentFile?.mkdirs()
            settingsFile.writeText(json.encodeToString(settings), Charsets.UTF_8)
        }
    }

    override fun loadPinVault(): String? = runCatching {
        if (pinVaultFile.isFile) pinVaultFile.readText(Charsets.UTF_8) else null
    }.getOrNull()

    override fun savePinVault(payload: String) {
        runCatching {
            pinVaultFile.parentFile?.mkdirs()
            pinVaultFile.writeText(payload, Charsets.UTF_8)
        }
    }

    override fun currentTimeMillis(): Long = System.currentTimeMillis()

    override fun formatTimestamp(epochMs: Long): String =
        timeFormatter.format(Instant.ofEpochMilli(epochMs))

    override fun formatShortDate(epochMs: Long, todayLabel: String): String {
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        return if (date == today) todayLabel else date.format(DateTimeFormatter.ofPattern("dd/MM"))
    }

    override fun openExternalUrl(url: String) {
        val uri = runCatching { URI(url) }.getOrNull() ?: return
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return
        Thread {
            val openedByAwt = runCatching {
                if (Desktop.isDesktopSupported()) {
                    val desktop = Desktop.getDesktop()
                    if (desktop.isSupported(Desktop.Action.BROWSE)) {
                        desktop.browse(uri)
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }.getOrDefault(false)

            if (openedByAwt) return@Thread

            val os = System.getProperty("os.name").lowercase()
            val commands: List<List<String>> = when {
                "win" in os -> listOf(listOf("rundll32", "url.dll,FileProtocolHandler", url))
                "mac" in os -> listOf(listOf("open", url))
                else -> listOf(
                    listOf("xdg-open", url),
                    listOf("gio", "open", url),
                )
            }
            for (cmd in commands) {
                val started = runCatching {
                    ProcessBuilder(cmd)
                        .redirectErrorStream(true)
                        .start()
                    true
                }.getOrDefault(false)
                if (started) break
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    private fun detectUpdatePlatform(): UpdateTargetPlatform {
        val os = System.getProperty("os.name").lowercase()
        return when {
            "win" in os -> UpdateTargetPlatform.WINDOWS
            "mac" in os -> UpdateTargetPlatform.MACOS
            else -> UpdateTargetPlatform.LINUX
        }
    }

    override suspend fun checkForUpdate(): AppUpdateInfo? = withContext(Dispatchers.IO) {
        UpdateHttpClient.fetchLatestRelease(
            owner = AppVersion.GITHUB_OWNER,
            repo = AppVersion.GITHUB_REPO,
            currentVersion = currentAppVersion,
            platform = detectUpdatePlatform(),
        )
    }

    override suspend fun downloadUpdate(
        update: AppUpdateInfo,
        onProgress: (Float) -> Unit,
    ): String? {
        val assetUrl = update.assetDownloadUrl
        val assetName = update.assetName
        if (assetUrl == null || assetName == null) {
            openExternalUrl(update.releasePageUrl)
            return null
        }
        val downloadsDir = File(System.getProperty("user.home"), "Downloads").apply { mkdirs() }
        val targetFile = File(downloadsDir, assetName)
        return withContext(Dispatchers.IO) {
            UpdateHttpClient.downloadFile(
                downloadUrl = assetUrl,
                targetFile = targetFile,
                userAgent = "Editsle/$currentAppVersion",
                onProgress = onProgress,
            ).absolutePath
        }
    }

    override fun openDownloadedUpdate(path: String) {
        val file = File(path)
        val dir = file.parentFile ?: file
        Thread {
            val openedByAwt = runCatching {
                if (Desktop.isDesktopSupported()) {
                    val desktop = Desktop.getDesktop()
                    if (desktop.isSupported(Desktop.Action.OPEN)) {
                        desktop.open(dir)
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }.getOrDefault(false)
            if (openedByAwt) return@Thread
            val os = System.getProperty("os.name").lowercase()
            val cmd = when {
                "win" in os -> listOf("explorer.exe", "/select,${file.absolutePath}")
                "mac" in os -> listOf("open", "-R", file.absolutePath)
                else -> listOf("xdg-open", dir.absolutePath)
            }
            runCatching { ProcessBuilder(cmd).start() }
        }.apply {
            isDaemon = true
            start()
        }
    }
}
