package com.slereader.ui.platform

import kotlinx.serialization.Serializable

@Serializable
enum class AppThemeMode {
    DARK,
    LIGHT,
}

@Serializable
data class AppSettings(
    val theme: AppThemeMode = AppThemeMode.LIGHT,
    val language: String = "en",
    val accentHex: String = "#1565c0",
    val uiScale: Float = 1.0f,
)

data class OpenedBinFile(
    val fileName: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OpenedBinFile) return false
        return fileName == other.fileName && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = 31 * fileName.hashCode() + bytes.contentHashCode()
}

/**
 * Platform hooks for file dialogs, settings persistence, timestamp formatting, and external URLs.
 */
interface PlatformBridge {
    val supportsReaderHardware: Boolean

    suspend fun pickBinToOpen(): OpenedBinFile?
    suspend fun pickTagFileToOpen(
        extensions: List<String> = listOf("bin", "hex", "json", "txt"),
    ): OpenedBinFile? = pickBinToOpen()
    suspend fun pickBinToSave(defaultFileName: String, bytes: ByteArray): String?

    suspend fun pickFileToSave(
        defaultFileName: String,
        extension: String,
        dialogTitle: String,
        bytes: ByteArray,
    ): String? = pickBinToSave(defaultFileName, bytes)

    fun loadSettings(): AppSettings
    fun saveSettings(settings: AppSettings)

    fun formatTimestamp(epochMs: Long): String
    fun formatShortDate(epochMs: Long, todayLabel: String = "oggi"): String = todayLabel
    fun currentTimeMillis(): Long = 0L
    fun openExternalUrl(url: String) {}

    fun loadPinVault(): String? = null
    fun savePinVault(payload: String) {}

    val logFilePath: String? get() = null
    fun appendLogLine(line: String) {}
}
