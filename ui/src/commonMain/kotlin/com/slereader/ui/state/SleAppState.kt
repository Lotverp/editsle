package com.slereader.ui.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.slereader.core.card.Sle4428Card
import com.slereader.core.controller.SessionState
import com.slereader.core.controller.SleSessionManager
import com.slereader.core.logging.InMemoryCardLogger
import com.slereader.core.logging.LogEntry
import com.slereader.core.model.CardException
import com.slereader.core.model.CardSnapshot
import com.slereader.core.model.CardType
import com.slereader.core.model.Page16
import com.slereader.core.protocol.ChipDataDecoder
import com.slereader.core.protocol.parseHexBytes
import com.slereader.core.protocol.toHexString
import com.slereader.core.reader.CardReader
import com.slereader.core.reader.MockCardReader
import com.slereader.core.reader.MockSle4442CardState
import com.slereader.core.reader.ReaderDevice
import com.slereader.core.storage.I18nCatalog
import com.slereader.core.storage.TagDiffCodec
import com.slereader.core.storage.TagDiffResult
import com.slereader.core.storage.TagDumpCodec
import com.slereader.core.storage.TagDumpFormat
import com.slereader.ui.platform.AppSettings
import com.slereader.ui.platform.AppThemeMode
import com.slereader.ui.platform.PlatformBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random

enum class SleTab {
    CARD,
    CHIP_INFO,
    PROTECTION,
    DIFF,
    LOG,
}

enum class ReaderBackendMode {
    HARDWARE_PCSC,
    MOCK_SANDBOX,
}

enum class SearchMode {
    HEX,
    ASCII,
}

enum class ReplaceMode {
    ASCII,
    HEX,
}

enum class ReplacePadMode(val label: String, val padByte: Byte?) {
    NONE("No Pad", null),
    ZERO("Pad 0x00", 0x00),
    SPACE("Pad Space", 0x20),
    FF("Pad 0xFF", 0xFF.toByte()),
}

class SleAppState(
    private val hardwareReader: CardReader?,
    private val catalog: I18nCatalog,
    val platform: PlatformBridge,
    private val scope: CoroutineScope,
    val logger: InMemoryCardLogger = InMemoryCardLogger(),
) {
    private val initialSettings = platform.loadSettings()

    init {
        val preferred = initialSettings.language.takeIf { it in catalog.availableLanguages }
            ?: "en".takeIf { it in catalog.availableLanguages }
            ?: catalog.availableLanguages.firstOrNull()
        if (preferred != null && preferred != catalog.currentLanguage) {
            catalog.setLanguage(preferred)
        }
    }

    var backendMode by mutableStateOf(
        if (platform.supportsReaderHardware && hardwareReader != null) {
            ReaderBackendMode.HARDWARE_PCSC
        } else {
            ReaderBackendMode.MOCK_SANDBOX
        },
    )
        private set

    private var sessionManager = createSessionManager(backendMode)
    private var sessionJob: Job? = null
    private var loggerJob: Job? = null
    private var pendingFullSync = false

    var sessionState by mutableStateOf(SessionState())
        private set

    var logs by mutableStateOf<List<LogEntry>>(emptyList())
        private set

    var selectedReader by mutableStateOf<ReaderDevice?>(null)
        private set

    var activeTab by mutableStateOf(SleTab.CARD)
    var themeMode by mutableStateOf(initialSettings.theme)
        private set
    var uiScale by mutableStateOf(initialSettings.uiScale.coerceIn(0.5f, 2.5f))
        private set

    val availableLanguages: List<String> get() = catalog.availableLanguages
    var currentLanguage by mutableStateOf(catalog.currentLanguage)
        private set

    var pscInput by mutableStateOf("FF FF FF")
    var selectedChipOverride by mutableStateOf<CardType?>(null)
        private set

    val detectedOrOverrideChipType: CardType?
        get() = sessionState.snapshot?.cardType?.takeIf { it != CardType.UNKNOWN }
            ?: sessionState.detectedType?.takeIf { it != CardType.UNKNOWN }
            ?: selectedChipOverride

    val effectiveCardType: CardType
        get() = detectedOrOverrideChipType ?: CardType.SLE4442

    var rangeAddressInput by mutableStateOf("0x20")
        private set
    var rangeLengthInput by mutableStateOf("6")
        private set

    // PIN Vault state
    private val vaultJson = Json { ignoreUnknownKeys = true }
    var savedPins by mutableStateOf<List<SavedPinEntry>>(loadInitialPins())
        private set
    var selectedPinId by mutableStateOf<String?>(null)
        private set
    var revealedPinIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var hasExistingVault by mutableStateOf(platform.loadPinVault() != null)
        private set
    var isVaultUnlocked by mutableStateOf(true)
        private set
    private var activeMasterPassword: String? = null
    private var pendingPostUnlockAction: (() -> Unit)? = null

    private fun loadInitialPins(): List<SavedPinEntry> {
        val raw = platform.loadPinVault() ?: return emptyList()
        return runCatching {
            vaultJson.decodeFromString<PinVaultPayload>(raw).entries
        }.getOrDefault(emptyList())
    }

    var showMasterPasswordDialog by mutableStateOf(false)
        private set
    var masterPasswordDialogIsSetup by mutableStateOf(false)
        private set
    var masterPasswordError by mutableStateOf<String?>(null)
        private set

    var showAddPinDialog by mutableStateOf(false)
        private set
    var editingPinId by mutableStateOf<String?>(null)
        private set
    var pendingDeletePin by mutableStateOf<SavedPinEntry?>(null)
        private set
    var deletePinConfirmStep by mutableStateOf(0)
        private set
    var addPinInitialLabel by mutableStateOf("")
        private set
    var addPinInitialCardType by mutableStateOf(CardType.SLE4442)
        private set
    var addPinInitialPscHex by mutableStateOf("FF FF FF")
        private set

    // Diff state
    var diffLeftName by mutableStateOf<String?>(null)
        private set
    var diffLeftSnapshot by mutableStateOf<CardSnapshot?>(null)
        private set
    var diffRightName by mutableStateOf<String?>(null)
        private set
    var diffRightSnapshot by mutableStateOf<CardSnapshot?>(null)
        private set
    var diffShowOnlyChanged by mutableStateOf(false)
        private set

    val diffResult: TagDiffResult?
        get() {
            val left = diffLeftSnapshot ?: return null
            val right = diffRightSnapshot ?: return null
            return TagDiffCodec.compute(
                leftName = diffLeftName ?: "File A",
                leftSnapshot = left,
                rightName = diffRightName ?: "File B",
                rightSnapshot = right,
            )
        }
    var editableMemory by mutableStateOf<ByteArray?>(null)
        private set

    var dirtyIndices by mutableStateOf<Set<Int>>(emptySet())
        private set

    var pendingProtectIndices by mutableStateOf<Set<Int>>(emptySet())
        private set

    var showProtectConfirmDialog by mutableStateOf(false)
    var showChangePscConfirmDialog by mutableStateOf(false)
    var showWriteConfirmDialog by mutableStateOf(false)
    var preWriteBackupSavedPath by mutableStateOf<String?>(null)
        private set
    var pendingNewPsc: ByteArray? = null
        private set

    private var pendingWriteFromFileSourceName: String? = null
    private var pendingWriteFromFileSourceMemory: ByteArray? = null
    var writeFromFileScope by mutableStateOf(DumpApplyScope.ALL_WRITABLE)
        private set
    internal var pendingWriteFromFilePlan by mutableStateOf<DumpApplyPlan?>(null)
        private set

    var searchQuery by mutableStateOf("")
        private set
    var searchMode by mutableStateOf(SearchMode.HEX)
        private set
    var searchCaseSensitive by mutableStateOf(false)
        private set
    var searchMatches by mutableStateOf<List<IntRange>>(emptyList())
        private set
    var activeSearchMatchIndex by mutableStateOf(-1)
        private set
    var searchFormatError by mutableStateOf(false)
        private set
    var searchFocusRequestCount by mutableStateOf(0)
        private set

    val activeSearchMatchRange: IntRange?
        get() = searchMatches.getOrNull(activeSearchMatchIndex)

    val searchMatchedIndices: Set<Int>
        get() = if (searchMatches.isEmpty()) {
            emptySet()
        } else {
            buildSet {
                for (range in searchMatches) {
                    for (i in range) add(i)
                }
            }
        }

    var selectedIndices by mutableStateOf<Set<Int>>(emptySet())
        private set
    var selectionAnchorIndex by mutableStateOf<Int?>(null)
        private set
    var rangeSelectMode by mutableStateOf(false)
    var replaceInput by mutableStateOf("")
    var replaceMode by mutableStateOf(ReplaceMode.ASCII)
    var replacePadMode by mutableStateOf(ReplacePadMode.NONE)

    var lastAttemptConfirmStep by mutableStateOf(0)
        private set
    var pendingLastAttemptPsc by mutableStateOf<ByteArray?>(null)
        private set

    var alertDialogTitle by mutableStateOf<String?>(null)
        private set
    var alertDialogMessage by mutableStateOf<String?>(null)
        private set

    // App Update state
    var availableUpdate by mutableStateOf<AppUpdateInfo?>(null)
        private set
    var showUpdateDialog by mutableStateOf(false)
        private set
    var isCheckingUpdates by mutableStateOf(false)
        private set
    var isDownloadingUpdate by mutableStateOf(false)
        private set
    var updateDownloadProgress by mutableStateOf(0f)
        private set
    var downloadedUpdatePath by mutableStateOf<String?>(null)
        private set
    var updateDownloadError by mutableStateOf<String?>(null)
        private set

    init {
        bindSessionFlows()
        if (platform.supportsReaderHardware) {
            refreshReaders()
        }
        if (platform.supportsAutoUpdateCheck) {
            checkForUpdates(manual = false)
        }
    }

    private fun createSessionManager(mode: ReaderBackendMode): SleSessionManager {
        val activeReader: CardReader? = when (mode) {
            ReaderBackendMode.HARDWARE_PCSC -> hardwareReader
            ReaderBackendMode.MOCK_SANDBOX -> MockCardReader(MockSle4442CardState())
        }
        return SleSessionManager(activeReader, logger)
    }

    private fun bindSessionFlows() {
        sessionJob?.cancel()
        loggerJob?.cancel()

        sessionJob = sessionManager.state
            .onEach { next ->
                val prevSnapshot = sessionState.snapshot
                sessionState = next
                if (next.readers.isNotEmpty() && selectedReader !in next.readers) {
                    selectedReader = next.readers.firstOrNull { it.isAcsPreferred } ?: next.readers.firstOrNull()
                } else if (next.readers.isEmpty()) {
                    selectedReader = null
                }
                val nextSnap = next.snapshot
                if (nextSnap != null && (nextSnap != prevSnapshot || pendingFullSync)) {
                    if (pendingFullSync) {
                        pendingFullSync = false
                        syncEditableFromSnapshot(nextSnap)
                    } else {
                        reconcileEditableWithSnapshot(prevSnapshot, nextSnap)
                    }
                } else if (nextSnap == null) {
                    pendingFullSync = false
                    editableMemory = null
                    dirtyIndices = emptySet()
                    pendingProtectIndices = emptySet()
                    clearSelection()
                    recomputeSearch()
                }
            }
            .launchIn(scope)

        var lastPersistedLogId = -1L
        loggerJob = logger.entries
            .onEach { entries ->
                logs = entries
                for (entry in entries) {
                    if (entry.id > lastPersistedLogId) {
                        val ts = platform.formatTimestamp(entry.timestampEpochMs)
                        platform.appendLogLine("[$ts] ${entry.message.trim()}")
                        lastPersistedLogId = entry.id
                    }
                }
            }
            .launchIn(scope)
    }

    private fun reconcileEditableWithSnapshot(prevSnapshot: CardSnapshot?, nextSnap: CardSnapshot) {
        val currentEdit = editableMemory
        if (
            prevSnapshot != null &&
            currentEdit != null &&
            prevSnapshot.cardType == nextSnap.cardType &&
            currentEdit.size == nextSnap.mainMemory.size &&
            dirtyIndices.isNotEmpty()
        ) {
            val merged = nextSnap.mainMemory.copyOf()
            for (idx in dirtyIndices) {
                val wasWrittenBySnapshot = nextSnap.mainMemory[idx] != prevSnapshot.mainMemory[idx]
                if (!wasWrittenBySnapshot && idx in merged.indices) {
                    merged[idx] = currentEdit[idx]
                }
            }
            editableMemory = merged
            dirtyIndices = MemoryEditorEngine.computeDirtyIndices(merged, nextSnap.mainMemory)
            recomputeSearch()
        } else {
            syncEditableFromSnapshot(nextSnap)
        }
    }

    private fun syncEditableFromSnapshot(snapshot: CardSnapshot) {
        val prevSize = editableMemory?.size
        editableMemory = snapshot.mainMemory.copyOf()
        dirtyIndices = emptySet()
        pendingProtectIndices = emptySet()
        if (snapshot.cardType.pscLengthBytes == 2 && (pscInput.isBlank() || pscInput == "FF FF FF")) {
            pscInput = "FF FF"
        } else if (snapshot.cardType.pscLengthBytes == 3 && (pscInput.isBlank() || pscInput == "FF FF")) {
            pscInput = "FF FF FF"
        }
        if (prevSize != snapshot.mainMemory.size) {
            clearSelection()
        } else {
            selectedIndices = selectedIndices.filterTo(mutableSetOf()) { it in snapshot.mainMemory.indices }
            if (selectionAnchorIndex != null && selectionAnchorIndex !in snapshot.mainMemory.indices) {
                selectionAnchorIndex = null
            }
        }
        recomputeSearch()
    }

    fun tr(key: String): String {
        currentLanguage
        return catalog.tr(key)
    }

    fun trOr(key: String, fallback: String): String {
        val resolved = tr(key)
        return if (resolved == key) fallback else resolved
    }

    fun requestSearchFocus() {
        activeTab = SleTab.CARD
        searchFocusRequestCount++
    }

    fun dismissAlert() {
        alertDialogTitle = null
        alertDialogMessage = null
    }

    fun switchBackendMode(mode: ReaderBackendMode) {
        if (mode == backendMode) return
        cancelPendingDialogs()
        scope.launch {
            runCatching { sessionManager.disconnect() }
            backendMode = mode
            sessionManager = createSessionManager(mode)
            bindSessionFlows()
            refreshReaders()
        }
    }

    fun refreshReaders(interactive: Boolean = false) {
        scope.launch {
            runCatching {
                val found = sessionManager.refreshReaders(interactive = interactive)
                val current = selectedReader
                selectedReader = if (current != null && current in found) {
                    current
                } else {
                    found.firstOrNull { it.isAcsPreferred } ?: found.firstOrNull()
                }
            }.onFailure { handleError(it) }
        }
    }

    fun selectReader(device: ReaderDevice) {
        if (!sessionState.isConnected && !sessionState.isBusy) {
            selectedReader = device
        }
    }

    fun selectAndConnectReader(device: ReaderDevice) {
        if (sessionState.isBusy) return
        selectedReader = device
        scope.launch {
            runCatching {
                sessionManager.connect(device)
                pendingFullSync = true
                sessionManager.readCard(selectedChipOverride)
            }.onFailure {
                pendingFullSync = false
                handleError(it, showModal = true)
            }
        }
    }

    fun setChipOverride(type: CardType?) {
        selectedChipOverride = type
        if (sessionState.isConnected && !sessionState.isBusy) {
            readCard()
        }
    }

    fun connectReader() {
        val target = selectedReader ?: sessionState.readers.firstOrNull()
        if (target == null) {
            logger.warn(tr("msg.no_readers"), "msg.no_readers")
            return
        }
        scope.launch {
            runCatching { sessionManager.connect(target) }
                .onFailure { handleError(it, showModal = true) }
        }
    }

    fun disconnectReader() {
        cancelPendingDialogs()
        scope.launch {
            runCatching {
                sessionManager.disconnect()
                pscInput = ""
            }.onFailure { handleError(it, showModal = true) }
        }
    }

    private fun isCardRemovedError(t: Throwable): Boolean {
        if (t is CardException && t.messageKey == "error.no_card_inserted") return true
        val msg = (t.message ?: "") + " " + (t.cause?.message ?: "")
        return "SCARD_W_REMOVED_CARD" in msg || "Card has been removed" in msg
    }

    fun readCard() {
        if (!sessionState.isConnected) {
            logger.warn(tr("msg.connect_reader_first"), "msg.connect_reader_first")
            return
        }
        cancelPendingDialogs()
        logger.info(tr("log.read_full"))
        scope.launch {
            pendingFullSync = true
            val reader = sessionState.connectedReader ?: selectedReader
            val firstAttempt = runCatching {
                sessionManager.readCard(selectedChipOverride)
                activeTab = SleTab.CARD
            }
            firstAttempt.onFailure { err ->
                if (isCardRemovedError(err) && reader != null) {
                    runCatching {
                        sessionManager.connect(reader)
                        sessionManager.readCard(selectedChipOverride)
                        activeTab = SleTab.CARD
                    }.onFailure { retryErr ->
                        pendingFullSync = false
                        runCatching { sessionManager.disconnect() }
                        handleError(retryErr, showModal = true)
                    }
                } else {
                    pendingFullSync = false
                    handleError(err, showModal = true)
                }
            }
        }
    }

    fun parseAddressInput(raw: String = rangeAddressInput): Int? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            when {
                trimmed.startsWith("0x", ignoreCase = true) -> trimmed.substring(2).toInt(16)
                trimmed.endsWith("h", ignoreCase = true) -> trimmed.dropLast(1).toInt(16)
                else -> trimmed.toInt(10)
            }
        } catch (_: NumberFormatException) {
            null
        }
    }

    fun parseLengthInput(raw: String = rangeLengthInput): Int? = raw.trim().toIntOrNull()?.takeIf { it > 0 }

    fun updateRangeAddressInput(value: String) {
        rangeAddressInput = value
        applyRangeInputsToSelection()
    }

    fun updateRangeLengthInput(value: String) {
        rangeLengthInput = value.filter { it.isDigit() }
        applyRangeInputsToSelection()
    }

    private fun applyRangeInputsToSelection() {
        val mem = editableMemory ?: sessionState.snapshot?.mainMemory ?: return
        val addr = parseAddressInput() ?: return
        val len = parseLengthInput() ?: return
        if (addr !in mem.indices) return
        val end = (addr + len - 1).coerceAtMost(mem.lastIndex)
        if (end >= addr) {
            selectedIndices = (addr..end).toSet()
            selectionAnchorIndex = addr
        }
    }

    private fun syncRangeInputsFromSelection() {
        if (selectedIndices.isEmpty()) return
        val minIdx = selectedIndices.minOrNull() ?: return
        val maxIdx = selectedIndices.maxOrNull() ?: return
        rangeAddressInput = "0x" + minIdx.toString(16).uppercase().padStart(2, '0')
        rangeLengthInput = (maxIdx - minIdx + 1).toString()
    }

    fun readRangeOrCard() {
        if (!sessionState.isConnected) {
            if (selectedReader != null || sessionState.readers.isNotEmpty()) {
                val target = selectedReader ?: sessionState.readers.firstOrNull()
                if (target != null) {
                    selectAndConnectReader(target)
                    return
                }
            }
            logger.warn(tr("msg.connect_reader_first"), "msg.connect_reader_first")
            return
        }
        val snap = sessionState.snapshot
        if (snap == null) {
            val target = sessionState.connectedReader ?: selectedReader
            if (target != null) {
                selectAndConnectReader(target)
            } else {
                readCard()
            }
            return
        }
        val addr = parseAddressInput()
        val len = parseLengthInput()
        if (addr == null || len == null || addr < 0 || addr + len > snap.mainMemory.size) {
            alertDialogTitle = tr("msg.warning")
            alertDialogMessage = tr("error.invalid_address")
            return
        }
        scope.launch {
            runCatching {
                val bytes = sessionManager.readRange(addr, len)
                val current = editableMemory?.copyOf() ?: snap.mainMemory.copyOf()
                for (i in bytes.indices) {
                    if (addr + i < current.size) {
                        current[addr + i] = bytes[i]
                    }
                }
                editableMemory = current
                dirtyIndices = dirtyIndices - (addr until (addr + bytes.size)).toSet()
                selectedIndices = (addr until (addr + bytes.size)).toSet()
                selectionAnchorIndex = addr
                val addrHex = addr.toString(16).uppercase().padStart(2, '0')
                logger.info(
                    trOr("log.read_range_summary", "Read %d bytes @ 0x%s")
                        .replace("%d", bytes.size.toString())
                        .replace("%s", addrHex),
                )
            }.onFailure { err ->
                val reader = sessionState.connectedReader ?: selectedReader
                if (isCardRemovedError(err) && reader != null) {
                    pendingFullSync = true
                    runCatching {
                        sessionManager.connect(reader)
                        sessionManager.readCard(selectedChipOverride)
                        activeTab = SleTab.CARD
                    }.onFailure { retryErr ->
                        pendingFullSync = false
                        runCatching { sessionManager.disconnect() }
                        handleError(retryErr, showModal = true)
                    }
                } else {
                    handleError(err, showModal = true)
                }
            }
        }
    }

    fun writeRangeOrChanges() {
        val snap = sessionState.snapshot
        if (!sessionState.isConnected || snap == null) {
            logger.warn(tr("msg.no_card_loaded"), "msg.no_card_loaded")
            return
        }
        if (dirtyIndices.isNotEmpty()) {
            requestWriteChanges()
            return
        }
        if (!snap.isAuthenticated) {
            logger.warn(tr("msg.psc_required"), "msg.psc_required")
            return
        }
        val addr = parseAddressInput()
        val len = parseLengthInput()
        if (addr == null || len == null || addr < 0 || addr + len > snap.mainMemory.size) {
            logger.warn(tr("msg.no_changes"), "msg.no_changes")
            return
        }
        val mem = editableMemory ?: snap.mainMemory
        val slice = mem.copyOfRange(addr, addr + len)
        scope.launch {
            runCatching {
                sessionManager.writeBytes(addr, slice)
                val addrHex = addr.toString(16).uppercase().padStart(2, '0')
                logger.info(
                    trOr("log.write_range_summary", "Written %d bytes @ 0x%s")
                        .replace("%d", slice.size.toString())
                        .replace("%s", addrHex),
                )
            }.onFailure { handleError(it, prefixKey = "msg.error_write", showModal = true) }
        }
    }

    fun pscByteAt(index: Int): String {
        val expectedBytes = effectiveCardType.pscLengthBytes ?: 3
        if (index !in 0 until expectedBytes) return ""
        val raw = pscInput
        val slots = if (' ' !in raw.trim() && raw.trim().length >= expectedBytes * 2) {
            val compact = raw.trim()
            (0 until expectedBytes).map { i -> compact.substring(i * 2, i * 2 + 2) }
        } else {
            raw.split(' ')
        }
        return slots.getOrNull(index)?.uppercase()?.take(2) ?: ""
    }

    fun updatePscByte(index: Int, rawHex: String) {
        val expectedBytes = effectiveCardType.pscLengthBytes ?: 3
        if (index !in 0 until expectedBytes) return
        val clean = rawHex.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(2)
        val current = MutableList(expectedBytes) { i -> pscByteAt(i) }
        current[index] = clean
        pscInput = current.joinToString(" ")
    }

    fun parsePscInput(): ByteArray? {
        val snap = sessionState.snapshot ?: run {
            logger.warn(tr("msg.no_card_loaded"), "msg.no_card_loaded")
            return null
        }
        val expectedBytes = snap.cardType.pscLengthBytes ?: 3
        val defaultHex = if (expectedBytes == 3) "FF FF FF" else "FF FF"
        val bytes = try {
            pscInput.parseHexBytes()
        } catch (_: Throwable) {
            alertDialogTitle = tr("msg.warning")
            alertDialogMessage = tr("msg.psc_invalid_format")
            pscInput = defaultHex
            return null
        }
        if (bytes.size != expectedBytes) {
            alertDialogTitle = tr("msg.warning")
            alertDialogMessage = tr("msg.psc_invalid_format")
            pscInput = defaultHex
            return null
        }
        pscInput = bytes.toHexString(" ")
        return bytes
    }

    fun authenticatePsc() {
        val psc = parsePscInput() ?: return
        val snap = sessionState.snapshot
        if (snap != null && !snap.isAuthenticated && snap.securityMemory?.attemptsRemaining == 1) {
            pendingLastAttemptPsc = psc
            lastAttemptConfirmStep = 1
            return
        }
        executeAuthenticatePsc(psc)
    }

    fun confirmLastAttemptStep1() {
        if (lastAttemptConfirmStep == 1 && pendingLastAttemptPsc != null) {
            lastAttemptConfirmStep = 2
        }
    }

    fun confirmLastAttemptStep2() {
        val psc = pendingLastAttemptPsc ?: return
        if (lastAttemptConfirmStep != 2) return
        lastAttemptConfirmStep = 0
        pendingLastAttemptPsc = null
        executeAuthenticatePsc(psc)
    }

    fun cancelLastAttemptConfirmation() {
        lastAttemptConfirmStep = 0
        pendingLastAttemptPsc = null
    }

    private fun cancelPendingDialogs() {
        cancelLastAttemptConfirmation()
        showProtectConfirmDialog = false
        showChangePscConfirmDialog = false
        showWriteConfirmDialog = false
        preWriteBackupSavedPath = null
        pendingNewPsc = null
        pendingWriteFromFilePlan = null
        pendingWriteFromFileSourceName = null
        pendingWriteFromFileSourceMemory = null
        cancelDeleteSavedPin()
    }

    private fun executeAuthenticatePsc(psc: ByteArray) {
        scope.launch {
            runCatching {
                sessionManager.authenticate(psc)
                logger.info(tr("msg.psc_ok"), "msg.psc_ok")
                markMatchingSavedPinUsed(psc.toHexString(" "))
            }.onFailure { handleError(it, prefixKey = "msg.error_auth", showModal = true) }
        }
    }

    private fun markMatchingSavedPinUsed(pscHex: String) {
        if (!isVaultUnlocked) return
        val now = platform.currentTimeMillis().takeIf { it > 0L } ?: return
        val normalized = pscHex.trim().uppercase()
        var changed = false
        val updated = savedPins.map { entry ->
            if (entry.id == selectedPinId || entry.pscHex.trim().uppercase() == normalized) {
                changed = true
                entry.copy(lastUsedEpochMs = now)
            } else {
                entry
            }
        }
        if (changed) {
            savedPins = updated
            persistVault()
        }
    }

    fun requestUnlockOrSetupVault(onUnlocked: (() -> Unit)? = null) {
        if (isVaultUnlocked) {
            onUnlocked?.invoke()
            return
        }
        pendingPostUnlockAction = onUnlocked
        masterPasswordDialogIsSetup = !hasExistingVault
        masterPasswordError = null
        showMasterPasswordDialog = true
    }

    fun dismissMasterPasswordDialog() {
        showMasterPasswordDialog = false
        masterPasswordError = null
        pendingPostUnlockAction = null
    }

    fun submitMasterPassword(password: String, confirmPassword: String? = null): Boolean {
        if (password.isEmpty()) {
            masterPasswordError = trOr("msg.master_password_empty", "Inserisci la password master.")
            return false
        }
        if (masterPasswordDialogIsSetup) {
            if (confirmPassword != null && password != confirmPassword) {
                masterPasswordError = trOr("msg.master_password_mismatch", "Le password non coincidono.")
                return false
            }
            activeMasterPassword = password
            savedPins = emptyList()
            isVaultUnlocked = true
            hasExistingVault = true
            persistVault()
        } else {
            val encrypted = platform.loadPinVault()
            if (encrypted == null) {
                activeMasterPassword = password
                savedPins = emptyList()
                isVaultUnlocked = true
                hasExistingVault = false
            } else {
                val decoded = runCatching {
                    val plain = PinVaultCrypto.decrypt(encrypted, password)
                    vaultJson.decodeFromString<PinVaultPayload>(plain).entries
                }.getOrNull()
                if (decoded == null) {
                    masterPasswordError = trOr("msg.master_password_wrong", "Password master errata.")
                    return false
                }
                activeMasterPassword = password
                savedPins = decoded
                isVaultUnlocked = true
            }
        }
        showMasterPasswordDialog = false
        masterPasswordError = null
        val action = pendingPostUnlockAction
        pendingPostUnlockAction = null
        action?.invoke()
        return true
    }

    fun openAddPinDialog(prefillFromCurrentPsc: Boolean = false) {
        editingPinId = null
        addPinInitialLabel = ""
        addPinInitialCardType = effectiveCardType
        val visiblePsc = sessionState.snapshot?.securityMemory
            ?.takeIf { it.isPscVisible && it.rawPscBytes.isNotEmpty() }
            ?.rawPscBytes
            ?.toHexString(" ")
        addPinInitialPscHex = if (prefillFromCurrentPsc) {
            pscInput.takeIf { it.isNotBlank() }
                ?: visiblePsc
                ?: if (effectiveCardType.pscLengthBytes == 2) "FF FF" else "FF FF FF"
        } else {
            if (effectiveCardType.pscLengthBytes == 2) "FF FF" else "FF FF FF"
        }
        showAddPinDialog = true
    }

    fun openEditPinDialog(entry: SavedPinEntry) {
        editingPinId = entry.id
        addPinInitialLabel = entry.label
        addPinInitialCardType = entry.cardType
        addPinInitialPscHex = entry.pscHex
        showAddPinDialog = true
    }

    fun dismissAddPinDialog() {
        showAddPinDialog = false
        editingPinId = null
    }

    fun saveNewPin(label: String, cardType: CardType, pscHex: String) {
        val trimmedLabel = label.trim()
        if (trimmedLabel.isEmpty()) return
        val expectedBytes = cardType.pscLengthBytes ?: 3
        val parsed = runCatching { pscHex.parseHexBytes() }.getOrNull()
        if (parsed == null || parsed.size != expectedBytes) {
            alertDialogTitle = tr("msg.warning")
            alertDialogMessage = tr("msg.psc_invalid_format")
            return
        }
        val normalizedHex = parsed.toHexString(" ")
        val editId = editingPinId
        if (editId != null) {
            savedPins = savedPins.map { existing ->
                if (existing.id == editId) {
                    existing.copy(
                        label = trimmedLabel,
                        cardType = cardType,
                        pscHex = normalizedHex,
                    )
                } else {
                    existing
                }
            }
            if (selectedPinId == editId) {
                pscInput = normalizedHex
            }
            editingPinId = null
            showAddPinDialog = false
            persistVault()
            logger.info(trOr("log.pin_saved_vault", "PIN updated in vault: $trimmedLabel"))
        } else {
            val now = platform.currentTimeMillis().takeIf { it > 0L }
            val newId = "pin_${Random.nextLong().toULong().toString(16)}"
            val entry = SavedPinEntry(
                id = newId,
                label = trimmedLabel,
                cardType = cardType,
                pscHex = normalizedHex,
                lastUsedEpochMs = now,
            )
            savedPins = listOf(entry) + savedPins
            selectedPinId = entry.id
            showAddPinDialog = false
            persistVault()
            logger.info(trOr("log.pin_saved_vault", "PIN saved to vault: $trimmedLabel"))
        }
    }

    fun requestDeleteSavedPin(entry: SavedPinEntry) {
        pendingDeletePin = entry
        deletePinConfirmStep = 1
    }

    fun confirmDeletePinStep1() {
        if (deletePinConfirmStep == 1 && pendingDeletePin != null) {
            deletePinConfirmStep = 2
        }
    }

    fun confirmDeletePinStep2() {
        val entry = pendingDeletePin ?: return
        if (deletePinConfirmStep != 2) return
        deletePinConfirmStep = 0
        pendingDeletePin = null
        deleteSavedPin(entry.id)
    }

    fun cancelDeleteSavedPin() {
        deletePinConfirmStep = 0
        pendingDeletePin = null
    }

    fun deleteSavedPin(id: String) {
        savedPins = savedPins.filterNot { it.id == id }
        if (selectedPinId == id) selectedPinId = null
        revealedPinIds = revealedPinIds - id
        persistVault()
    }

    fun selectSavedPin(entry: SavedPinEntry) {
        selectedPinId = entry.id
        pscInput = entry.pscHex
        val now = platform.currentTimeMillis().takeIf { it > 0L }
        if (now != null && isVaultUnlocked) {
            savedPins = savedPins.map {
                if (it.id == entry.id) it.copy(lastUsedEpochMs = now) else it
            }
            persistVault()
        }
    }

    fun useSavedPin(entry: SavedPinEntry) {
        selectSavedPin(entry)
        val snap = sessionState.snapshot
        if (sessionState.isConnected && snap != null && snap.atr != null && !snap.isAuthenticated && !sessionState.isBusy) {
            authenticatePsc()
        }
    }

    fun togglePinVisibility(id: String) {
        revealedPinIds = if (id in revealedPinIds) revealedPinIds - id else revealedPinIds + id
    }

    fun formatPinLastUsed(epochMs: Long?): String {
        if (epochMs == null) return trOr("label.last_used_never", "Last used: never")
        val dateText = platform.formatShortDate(epochMs, trOr("label.today", "today"))
        return "${trOr("label.last_used_prefix", "Last used")}: $dateText"
    }

    private fun persistVault() {
        runCatching {
            val payloadJson = vaultJson.encodeToString(PinVaultPayload(entries = savedPins))
            val password = activeMasterPassword
            val stored = if (password != null) PinVaultCrypto.encrypt(payloadJson, password) else payloadJson
            platform.savePinVault(stored)
            hasExistingVault = true
        }.onFailure { err ->
            handleError(err, showModal = true)
        }
    }

    fun obtainPscSafe() {
        scope.launch {
            runCatching {
                val sm = sessionManager.recoverPscSafe()
                val hex = sm.rawPscBytes.toHexString(" ")
                pscInput = hex
                logger.info("${tr("msg.psc_found")}: $hex")
            }.onFailure { handleError(it, prefixKey = "msg.error_psc", showModal = true) }
        }
    }

    fun requestChangePsc() {
        val newPsc = parsePscInput() ?: return
        if (!sessionState.isAuthenticated) {
            alertDialogTitle = tr("msg.error")
            alertDialogMessage = tr("msg.psc_required")
            return
        }
        pendingNewPsc = newPsc
        showChangePscConfirmDialog = true
    }

    fun confirmChangePsc() {
        val newPsc = pendingNewPsc ?: return
        showChangePscConfirmDialog = false
        pendingNewPsc = null
        scope.launch {
            runCatching {
                sessionManager.changePsc(newPsc)
                logger.info(tr("msg.psc_change_success"))
            }.onFailure { handleError(it, prefixKey = "log.change_psc_fail", showModal = true) }
        }
    }

    fun cancelChangePsc() {
        showChangePscConfirmDialog = false
        pendingNewPsc = null
    }

    fun isSecurityAreaAddress(index: Int): Boolean {
        val snap = sessionState.snapshot ?: return false
        return snap.cardType == CardType.SLE4428 && index >= Sle4428Card.SECURITY_AREA_START
    }

    fun isByteEditable(index: Int): Boolean {
        val snap = sessionState.snapshot ?: return false
        val current = editableMemory ?: return false
        if (index !in current.indices) return false
        if (snap.protectionMap?.isProtected(index) == true) return false
        return !isSecurityAreaAddress(index)
    }

    fun updateByteHex(index: Int, hexValue: String) {
        val current = editableMemory ?: return
        val snap = sessionState.snapshot ?: return
        if (!isByteEditable(index)) return

        val parsed = hexValue.trim().toIntOrNull(16) ?: return
        if (parsed !in 0..0xFF) return

        val updated = current.copyOf()
        updated[index] = parsed.toByte()
        editableMemory = updated
        dirtyIndices = MemoryEditorEngine.computeDirtyIndices(updated, snap.mainMemory)
        recomputeSearch()
    }

    fun updateSearchQuery(query: String) {
        searchQuery = query
        recomputeSearch(resetActiveToFirst = true)
    }

    fun updateSearchMode(mode: SearchMode) {
        if (searchMode == mode) return
        searchMode = mode
        recomputeSearch(resetActiveToFirst = true)
    }

    fun toggleSearchCaseSensitive() {
        searchCaseSensitive = !searchCaseSensitive
        recomputeSearch(resetActiveToFirst = true)
    }

    fun clearSearch() {
        searchQuery = ""
        searchMatches = emptyList()
        activeSearchMatchIndex = -1
        searchFormatError = false
    }

    fun nextSearchMatch() {
        if (searchMatches.isEmpty()) return
        activeSearchMatchIndex = (activeSearchMatchIndex + 1).mod(searchMatches.size)
    }

    fun prevSearchMatch() {
        if (searchMatches.isEmpty()) return
        activeSearchMatchIndex = (activeSearchMatchIndex - 1).mod(searchMatches.size)
    }

    fun selectActiveSearchMatch() {
        val range = activeSearchMatchRange ?: return
        selectRange(range)
    }

    private fun recomputeSearch(resetActiveToFirst: Boolean = false) {
        val memory = editableMemory ?: sessionState.snapshot?.mainMemory
        if (memory == null || searchQuery.isEmpty()) {
            searchMatches = emptyList()
            activeSearchMatchIndex = -1
            searchFormatError = false
            return
        }
        val result = MemoryEditorEngine.search(
            memory = memory,
            query = searchQuery,
            mode = searchMode,
            caseSensitive = searchCaseSensitive,
        )
        searchFormatError = result.formatError
        searchMatches = result.matches
        activeSearchMatchIndex = when {
            result.matches.isEmpty() -> -1
            resetActiveToFirst || activeSearchMatchIndex !in result.matches.indices -> 0
            else -> activeSearchMatchIndex
        }
    }

    fun selectSingleCell(index: Int) {
        val mem = editableMemory ?: sessionState.snapshot?.mainMemory ?: return
        if (index !in mem.indices) return
        selectedIndices = setOf(index)
        selectionAnchorIndex = index
        syncRangeInputsFromSelection()
    }

    fun selectRangeTo(index: Int) {
        val mem = editableMemory ?: sessionState.snapshot?.mainMemory ?: return
        if (index !in mem.indices) return
        val anchor = selectionAnchorIndex?.takeIf { it in mem.indices } ?: index
        selectionAnchorIndex = anchor
        selectedIndices = (minOf(anchor, index)..maxOf(anchor, index)).toSet()
        syncRangeInputsFromSelection()
    }

    fun toggleCellSelection(index: Int) {
        val mem = editableMemory ?: sessionState.snapshot?.mainMemory ?: return
        if (index !in mem.indices) return
        selectedIndices = if (index in selectedIndices) selectedIndices - index else selectedIndices + index
        selectionAnchorIndex = index
        syncRangeInputsFromSelection()
    }

    fun selectRange(range: IntRange) {
        val mem = editableMemory ?: sessionState.snapshot?.mainMemory ?: return
        val start = range.first.coerceAtLeast(0)
        val end = range.last.coerceAtMost(mem.lastIndex)
        if (start > end) return
        selectedIndices = (start..end).toSet()
        selectionAnchorIndex = start
        syncRangeInputsFromSelection()
    }

    fun clearSelection() {
        selectedIndices = emptySet()
        selectionAnchorIndex = null
    }

    fun selectionSummary(): String = MemoryEditorEngine.formatAddressRanges(selectedIndices)

    fun applyReplaceToSelection(repeatFill: Boolean = false): Int {
        val current = editableMemory ?: return 0
        val snap = sessionState.snapshot ?: return 0
        val orderedSelection = selectedIndices.filter { it in current.indices }.sorted()
        if (orderedSelection.isEmpty()) return 0

        val writableTargets = orderedSelection.filter(::isByteEditable)
        val skippedProtected = orderedSelection.size - writableTargets.size
        if (writableTargets.isEmpty()) {
            alertDialogTitle = tr("msg.warning")
            alertDialogMessage = tr("log.write_protected")
            return 0
        }

        val payload = when (replaceMode) {
            ReplaceMode.ASCII -> replaceInput.encodeToByteArray()
            ReplaceMode.HEX -> MemoryEditorEngine.parseFlexibleHexBytes(replaceInput) ?: run {
                alertDialogTitle = tr("msg.warning")
                alertDialogMessage = trOr("msg.invalid_hex_replace", "Invalid HEX replacement format.")
                return 0
            }
        }

        val padByte = replacePadMode.padByte
        if (payload.isEmpty() && padByte == null) return 0

        val outcome = MemoryEditorEngine.applyReplace(
            memory = current,
            targets = writableTargets,
            payload = payload,
            padByte = padByte,
            repeatFill = repeatFill,
        )
        editableMemory = outcome.updatedMemory
        dirtyIndices = MemoryEditorEngine.computeDirtyIndices(outcome.updatedMemory, snap.mainMemory)
        recomputeSearch()

        val protNote = if (skippedProtected > 0) " ($skippedProtected protected skipped)" else ""
        val rangeStr = MemoryEditorEngine.formatAddressRanges(writableTargets.toSet())
        logger.info("Updated ${outcome.writtenCount} selected cell(s) [$rangeStr]$protNote")
        return outcome.writtenCount
    }

    fun dirtySummaryRanges(): String = MemoryEditorEngine.formatAddressRanges(dirtyIndices)

    fun dirtyChangeLines(): List<String> {
        val original = sessionState.snapshot?.mainMemory ?: return emptyList()
        val edited = editableMemory ?: return emptyList()
        return MemoryEditorEngine.formatDirtyLines(dirtyIndices, original, edited)
    }

    fun requestWriteChanges() {
        if (editableMemory == null) return
        if (dirtyIndices.isEmpty()) {
            logger.info(tr("msg.no_changes"), "msg.no_changes")
            alertDialogTitle = tr("msg.information")
            alertDialogMessage = tr("msg.no_changes")
            return
        }
        if (!sessionState.isAuthenticated) {
            alertDialogTitle = tr("msg.error")
            alertDialogMessage = tr("msg.psc_required")
            return
        }
        preWriteBackupSavedPath = null
        showWriteConfirmDialog = true
    }

    fun confirmWriteChanges() {
        showWriteConfirmDialog = false
        preWriteBackupSavedPath = null
        writeChanges()
    }

    fun cancelWriteChanges() {
        showWriteConfirmDialog = false
        preWriteBackupSavedPath = null
    }

    fun requestWriteFromFile() {
        val snap = sessionState.snapshot
        if (!sessionState.isConnected || snap == null || snap.atr == null) {
            logger.warn(tr("msg.no_card_loaded"), "msg.no_card_loaded")
            alertDialogTitle = tr("msg.warning")
            alertDialogMessage = tr("msg.no_card_loaded")
            return
        }
        if (!snap.isAuthenticated) {
            logger.warn(tr("msg.psc_required"), "msg.psc_required")
            alertDialogTitle = tr("msg.warning")
            alertDialogMessage = tr("msg.psc_required")
            return
        }
        scope.launch {
            runCatching {
                val opened = platform.pickTagFileToOpen(listOf("bin", "hex", "json", "txt")) ?: return@launch
                val sourceSnap = TagDumpCodec.import(opened.fileName, opened.bytes)
                if (sourceSnap.mainMemory.size != snap.mainMemory.size) {
                    alertDialogTitle = tr("msg.error")
                    alertDialogMessage = trOr(
                        "msg.dump_size_mismatch",
                        "File size (%d B) does not match target card size (%d B).",
                    ).replaceFirst("%d", sourceSnap.mainMemory.size.toString())
                        .replaceFirst("%d", snap.mainMemory.size.toString())
                    return@launch
                }
                pendingWriteFromFileSourceName = opened.fileName
                pendingWriteFromFileSourceMemory = sourceSnap.mainMemory.copyOf()
                writeFromFileScope = DumpApplyScope.ALL_WRITABLE
                preWriteBackupSavedPath = null
                rebuildWriteFromFilePlan()
            }.onFailure { handleError(it, showModal = true) }
        }
    }

    fun updateWriteFromFileScope(scopeMode: DumpApplyScope) {
        writeFromFileScope = scopeMode
        rebuildWriteFromFilePlan()
    }

    private fun rebuildWriteFromFilePlan() {
        val snap = sessionState.snapshot ?: return
        val fileName = pendingWriteFromFileSourceName ?: return
        val srcMem = pendingWriteFromFileSourceMemory ?: return
        pendingWriteFromFilePlan = MemoryEditorEngine.buildDumpApplyPlan(
            sourceFileName = fileName,
            sourceMemory = srcMem,
            targetMemory = snap.mainMemory,
            scope = writeFromFileScope,
            is2WireFamily = snap.cardType.is2WireFamily,
            isAddressWritable = { idx ->
                snap.protectionMap?.isProtected(idx) != true && !isSecurityAreaAddress(idx)
            },
        )
    }

    fun stageWriteFromFileToEditor() {
        val plan = pendingWriteFromFilePlan ?: return
        val snap = sessionState.snapshot ?: return
        editableMemory = plan.previewMemory.copyOf()
        dirtyIndices = MemoryEditorEngine.computeDirtyIndices(plan.previewMemory, snap.mainMemory)
        recomputeSearch()
        logger.info("Staged ${plan.writeCount} byte(s) from ${plan.sourceFileName} in editor")
        cancelWriteFromFile()
    }

    fun confirmWriteFromFile() {
        val plan = pendingWriteFromFilePlan ?: return
        if (plan.writeCount == 0) {
            cancelWriteFromFile()
            logger.info(tr("msg.no_changes"), "msg.no_changes")
            return
        }
        val fileName = plan.sourceFileName
        val writeCount = plan.writeCount
        val writeRanges = plan.writeRangesSummary
        val skippedCount = plan.skippedCount
        val skippedRanges = plan.skippedRangesSummary
        val targetMemory = plan.previewMemory.copyOf()

        cancelWriteFromFile()
        scope.launch {
            runCatching {
                sessionManager.writeChanges(targetMemory)
                logger.info("Written $writeCount byte(s) from $fileName [$writeRanges]")
                if (skippedCount > 0) {
                    logger.warn("Skipped $skippedCount locked/excluded byte(s) [$skippedRanges]")
                }
            }.onFailure { handleError(it, prefixKey = "msg.error_write", showModal = true) }
        }
    }

    fun cancelWriteFromFile() {
        pendingWriteFromFilePlan = null
        pendingWriteFromFileSourceName = null
        pendingWriteFromFileSourceMemory = null
        preWriteBackupSavedPath = null
    }

    fun dumpPreWriteBackup(format: TagDumpFormat = TagDumpFormat.BIN) {
        val snap = sessionState.snapshot
        if (snap == null) {
            logger.warn(tr("msg.no_memory_export"), "msg.no_memory_export")
            return
        }
        scope.launch {
            runCatching {
                val bytes = sessionManager.exportTagDump(format)
                val defaultName = "${snap.cardType.displayName.lowercase()}_backup_pre_write.${format.extension}"
                val savedPath = platform.pickFileToSave(
                    defaultFileName = defaultName,
                    extension = format.extension,
                    dialogTitle = "Pre-Write Backup Dump (${format.label})",
                    bytes = bytes,
                )
                if (savedPath != null) {
                    preWriteBackupSavedPath = savedPath
                    logger.info("${tr("msg.export_ok")} (Pre-write ${format.extension.uppercase()}): $savedPath", "msg.export_ok")
                }
            }.onFailure { handleError(it, showModal = true) }
        }
    }

    fun writeChanges() {
        val edited = editableMemory ?: return
        if (dirtyIndices.isEmpty()) {
            logger.info(tr("msg.no_changes"), "msg.no_changes")
            return
        }
        scope.launch {
            runCatching {
                sessionManager.writeChanges(edited)
                logger.info(tr("msg.write_ok"), "msg.write_ok")
            }.onFailure { handleError(it, prefixKey = "msg.error_write", showModal = true) }
        }
    }

    fun writeSinglePage(addrFrom: Int) {
        val edited = editableMemory ?: return
        if (addrFrom < 0 || addrFrom + Page16.PAGE_SIZE > edited.size) return
        val page = Page16(
            addrFrom = addrFrom,
            bytes = edited.copyOfRange(addrFrom, addrFrom + Page16.PAGE_SIZE),
            dirty = true,
        )
        scope.launch {
            runCatching {
                sessionManager.writePage(page)
                logger.info(tr("msg.write_ok"), "msg.write_ok")
            }.onFailure { handleError(it, prefixKey = "msg.error_write", showModal = true) }
        }
    }

    fun togglePendingProtection(bitIndex: Int) {
        val pm = sessionState.snapshot?.protectionMap ?: return
        if (bitIndex !in 0 until pm.size || pm.isProtected(bitIndex)) return
        if (isSecurityAreaAddress(bitIndex)) {
            alertDialogTitle = tr("msg.error")
            alertDialogMessage = tr("error.invalid_address")
            return
        }
        pendingProtectIndices = if (bitIndex in pendingProtectIndices) {
            pendingProtectIndices - bitIndex
        } else {
            pendingProtectIndices + bitIndex
        }
    }

    fun requestProtectBits() {
        if (!sessionState.isAuthenticated) {
            alertDialogTitle = tr("msg.error")
            alertDialogMessage = tr("msg.psc_required")
            return
        }
        if (pendingProtectIndices.isEmpty()) {
            alertDialogTitle = tr("msg.information")
            alertDialogMessage = tr("msg.no_protection_changes")
            return
        }
        showProtectConfirmDialog = true
    }

    fun confirmProtectBits() {
        val targets = pendingProtectIndices.sorted()
        showProtectConfirmDialog = false
        if (targets.isEmpty()) return
        scope.launch {
            runCatching {
                sessionManager.protectBytes(targets, confirmed = true)
                pendingProtectIndices = emptySet()
                logger.info(tr("log.protection_written_ok"), "log.protection_written_ok")
            }.onFailure { handleError(it, prefixKey = "log.error_writing_protection", showModal = true) }
        }
    }

    fun cancelProtectBits() {
        showProtectConfirmDialog = false
    }

    fun reloadProtectionMap() {
        if (!sessionState.isConnected) return
        scope.launch {
            runCatching {
                if (sessionState.snapshot?.atr != null) {
                    sessionManager.reloadProtectionMap()
                    pendingProtectIndices = emptySet()
                } else {
                    pendingFullSync = true
                    sessionManager.readCard(sessionState.detectedType)
                }
            }.onFailure {
                pendingFullSync = false
                handleError(it, showModal = true)
            }
        }
    }

    fun importBin() {
        importTagDump(listOf("bin", "hex", "json", "txt"))
    }

    fun importTagDump(extensions: List<String> = listOf("bin", "hex", "json", "txt")) {
        scope.launch {
            runCatching {
                val opened = platform.pickTagFileToOpen(extensions) ?: return@launch
                pendingFullSync = true
                sessionManager.loadTagDumpViewer(opened.fileName, opened.bytes)
                activeTab = SleTab.CARD
            }.onFailure {
                pendingFullSync = false
                handleError(it, showModal = true)
            }
        }
    }

    fun exportBin() {
        dumpTag(TagDumpFormat.BIN)
    }

    fun toggleDiffOnlyChanged() {
        diffShowOnlyChanged = !diffShowOnlyChanged
    }

    fun clearDiffSlot(slot: Int) {
        if (slot == 0) {
            diffLeftName = null
            diffLeftSnapshot = null
        } else {
            diffRightName = null
            diffRightSnapshot = null
        }
    }

    fun useCurrentMemoryAsDiff(slot: Int) {
        val snap = sessionState.snapshot ?: return
        val mem = editableMemory ?: snap.mainMemory
        val effectiveSnap = if (mem.contentEquals(snap.mainMemory)) {
            snap
        } else {
            snap.copy(mainMemory = mem.copyOf())
        }
        val label = "${snap.cardType.displayName} (Current)"
        if (slot == 0) {
            diffLeftName = label
            diffLeftSnapshot = effectiveSnap
        } else {
            diffRightName = label
            diffRightSnapshot = effectiveSnap
        }
    }

    fun loadDiffFile(slot: Int) {
        scope.launch {
            runCatching {
                val opened = platform.pickTagFileToOpen(listOf("bin", "hex", "json", "txt")) ?: return@launch
                val snap = TagDumpCodec.import(opened.fileName, opened.bytes)
                if (slot == 0) {
                    diffLeftName = opened.fileName
                    diffLeftSnapshot = snap
                } else {
                    diffRightName = opened.fileName
                    diffRightSnapshot = snap
                }
                logger.info("Diff ${if (slot == 0) "A" else "B"} loaded: ${opened.fileName} (${snap.mainMemory.size} B)")
            }.onFailure { handleError(it, showModal = true) }
        }
    }

    fun dumpTag(format: TagDumpFormat) {
        val snap = sessionState.snapshot
        if (snap == null) {
            logger.warn(tr("msg.no_memory_export"), "msg.no_memory_export")
            return
        }
        val edited = editableMemory
        val exportSnap = if (edited != null && !edited.contentEquals(snap.mainMemory)) {
            val paddedSize = ((edited.size + Page16.PAGE_SIZE - 1) / Page16.PAGE_SIZE) * Page16.PAGE_SIZE
            val pageSource = if (edited.size == paddedSize) {
                edited
            } else {
                ByteArray(paddedSize) { idx -> if (idx < edited.size) edited[idx] else 0xFF.toByte() }
            }
            snap.copy(
                mainMemory = edited.copyOf(),
                pages = Page16.fromMemory(pageSource),
                chipInfo = ChipDataDecoder.decode(
                    atr = snap.atr,
                    detectedType = snap.cardType,
                    memory = edited,
                    securityMemory = snap.securityMemory,
                ),
            )
        } else {
            snap
        }
        scope.launch {
            runCatching {
                val bytes = TagDumpCodec.export(exportSnap, format)
                val defaultName = TagDumpCodec.defaultFileName(exportSnap, format)
                val savedPath = platform.pickFileToSave(
                    defaultFileName = defaultName,
                    extension = format.extension,
                    dialogTitle = "Dump Tag (${format.label})",
                    bytes = bytes,
                )
                if (savedPath != null) {
                    logger.info("${tr("msg.export_ok")} (${format.extension.uppercase()}): $savedPath", "msg.export_ok")
                }
            }.onFailure { handleError(it, showModal = true) }
        }
    }

    private fun persistSettings() {
        platform.saveSettings(
            AppSettings(
                theme = themeMode,
                language = currentLanguage,
                accentHex = initialSettings.accentHex,
                uiScale = uiScale,
            ),
        )
    }

    fun setTheme(mode: AppThemeMode) {
        themeMode = mode
        persistSettings()
        logger.info("${tr("msg.theme_changed")}: ${mode.name.lowercase()}", "msg.theme_changed")
    }

    fun updateUiScale(scale: Float) {
        uiScale = scale.coerceIn(0.5f, 2.5f)
        persistSettings()
    }

    fun setLanguage(langCode: String) {
        if (langCode !in catalog.availableLanguages) return
        catalog.setLanguage(langCode)
        currentLanguage = catalog.currentLanguage
        persistSettings()
        logger.info("${tr("menu.language")}: ${I18nCatalog.displayName(currentLanguage)}")
    }

    fun handleHardwareDeviceDetached(detachedDeviceId: String?) {
        val connected = sessionState.connectedReader
        if (connected != null && (detachedDeviceId == null || connected.id == detachedDeviceId)) {
            disconnectReader()
        }
        refreshReaders()
    }

    fun openUrl(url: String) {
        platform.openExternalUrl(url)
    }

    fun checkForUpdates(manual: Boolean = false) {
        if (isCheckingUpdates) return
        isCheckingUpdates = true
        scope.launch {
            try {
                val info = runCatching { platform.checkForUpdate() }.getOrNull()
                if (info != null) {
                    availableUpdate = info
                    downloadedUpdatePath = null
                    updateDownloadError = null
                    showUpdateDialog = true
                    logger.info("Update available: v${info.latestVersion}")
                } else if (manual) {
                    alertDialogTitle = trOr("title.check_updates", "Check for Updates")
                    alertDialogMessage = trOr(
                        "msg.no_updates_available",
                        "You are running the latest version (v%s).",
                    ).replace("%s", platform.currentAppVersion)
                }
            } finally {
                isCheckingUpdates = false
            }
        }
    }

    fun openUpdateDialog() {
        if (availableUpdate != null) {
            updateDownloadError = null
            showUpdateDialog = true
        }
    }

    fun dismissUpdateDialog() {
        if (!isDownloadingUpdate) {
            showUpdateDialog = false
        }
    }

    fun downloadAvailableUpdate() {
        val update = availableUpdate ?: return
        if (isDownloadingUpdate) return
        isDownloadingUpdate = true
        updateDownloadProgress = 0f
        updateDownloadError = null
        scope.launch {
            runCatching {
                platform.downloadUpdate(update) { progress ->
                    updateDownloadProgress = progress
                }
            }.onSuccess { path ->
                isDownloadingUpdate = false
                if (path != null) {
                    downloadedUpdatePath = path
                    logger.info("Update downloaded: $path")
                } else {
                    showUpdateDialog = false
                }
            }.onFailure { err ->
                isDownloadingUpdate = false
                updateDownloadError = err.message ?: "Download failed"
            }
        }
    }

    fun openDownloadedUpdateFile() {
        val path = downloadedUpdatePath ?: return
        platform.openDownloadedUpdate(path)
    }

    fun clearLogs() {
        logger.clear()
    }

    private fun handleError(
        t: Throwable,
        prefixKey: String? = null,
        showModal: Boolean = false,
    ) {
        val detail = when (t) {
            is CardException.AuthenticationFailed -> {
                val base = t.messageKey?.let(::tr) ?: t.message
                val attempts = t.attemptsRemaining
                if (attempts != null) "$base (${tr("error.auth_fail_attempts")} $attempts)" else base
            }
            is CardException -> {
                val base = t.messageKey?.let(::tr)
                val raw = t.message
                val baseCore = base?.trim()?.trimEnd(':', '.', ' ')
                when {
                    base == null -> raw
                    raw.isBlank() -> base
                    baseCore != null && raw.contains(baseCore, ignoreCase = true) -> raw
                    else -> "$base — $raw"
                }
            }
            else -> t.message ?: tr("msg.error")
        }
        val msg = if (prefixKey != null) "${tr(prefixKey)} $detail" else detail
        logger.error(msg)
        if (showModal) {
            alertDialogTitle = tr("msg.error")
            alertDialogMessage = detail
        }
    }
}
