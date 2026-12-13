package com.slereader.ui

import com.slereader.core.reader.MockCardBackend
import com.slereader.core.reader.MockCardReader
import com.slereader.core.reader.MockSle4442CardState
import com.slereader.core.reader.ReaderDevice
import com.slereader.core.storage.I18nCatalog
import com.slereader.core.storage.I18nResourceSource
import com.slereader.core.storage.TagDumpFormat
import com.slereader.ui.platform.AppSettings
import com.slereader.ui.platform.AppThemeMode
import com.slereader.ui.platform.OpenedBinFile
import com.slereader.ui.platform.PlatformBridge
import com.slereader.ui.state.ReplaceMode
import com.slereader.ui.state.ReplacePadMode
import com.slereader.ui.state.SearchMode
import com.slereader.ui.state.SleAppState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SleAppStateTest {

    private class FakePlatformBridge : PlatformBridge {
        var savedSettings = AppSettings(theme = AppThemeMode.DARK, language = "en")
        var savedVaultPayload: String? = null
        var nextOpenedFile: OpenedBinFile? = null
        var mockUpdateInfo: com.slereader.ui.state.AppUpdateInfo? = null
        var mockDownloadResultPath: String? = "/tmp/editsle_1.2.0_amd64.deb"
        override val supportsAutoUpdateCheck: Boolean = false
        val savedFiles = mutableListOf<Triple<String, String, ByteArray>>()
        override val supportsReaderHardware: Boolean = true
        override suspend fun pickBinToOpen(): OpenedBinFile? = nextOpenedFile
        override suspend fun pickTagFileToOpen(extensions: List<String>): OpenedBinFile? = nextOpenedFile
        override suspend fun checkForUpdate(): com.slereader.ui.state.AppUpdateInfo? = mockUpdateInfo
        override suspend fun downloadUpdate(
            update: com.slereader.ui.state.AppUpdateInfo,
            onProgress: (Float) -> Unit,
        ): String? {
            onProgress(1f)
            return mockDownloadResultPath
        }
        override suspend fun pickBinToSave(defaultFileName: String, bytes: ByteArray): String? = null
        override suspend fun pickFileToSave(
            defaultFileName: String,
            extension: String,
            dialogTitle: String,
            bytes: ByteArray,
        ): String {
            savedFiles += Triple(defaultFileName, extension, bytes)
            return "/tmp/$defaultFileName"
        }
        override fun loadSettings(): AppSettings = savedSettings
        override fun saveSettings(settings: AppSettings) {
            savedSettings = settings
        }
        override fun formatTimestamp(epochMs: Long): String = "00:00:00"
        override fun currentTimeMillis(): Long = 1_700_000_000_000L
        override fun loadPinVault(): String? = savedVaultPayload
        override fun savePinVault(payload: String) {
            savedVaultPayload = payload
        }
    }

    private val testCatalog = I18nCatalog(
        source = object : I18nResourceSource {
            private val map = mapOf(
                "en" to """{"btn.auth_psc":"Authenticate PIN","menu.language":"Language","msg.psc_required":"PIN authentication required first.","msg.no_changes":"No changes to write.","msg.theme_changed":"Theme changed","msg.confirm_protection_text":"Confirm?"}""",
                "es" to """{"btn.auth_psc":"Autenticar PIN","menu.language":"Idioma","msg.psc_required":"Se requiere autenticar PIN.","msg.no_changes":"Sin cambios.","msg.theme_changed":"Tema cambiado","msg.confirm_protection_text":"¿Confirmar?"}""",
                "it" to """{"btn.auth_psc":"Autentica PIN","menu.language":"Lingua","msg.psc_required":"È prima necessaria l'autenticazione PIN.","msg.no_changes":"Nessuna modifica da scrivere.","msg.theme_changed":"Tema cambiato","msg.confirm_protection_text":"Confermare?"}""",
            )
            override fun discoverLanguages(): List<String> = listOf("en", "es", "it")
            override fun readLanguageJson(langCode: String): String? = map[langCode]
        },
        initialLanguage = "en",
    )

    @Test
    fun connect_read_auth_edit_and_protect_confirmation_flow() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState()
        val reader = MockCardReader(mock4442)
        val bridge = FakePlatformBridge()

        val state = SleAppState(reader, testCatalog, bridge, scope)
        assertEquals(1, state.sessionState.readers.size)

        state.connectReader()
        assertTrue(state.sessionState.isConnected)

        state.readCard()
        assertNotNull(state.sessionState.snapshot)
        assertFalse(state.sessionState.isAuthenticated)

        // Wrong 00 00 00 fails in UI state too
        state.pscInput = "00 00 00"
        state.authenticatePsc()
        assertFalse(state.sessionState.isAuthenticated)
        assertEquals(2, state.sessionState.snapshot?.securityMemory?.attemptsRemaining)

        // Correct FF FF FF authenticates
        state.pscInput = "FF FF FF"
        state.authenticatePsc()
        assertTrue(state.sessionState.isAuthenticated)

        // Edit byte 32 (page 2) and byte 48 (page 3) -> writeSinglePage(48) preserves byte 32 dirty
        state.updateByteHex(32, "4A")
        state.updateByteHex(48, "5B")
        assertEquals(setOf(32, 48), state.dirtyIndices)
        state.writeSinglePage(48)
        assertEquals(setOf(32), state.dirtyIndices)
        assertEquals(0x5B.toByte(), mock4442.mainMemory[48])

        // Differential write commits remaining dirty byte 32
        state.writeChanges()
        assertTrue(state.dirtyIndices.isEmpty())
        assertEquals(0x4A.toByte(), mock4442.mainMemory[32])

        // Protection requires confirmation dialog before executing
        state.togglePendingProtection(5)
        state.requestProtectBits()
        assertTrue(state.showProtectConfirmDialog)
        assertFalse(mock4442.isAddressProtected(5))

        state.confirmProtectBits()
        assertFalse(state.showProtectConfirmDialog)
        assertTrue(mock4442.isAddressProtected(5))

        assertEquals("en", state.currentLanguage)
        assertEquals("Authenticate PIN", state.tr("btn.auth_psc"))

        // Language switching updates active translations and persists setting
        state.setLanguage("it")
        assertEquals("it", state.currentLanguage)
        assertEquals("Autentica PIN", state.tr("btn.auth_psc"))
        assertEquals("it", bridge.savedSettings.language)

        state.setTheme(AppThemeMode.LIGHT)
        assertEquals(AppThemeMode.LIGHT, bridge.savedSettings.theme)
        assertEquals("it", bridge.savedSettings.language)
    }

    @Test
    fun reader_selection_persists_across_refresh_and_locks_when_connected() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val r1 = ReaderDevice("r1", "Generic CCID Reader")
        val r2 = ReaderDevice("r2", "ACS ACR39U ICC Reader")
        val reader = MockCardReader(
            readers = listOf(r1, r2),
            handlerByReaderId = mapOf(
                r1.id to MockCardBackend.Sle4442(MockSle4442CardState()),
                r2.id to MockCardBackend.Sle4442(MockSle4442CardState()),
            ),
        )
        val state = SleAppState(reader, testCatalog, FakePlatformBridge(), scope)

        // Default prefers ACS reader
        assertEquals(r2, state.selectedReader)

        // Selecting another reader persists across refreshReaders()
        state.selectReader(r1)
        assertEquals(r1, state.selectedReader)
        state.refreshReaders()
        assertEquals(r1, state.selectedReader)

        // Connect uses selectedReader and blocks changing selection while connected
        state.connectReader()
        assertEquals(r1, state.sessionState.connectedReader)
        state.selectReader(r2)
        assertEquals(r1, state.selectedReader)
    }

    @Test
    fun last_attempt_authentication_requires_double_confirmation_before_sending_apdu() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState(initialErrorCounter = 0x01u)
        val reader = MockCardReader(mock4442)
        val state = SleAppState(reader, testCatalog, FakePlatformBridge(), scope)

        state.connectReader()
        state.readCard()
        assertEquals(1, state.sessionState.snapshot?.securityMemory?.attemptsRemaining)

        // First call to authenticatePsc() must NOT send VERIFY_PSC; opens step 1 confirmation
        val apdusBefore = reader.transmittedApdus.size
        state.pscInput = "00 00 00"
        state.authenticatePsc()
        assertEquals(1, state.lastAttemptConfirmStep)
        assertEquals(apdusBefore, reader.transmittedApdus.size)
        assertEquals(0x01u.toUByte(), mock4442.errorCounter)

        // Step 1 advances to step 2 and still must NOT send VERIFY_PSC
        state.confirmLastAttemptStep1()
        assertEquals(2, state.lastAttemptConfirmStep)
        assertEquals(apdusBefore, reader.transmittedApdus.size)
        assertEquals(0x01u.toUByte(), mock4442.errorCounter)

        // Cancel clears confirmation cleanly without burning the last attempt
        state.cancelLastAttemptConfirmation()
        assertEquals(0, state.lastAttemptConfirmStep)
        assertEquals(0x01u.toUByte(), mock4442.errorCounter)

        // Re-try with correct PIN through both confirmation steps
        state.pscInput = "FF FF FF"
        state.authenticatePsc()
        assertEquals(1, state.lastAttemptConfirmStep)
        state.confirmLastAttemptStep1()
        assertEquals(2, state.lastAttemptConfirmStep)
        state.confirmLastAttemptStep2()

        assertEquals(0, state.lastAttemptConfirmStep)
        assertTrue(state.sessionState.isAuthenticated)
        assertEquals(3, state.sessionState.snapshot?.securityMemory?.attemptsRemaining)
    }

    @Test
    fun dump_tag_exports_all_supported_formats_via_platform_bridge() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState()
        val reader = MockCardReader(mock4442)
        val bridge = FakePlatformBridge()
        val state = SleAppState(reader, testCatalog, bridge, scope)

        state.connectReader()
        state.readCard()

        for (format in TagDumpFormat.entries) {
            state.dumpTag(format)
        }

        assertEquals(TagDumpFormat.entries.size, bridge.savedFiles.size)
        assertEquals(
            listOf("sle4442_dump.bin", "sle4442_dump.hex", "sle4442_dump.json", "sle4442_dump.txt"),
            bridge.savedFiles.map { it.first },
        )
        assertEquals(256, bridge.savedFiles[0].third.size)
        assertTrue(bridge.savedFiles[1].third.decodeToString().contains(":00000001FF"))
        assertTrue(bridge.savedFiles[2].third.decodeToString().contains("\"cardType\": \"SLE4442\""))
        assertTrue(bridge.savedFiles[3].third.decodeToString().contains("editsle"))
    }

    @Test
    fun disconnect_clears_pending_confirmation_dialogs_and_auth_error_shows_modal() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState()
        val reader = MockCardReader(mock4442)
        val state = SleAppState(reader, testCatalog, FakePlatformBridge(), scope)

        state.connectReader()
        state.readCard()

        // Failed auth surfaces modal error so mobile users on Card tab see it immediately
        state.pscInput = "00 00 00"
        state.authenticatePsc()
        assertNotNull(state.alertDialogMessage)
        state.dismissAlert()

        // Valid auth -> open change PSC confirmation -> disconnect must dismiss pending dialog
        state.pscInput = "FF FF FF"
        state.authenticatePsc()
        state.pscInput = "11 22 33"
        state.requestChangePsc()
        assertTrue(state.showChangePscConfirmDialog)

        state.disconnectReader()
        assertFalse(state.showChangePscConfirmDialog)
        assertFalse(state.showProtectConfirmDialog)
        assertFalse(state.showWriteConfirmDialog)
        assertEquals(0, state.lastAttemptConfirmStep)
    }

    @Test
    fun search_supports_single_byte_hex_pattern_and_ascii_string_navigation() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState()
        // Seed known pattern at 0x20 ("ADMIN") and 0x40 ("admin"), plus byte 0x7B at 0x60 and 0x65
        "ADMIN".encodeToByteArray().copyInto(mock4442.mainMemory, destinationOffset = 0x20)
        "admin".encodeToByteArray().copyInto(mock4442.mainMemory, destinationOffset = 0x40)
        mock4442.mainMemory[0x60] = 0x7B
        mock4442.mainMemory[0x65] = 0x7B

        val state = SleAppState(MockCardReader(mock4442), testCatalog, FakePlatformBridge(), scope)
        state.connectReader()
        state.readCard()

        // Single byte HEX search
        state.updateSearchMode(SearchMode.HEX)
        state.updateSearchQuery("7B")
        assertFalse(state.searchFormatError)
        assertTrue(state.searchMatches.contains(0x60..0x60))
        assertTrue(state.searchMatches.contains(0x65..0x65))

        // Invalid odd hex nibble flags format error
        state.updateSearchQuery("7B1")
        assertTrue(state.searchFormatError)
        assertTrue(state.searchMatches.isEmpty())

        // Case-insensitive ASCII search matches both "ADMIN" and "admin"
        state.updateSearchMode(SearchMode.ASCII)
        state.updateSearchQuery("ADMIN")
        assertEquals(listOf(0x20..0x24, 0x40..0x44), state.searchMatches)
        assertEquals(0, state.activeSearchMatchIndex)
        state.nextSearchMatch()
        assertEquals(1, state.activeSearchMatchIndex)
        assertEquals(0x40..0x44, state.activeSearchMatchRange)

        // Select active match selects 0x40..0x44 for quick replacement
        state.selectActiveSearchMatch()
        assertEquals((0x40..0x44).toSet(), state.selectedIndices)

        // Case-sensitive ASCII search matches only exact "ADMIN"
        state.toggleSearchCaseSensitive()
        assertEquals(listOf(0x20..0x24), state.searchMatches)
    }

    @Test
    fun multi_cell_selection_replaces_with_string_padding_and_skips_protected_bytes() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState()
        // Protect address 0x11 (byte 2, bit 1 -> 0 = protected on SLE4442)
        mock4442.protectionMemory[0x11 / 8] = (0xFF and (1 shl (0x11 % 8)).inv()).toByte()
        assertTrue(mock4442.isAddressProtected(0x11))

        val state = SleAppState(MockCardReader(mock4442), testCatalog, FakePlatformBridge(), scope)
        state.connectReader()
        state.readCard()

        // Range selection 0x30..0x37 (8 cells) -> replace with "CIAO" + Pad Space (0x20)
        state.selectSingleCell(0x30)
        state.selectRangeTo(0x37)
        assertEquals(8, state.selectedIndices.size)

        state.replaceMode = ReplaceMode.ASCII
        state.replacePadMode = ReplacePadMode.SPACE
        state.replaceInput = "CIAO"
        val written = state.applyReplaceToSelection(repeatFill = false)
        assertEquals(8, written)
        assertContentEquals(
            "CIAO    ".encodeToByteArray(),
            state.editableMemory!!.copyOfRange(0x30, 0x38),
        )

        // Selection spanning protected byte 0x11 (0x10..0x13) skips 0x11 and writes remaining 3 cells
        val origProtectedVal = mock4442.mainMemory[0x11]
        state.selectSingleCell(0x10)
        state.selectRangeTo(0x13)
        state.replacePadMode = ReplacePadMode.NONE
        state.replaceInput = "XYZ"
        val writtenSkippingProt = state.applyReplaceToSelection(repeatFill = false)
        assertEquals(3, writtenSkippingProt)
        assertEquals('X'.code.toByte(), state.editableMemory!![0x10])
        assertEquals(origProtectedVal, state.editableMemory!![0x11])
        assertEquals('Y'.code.toByte(), state.editableMemory!![0x12])
        assertEquals('Z'.code.toByte(), state.editableMemory!![0x13])
    }

    @Test
    fun write_changes_confirmation_allows_pre_write_backup_dump_before_committing() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState()
        mock4442.mainMemory[0x20] = 0x11
        val bridge = FakePlatformBridge()
        val state = SleAppState(MockCardReader(mock4442), testCatalog, bridge, scope)

        state.connectReader()
        state.readCard()
        state.pscInput = "FF FF FF"
        state.authenticatePsc()

        // Edit byte 0x20 in UI buffer (not yet written to card)
        state.updateByteHex(0x20, "99")
        assertEquals(0x11.toByte(), mock4442.mainMemory[0x20])
        assertEquals(listOf("0x0020: 11 -> 99"), state.dirtyChangeLines())

        // Requesting write opens confirmation dialog without writing yet
        state.requestWriteChanges()
        assertTrue(state.showWriteConfirmDialog)
        assertNull(state.preWriteBackupSavedPath)
        assertEquals(0x11.toByte(), mock4442.mainMemory[0x20])

        // Triggering pre-write backup saves the untouched card memory (0x11 at 0x20)
        state.dumpPreWriteBackup(TagDumpFormat.BIN)
        assertEquals("/tmp/sle4442_backup_pre_write.bin", state.preWriteBackupSavedPath)
        assertEquals(1, bridge.savedFiles.size)
        assertEquals(0x11.toByte(), bridge.savedFiles.single().third[0x20])
        assertTrue(state.showWriteConfirmDialog)

        // Confirming write commits 0x99 to the card and closes dialog
        state.confirmWriteChanges()
        assertFalse(state.showWriteConfirmDialog)
        assertEquals(0x99.toByte(), mock4442.mainMemory[0x20])
        assertTrue(state.dirtyIndices.isEmpty())
    }

    @Test
    fun dump_tag_exports_edited_memory_and_reload_protection_preserves_auth_and_edits() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState()
        mock4442.mainMemory[0x20] = 0x0A
        mock4442.mainMemory[0x21] = 0x0B
        val bridge = FakePlatformBridge()
        val state = SleAppState(MockCardReader(mock4442), testCatalog, bridge, scope)

        state.connectReader()
        state.readCard()
        state.pscInput = "FF FF FF"
        state.authenticatePsc()
        assertTrue(state.sessionState.isAuthenticated)

        // Tokenized 0xA 0xB hex search matches [0x0A, 0x0B] at 0x20..0x21
        state.updateSearchMode(SearchMode.HEX)
        state.updateSearchQuery("0xA 0xB")
        assertFalse(state.searchFormatError)
        assertEquals(listOf(0x20..0x21), state.searchMatches)

        // Edit byte 0x30 without writing to card -> dumpTag exports edited byte 0x77
        state.updateByteHex(0x30, "77")
        state.dumpTag(TagDumpFormat.BIN)
        assertEquals(0x77.toByte(), bridge.savedFiles.last().third[0x30])

        // reloadProtectionMap must keep authentication AND pending dirty edits intact
        state.reloadProtectionMap()
        assertTrue(state.sessionState.isAuthenticated)
        assertEquals(setOf(0x30), state.dirtyIndices)
        assertEquals(0x77.toByte(), state.editableMemory!![0x30])

        // UI scale persists in settings
        state.updateUiScale(1.15f)
        assertEquals(1.15f, bridge.savedSettings.uiScale)
    }

    @Test
    fun pin_vault_persists_loads_and_selects_pins() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val bridge = FakePlatformBridge()
        val reader = MockCardReader(MockSle4442CardState())

        val state1 = SleAppState(reader, testCatalog, bridge, scope)
        assertTrue(state1.isVaultUnlocked)

        // Open add PIN dialog directly without master password gate
        state1.openAddPinDialog()
        assertFalse(state1.showMasterPasswordDialog)
        assertTrue(state1.showAddPinDialog)

        state1.saveNewPin("Cliente 000142", com.slereader.core.model.CardType.SLE4442, "AA BB CC")
        assertEquals(1, state1.savedPins.size)
        assertNotNull(bridge.savedVaultPayload)

        // New state instance loads saved PINs automatically
        val state2 = SleAppState(reader, testCatalog, bridge, scope)
        assertTrue(state2.isVaultUnlocked)
        assertEquals(1, state2.savedPins.size)
        assertEquals("Cliente 000142", state2.savedPins.first().label)

        // Selecting saved PIN fills PSC input & individual byte boxes
        state2.selectSavedPin(state2.savedPins.first())
        assertEquals("AA BB CC", state2.pscInput)
        assertEquals("AA", state2.pscByteAt(0))
        assertEquals("BB", state2.pscByteAt(1))
        assertEquals("CC", state2.pscByteAt(2))

        // Delete removes entry
        state2.deleteSavedPin(state2.savedPins.first().id)
        assertTrue(state2.savedPins.isEmpty())
    }

    @Test
    fun range_inputs_sync_with_selection_and_read_range_updates_memory() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState()
        val reader = MockCardReader(mock4442)
        val state = SleAppState(reader, testCatalog, FakePlatformBridge(), scope)

        state.connectReader()
        state.readCard()

        // Mutate card directly behind the scenes to simulate fresh card data at 0x20..0x25
        val expected = byteArrayOf(0x4D, 0x41, 0x52, 0x49, 0x4F, 0x20)
        for (i in expected.indices) {
            mock4442.mainMemory[0x20 + i] = expected[i]
        }

        state.updateRangeAddressInput("0x20")
        state.updateRangeLengthInput("6")
        assertEquals((0x20..0x25).toSet(), state.selectedIndices)

        state.readRangeOrCard()
        for (i in expected.indices) {
            assertEquals(expected[i], state.editableMemory!![0x20 + i])
        }

        // Update individual PSC byte
        state.updatePscByte(1, "1A")
        assertEquals("1A", state.pscByteAt(1))

        // Clearing Byte 1 must NOT shift Byte 2 / Byte 3
        state.updatePscByte(0, "")
        assertEquals("", state.pscByteAt(0))
        assertEquals("1A", state.pscByteAt(1))
        assertEquals("FF", state.pscByteAt(2))
        state.updatePscByte(0, "2B")
        assertEquals("2B 1A FF", state.pscInput)
    }

    @Test
    fun edit_and_use_saved_pin_authenticates_connected_card() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState(initialPsc = byteArrayOf(0x11, 0x22, 0x33))
        val reader = MockCardReader(mock4442)
        val bridge = FakePlatformBridge()
        val state = SleAppState(reader, testCatalog, bridge, scope)

        // Chip is null before card is read
        assertNull(state.detectedOrOverrideChipType)

        state.connectReader()
        state.readCard()
        assertEquals(com.slereader.core.model.CardType.SLE4442, state.detectedOrOverrideChipType)
        assertFalse(state.sessionState.isAuthenticated)

        // Add PIN, edit it to match the card's real PSC, then click Use
        state.openAddPinDialog()
        state.saveNewPin("Test Card", com.slereader.core.model.CardType.SLE4442, "AA BB CC")
        val saved = state.savedPins.first()
        state.openEditPinDialog(saved)
        assertEquals(saved.id, state.editingPinId)
        state.saveNewPin("Test Card Edited", com.slereader.core.model.CardType.SLE4442, "11 22 33")
        assertNull(state.editingPinId)
        assertEquals("Test Card Edited", state.savedPins.first().label)
        assertEquals("11 22 33", state.savedPins.first().pscHex)

        // Use button fills PSC and authenticates live card in 1 click
        state.useSavedPin(state.savedPins.first())
        assertTrue(state.sessionState.isAuthenticated)

        // Two-step delete confirmation flow
        state.requestDeleteSavedPin(state.savedPins.first())
        assertEquals(1, state.deletePinConfirmStep)
        assertEquals(1, state.savedPins.size)
        state.confirmDeletePinStep1()
        assertEquals(2, state.deletePinConfirmStep)
        assertEquals(1, state.savedPins.size)
        state.confirmDeletePinStep2()
        assertEquals(0, state.deletePinConfirmStep)
        assertTrue(state.savedPins.isEmpty())
    }

    @Test
    fun diff_workflow_and_multiformat_import_work_end_to_end() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState()
        mock4442.mainMemory[0x20] = 0x41
        val reader = MockCardReader(mock4442)
        val bridge = FakePlatformBridge()
        val state = SleAppState(reader, testCatalog, bridge, scope)

        state.connectReader()
        state.readCard()
        state.useCurrentMemoryAsDiff(0)

        // Load a modified Intel HEX file into Diff slot B
        val modifiedBytes = mock4442.mainMemory.copyOf().apply { this[0x20] = 0x42; this[0x21] = 0x43 }
        val hexPayload = com.slereader.core.storage.TagDumpCodec.exportIntelHex(modifiedBytes).encodeToByteArray()
        bridge.nextOpenedFile = OpenedBinFile("modified.hex", hexPayload)
        state.loadDiffFile(1)

        val diff = state.diffResult
        assertNotNull(diff)
        assertEquals(2, diff.changedCount)
        assertEquals(setOf(0x20, 0x21), diff.changedIndices)

        state.toggleDiffOnlyChanged()
        assertTrue(state.diffShowOnlyChanged)

        // Multi-format import into main viewer
        state.importTagDump(listOf("hex"))
        assertEquals(0x42.toByte(), state.editableMemory!![0x20])
        assertEquals(0x43.toByte(), state.editableMemory!![0x21])

        state.clearDiffSlot(0)
        assertNull(state.diffResult)
    }

    @Test
    fun write_from_file_skips_otp_bytes_supports_data_only_scope_and_writes_card() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        // Byte 0x00 is OTP-protected (bit 0 = 0 -> 0xFE), bytes 0x01..0x1F are writable
        val mock4442 = MockSle4442CardState(
            initialProtection = byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()),
        )
        val originalByte0 = mock4442.mainMemory[0x00]
        val reader = MockCardReader(mock4442)
        val bridge = FakePlatformBridge()
        val state = SleAppState(reader, testCatalog, bridge, scope)

        state.connectReader()
        state.readCard()

        // Must require authentication before opening file picker
        state.requestWriteFromFile()
        assertNotNull(state.alertDialogMessage)
        state.dismissAlert()

        // Authenticate card
        state.pscInput = "FF FF FF"
        state.authenticatePsc()
        assertTrue(state.sessionState.isAuthenticated)

        // Prepare source dump differing at 0x00 (locked), 0x10 (writable in protected area), 0x20..0x22 (data area)
        val sourceDump = mock4442.mainMemory.copyOf().apply {
            this[0x00] = 0x55
            this[0x10] = 0x66
            this[0x20] = 0x4A
            this[0x21] = 0x4B
            this[0x22] = 0x4C
        }
        bridge.nextOpenedFile = OpenedBinFile("clone_src.bin", sourceDump)
        state.requestWriteFromFile()

        val planAll = state.pendingWriteFromFilePlan
        assertNotNull(planAll)
        assertEquals(com.slereader.ui.state.DumpApplyScope.ALL_WRITABLE, planAll.scope)
        assertEquals(listOf(0x10, 0x20, 0x21, 0x22), planAll.writableChangedIndices)
        assertEquals(listOf(0x00), planAll.skippedChangedIndices)
        assertEquals(251, planAll.identicalCount)

        // Switch scope to DATA_AREA_ONLY -> 0x10 is also skipped
        state.updateWriteFromFileScope(com.slereader.ui.state.DumpApplyScope.DATA_AREA_ONLY)
        val planDataOnly = state.pendingWriteFromFilePlan!!
        assertEquals(listOf(0x20, 0x21, 0x22), planDataOnly.writableChangedIndices)
        assertEquals(listOf(0x00, 0x10), planDataOnly.skippedChangedIndices)

        // Switch back to ALL_WRITABLE and write to card in one shot
        state.updateWriteFromFileScope(com.slereader.ui.state.DumpApplyScope.ALL_WRITABLE)
        state.confirmWriteFromFile()
        assertNull(state.pendingWriteFromFilePlan)

        // Verify card hardware memory: 0x00 untouched, 0x10 and 0x20..0x22 written
        assertEquals(originalByte0, mock4442.mainMemory[0x00])
        assertEquals(0x66.toByte(), mock4442.mainMemory[0x10])
        assertEquals(0x4A.toByte(), mock4442.mainMemory[0x20])
        assertEquals(0x4B.toByte(), mock4442.mainMemory[0x21])
        assertEquals(0x4C.toByte(), mock4442.mainMemory[0x22])
        assertTrue(state.dirtyIndices.isEmpty())
    }

    @Test
    fun write_from_file_rejects_size_mismatch_and_supports_staging() {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val mock4442 = MockSle4442CardState()
        val reader = MockCardReader(mock4442)
        val bridge = FakePlatformBridge()
        val state = SleAppState(reader, testCatalog, bridge, scope)

        state.connectReader()
        state.readCard()
        state.pscInput = "FF FF FF"
        state.authenticatePsc()

        // 1024-byte dump on a 256-byte SLE4442 card -> rejected with alert
        bridge.nextOpenedFile = OpenedBinFile("wrong_1024.bin", ByteArray(1024) { 0xFF.toByte() })
        state.requestWriteFromFile()
        assertNull(state.pendingWriteFromFilePlan)
        assertNotNull(state.alertDialogMessage)
        state.dismissAlert()

        // Valid 256-byte dump -> Stage in Grid marks dirty without touching hardware yet
        val originalByte30 = mock4442.mainMemory[0x30]
        val validDump = mock4442.mainMemory.copyOf().apply { this[0x30] = 0x7E }
        bridge.nextOpenedFile = OpenedBinFile("stage.bin", validDump)
        state.requestWriteFromFile()
        assertNotNull(state.pendingWriteFromFilePlan)
        state.stageWriteFromFileToEditor()
        assertNull(state.pendingWriteFromFilePlan)
        assertEquals(setOf(0x30), state.dirtyIndices)
        assertEquals(0x7E.toByte(), state.editableMemory!![0x30])
        assertEquals(originalByte30, mock4442.mainMemory[0x30])
    }

    @Test
    fun update_checker_compares_versions_selects_platform_assets_and_downloads() {
        assertTrue(com.slereader.ui.state.VersionComparator.isNewer("v1.2.0", "1.1.0"))
        assertTrue(com.slereader.ui.state.VersionComparator.isNewer("1.10.0", "1.2.0"))
        assertFalse(com.slereader.ui.state.VersionComparator.isNewer("v1.1.0", "1.1.0"))
        assertFalse(com.slereader.ui.state.VersionComparator.isNewer("1.0.9", "1.1.0"))

        val release = com.slereader.ui.state.GithubReleaseResponse(
            tagName = "v1.2.0",
            name = "Editsle 1.2.0",
            htmlUrl = "https://github.com/Lotverp/editsle/releases/tag/v1.2.0",
            body = "New features",
            assets = listOf(
                com.slereader.ui.state.GithubReleaseAsset("editsle_1.2.0_amd64.deb", "https://example.com/deb", 42_000_000),
                com.slereader.ui.state.GithubReleaseAsset("editsle-1.2.0.exe", "https://example.com/exe", 50_000_000),
                com.slereader.ui.state.GithubReleaseAsset("editsle-1.2.0.dmg", "https://example.com/dmg", 48_000_000),
                com.slereader.ui.state.GithubReleaseAsset("androidApp-fdroid-release.apk", "https://example.com/fdroid.apk", 1_550_000),
                com.slereader.ui.state.GithubReleaseAsset("androidApp-standard-release.apk", "https://example.com/apk", 1_600_000),
            ),
        )
        assertEquals(
            "editsle_1.2.0_amd64.deb",
            com.slereader.ui.state.UpdateAssetSelector.parseReleaseIfNewer(
                release, "1.1.0", com.slereader.ui.state.UpdateTargetPlatform.LINUX,
            )?.assetName,
        )
        assertEquals(
            "androidApp-standard-release.apk",
            com.slereader.ui.state.UpdateAssetSelector.parseReleaseIfNewer(
                release, "1.1.0", com.slereader.ui.state.UpdateTargetPlatform.ANDROID,
            )?.assetName,
        )
        assertEquals(
            "editsle-1.2.0.exe",
            com.slereader.ui.state.UpdateAssetSelector.parseReleaseIfNewer(
                release, "1.1.0", com.slereader.ui.state.UpdateTargetPlatform.WINDOWS,
            )?.assetName,
        )

        val dispatcher = UnconfinedTestDispatcher()
        val scope = TestScope(dispatcher)
        val bridge = FakePlatformBridge()
        val state = SleAppState(MockCardReader(MockSle4442CardState()), testCatalog, bridge, scope)

        // Manual check when up to date
        state.checkForUpdates(manual = true)
        assertNull(state.availableUpdate)
        assertNotNull(state.alertDialogMessage)
        state.dismissAlert()

        // Update found -> opens dialog and downloads asset
        bridge.mockUpdateInfo = com.slereader.ui.state.UpdateAssetSelector.parseReleaseIfNewer(
            release, "1.1.0", com.slereader.ui.state.UpdateTargetPlatform.LINUX,
        )
        state.checkForUpdates(manual = true)
        assertNotNull(state.availableUpdate)
        assertTrue(state.showUpdateDialog)

        state.downloadAvailableUpdate()
        assertFalse(state.isDownloadingUpdate)
        assertEquals(1f, state.updateDownloadProgress)
        assertEquals("/tmp/editsle_1.2.0_amd64.deb", state.downloadedUpdatePath)
    }
}
