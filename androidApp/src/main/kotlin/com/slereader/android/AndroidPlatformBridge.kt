package com.slereader.android

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import androidx.core.net.toUri
import com.slereader.ui.platform.AppSettings
import com.slereader.ui.platform.OpenedBinFile
import com.slereader.ui.platform.PlatformBridge
import com.slereader.ui.state.AppUpdateInfo
import com.slereader.ui.state.AppVersion
import com.slereader.ui.state.UpdateHttpClient
import com.slereader.ui.state.UpdateTargetPlatform
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class AndroidPlatformBridge(
    private val activity: ComponentActivity,
) : PlatformBridge {
    override val supportsReaderHardware: Boolean = true
    override val supportsAutoUpdateCheck: Boolean = FlavorConfig.ENABLE_UPDATE_CHECKER
    override val currentAppVersion: String by lazy {
        runCatching {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: AppVersion.CURRENT
    }

    private val prefs = activity.getSharedPreferences("editsle_settings", Context.MODE_PRIVATE)
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
        .withZone(ZoneId.systemDefault())

    private var pendingOpenDeferred: CompletableDeferred<Uri?>? = null
    private var pendingSaveDeferred: CompletableDeferred<Uri?>? = null

    private val openLauncher: ActivityResultLauncher<Array<String>> =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            pendingOpenDeferred?.complete(uri)
            pendingOpenDeferred = null
        }

    private class CreateDocumentWithMime : ActivityResultContract<Pair<String, String>, Uri?>() {
        override fun createIntent(context: Context, input: Pair<String, String>): Intent {
            val (fileName, mimeType) = input
            return Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mimeType)
                .putExtra(Intent.EXTRA_TITLE, fileName)
        }

        override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
            if (resultCode == Activity.RESULT_OK) intent?.data else null
    }

    private val saveLauncher: ActivityResultLauncher<Pair<String, String>> =
        activity.registerForActivityResult(CreateDocumentWithMime()) { uri ->
            pendingSaveDeferred?.complete(uri)
            pendingSaveDeferred = null
        }

    override suspend fun pickBinToOpen(): OpenedBinFile? = pickTagFileToOpen()

    override suspend fun pickTagFileToOpen(extensions: List<String>): OpenedBinFile? {
        val deferred = CompletableDeferred<Uri?>()
        pendingOpenDeferred?.cancel()
        pendingOpenDeferred = deferred
        withContext(Dispatchers.Main) {
            openLauncher.launch(arrayOf("application/octet-stream", "application/json", "text/plain", "*/*"))
        }
        val uri = deferred.await() ?: return null
        val bytes = withContext(Dispatchers.IO) {
            activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } ?: return null
        val name = queryDisplayName(uri) ?: "dump.bin"
        return OpenedBinFile(fileName = name, bytes = bytes)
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
    ): String? {
        val deferred = CompletableDeferred<Uri?>()
        pendingSaveDeferred?.cancel()
        pendingSaveDeferred = deferred
        val mimeType = when (extension.trimStart('.').lowercase()) {
            "json" -> "application/json"
            "txt", "hex" -> "text/plain"
            else -> "application/octet-stream"
        }
        withContext(Dispatchers.Main) {
            saveLauncher.launch(defaultFileName to mimeType)
        }
        val uri = deferred.await() ?: return null
        withContext(Dispatchers.IO) {
            activity.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: error("Cannot open output stream for $uri")
        }
        return queryDisplayName(uri) ?: defaultFileName
    }

    override fun loadSettings(): AppSettings {
        val raw = prefs.getString("settings_json", null) ?: return AppSettings()
        return runCatching {
            json.decodeFromString<AppSettings>(raw)
        }.getOrElse { AppSettings() }
    }

    override fun saveSettings(settings: AppSettings) {
        runCatching {
            val encoded = json.encodeToString(settings)
            prefs.edit { putString("settings_json", encoded) }
        }
    }

    override fun loadPinVault(): String? = prefs.getString("pin_vault_json", null)

    override fun savePinVault(payload: String) {
        runCatching {
            prefs.edit { putString("pin_vault_json", payload) }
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
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, url.toUri())
            activity.startActivity(intent)
        }
    }

    override suspend fun checkForUpdate(): AppUpdateInfo? = withContext(Dispatchers.IO) {
        if (!FlavorConfig.ENABLE_UPDATE_CHECKER) return@withContext null
        UpdateHttpClient.fetchLatestRelease(
            owner = AppVersion.GITHUB_OWNER,
            repo = AppVersion.GITHUB_REPO,
            currentVersion = currentAppVersion,
            platform = UpdateTargetPlatform.ANDROID,
        )
    }

    override suspend fun downloadUpdate(
        update: AppUpdateInfo,
        onProgress: (Float) -> Unit,
    ): String? {
        if (!FlavorConfig.ENABLE_UPDATE_CHECKER) return null
        openExternalUrl(update.preferredDownloadUrl)
        return null
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
}
