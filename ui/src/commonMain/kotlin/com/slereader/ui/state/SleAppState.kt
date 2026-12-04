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

enum class SleTab {
    CARD,
    CHIP_INFO,
    PROTECTION,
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

    var pscInput by mutableStateOf("")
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

    init {
        bindSessionFlows()
        if (platform.supportsReaderHardware) {
            refreshReaders()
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

    fun readCard() {
        if (!sessionState.isConnected) {
            logger.warn(tr("msg.connect_reader_first"), "msg.connect_reader_first")
            return
        }
        cancelPendingDialogs()
        logger.info(tr("log.read_full"))
        scope.launch {
            pendingFullSync = true
            runCatching {
                sessionManager.readCard()
                activeTab = SleTab.CARD
            }.onFailure {
                pendingFullSync = false
                handleError(it, showModal = true)
            }
        }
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
    }

    private fun executeAuthenticatePsc(psc: ByteArray) {
        scope.launch {
            runCatching {
                sessionManager.authenticate(psc)
                logger.info(tr("msg.psc_ok"), "msg.psc_ok")
            }.onFailure { handleError(it, prefixKey = "msg.error_auth", showModal = true) }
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
    }

    fun selectRangeTo(index: Int) {
        val mem = editableMemory ?: sessionState.snapshot?.mainMemory ?: return
        if (index !in mem.indices) return
        val anchor = selectionAnchorIndex?.takeIf { it in mem.indices } ?: index
        selectionAnchorIndex = anchor
        selectedIndices = (minOf(anchor, index)..maxOf(anchor, index)).toSet()
    }

    fun toggleCellSelection(index: Int) {
        val mem = editableMemory ?: sessionState.snapshot?.mainMemory ?: return
        if (index !in mem.indices) return
        selectedIndices = if (index in selectedIndices) selectedIndices - index else selectedIndices + index
        selectionAnchorIndex = index
    }

    fun selectRange(range: IntRange) {
        val mem = editableMemory ?: sessionState.snapshot?.mainMemory ?: return
        val start = range.first.coerceAtLeast(0)
        val end = range.last.coerceAtMost(mem.lastIndex)
        if (start > end) return
        selectedIndices = (start..end).toSet()
        selectionAnchorIndex = start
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
        scope.launch {
            runCatching {
                val opened = platform.pickBinToOpen() ?: return@launch
                pendingFullSync = true
                sessionManager.loadBinViewer(opened.bytes)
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
