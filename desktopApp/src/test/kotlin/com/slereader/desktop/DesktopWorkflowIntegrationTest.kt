package com.slereader.desktop

import com.slereader.core.logging.InMemoryCardLogger
import com.slereader.core.model.CardType
import com.slereader.core.reader.MockCardReader
import com.slereader.core.reader.MockSle4428CardState
import com.slereader.core.reader.MockSle4442CardState
import com.slereader.core.storage.BinCodec
import com.slereader.core.storage.I18nCatalog
import com.slereader.ui.platform.AppSettings
import com.slereader.ui.platform.AppThemeMode
import com.slereader.ui.platform.OpenedBinFile
import com.slereader.ui.platform.PlatformBridge
import com.slereader.ui.state.SleAppState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopWorkflowIntegrationTest {

    private class TestDesktopBridge : PlatformBridge {
        var storedSettings = AppSettings(theme = AppThemeMode.DARK, language = "en")
        override val supportsReaderHardware: Boolean = true
        override suspend fun pickBinToOpen(): OpenedBinFile? = null
        override suspend fun pickBinToSave(defaultFileName: String, bytes: ByteArray): String? = null
        override fun loadSettings(): AppSettings = storedSettings
        override fun saveSettings(settings: AppSettings) {
            storedSettings = settings
        }
        override fun formatTimestamp(epochMs: Long): String = "12:00:00.000"
    }

    @Test
    fun decodes_4428_and_4442_bin_dumps_with_iso7816_10_layout() {
        val bytes4428 = ByteArray(1024) { 0xFF.toByte() }.apply {
            this[0] = 0x92.toByte()
            this[1] = 0x23
            this[2] = 0x10
            this[3] = 0x91.toByte()
        }
        val snap4428 = BinCodec.importBin(bytes4428)
        assertEquals(CardType.SLE4428, snap4428.cardType)
        assertEquals(64, snap4428.pages.size)
        val h4428 = snap4428.chipInfo.headerItems.associateBy { it.pos }
        assertEquals("9", h4428["B0-H1"]?.value)
        assertEquals("desc.protocol_3wire", h4428["B0-H1"]?.descKey)
        assertEquals("02", h4428["B0-H2"]?.value)
        assertEquals("0", h4428["B1-R"]?.value)
        assertEquals("04", h4428["B1-N"]?.value)
        assertEquals("desc.1024", h4428["B1-N"]?.descKey)
        assertEquals("03", h4428["B1-L"]?.value)
        assertEquals("8", h4428["B1-L"]?.extraSuffix)
        assertEquals("11", h4428["B3"]?.value)
        assertContentEquals(bytes4428, BinCodec.exportBin(snap4428))

        val bytes4442 = ByteArray(256) { 0xFF.toByte() }.apply {
            this[0] = 0xA2.toByte()
            this[1] = 0x13
            this[2] = 0x10
            this[3] = 0x91.toByte()
        }
        val snap4442 = BinCodec.importBin(bytes4442)
        assertEquals(CardType.SLE4442, snap4442.cardType)
        assertEquals(16, snap4442.pages.size)
        val h4442 = snap4442.chipInfo.headerItems.associateBy { it.pos }
        assertEquals("A", h4442["B0-H1"]?.value)
        assertEquals("desc.protocol_2wire", h4442["B0-H1"]?.descKey)
        assertEquals("02", h4442["B1-N"]?.value)
        assertEquals("desc.256", h4442["B1-N"]?.descKey)
        assertContentEquals(bytes4442, BinCodec.exportBin(snap4442))
    }

    @Test
    fun end_to_end_sle4442_and_sle4428_ui_workflows() {
        val scope = TestScope(UnconfinedTestDispatcher())
        val catalog = I18nCatalog(DesktopI18nSource(localDir = null), initialLanguage = "en")
        val bridge = TestDesktopBridge()

        val mock4442 = MockSle4442CardState(initialPsc = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        val state4442 = SleAppState(MockCardReader(mock4442), catalog, bridge, scope, InMemoryCardLogger { 1000L })
        state4442.connectReader()
        state4442.readCard()
        assertEquals(CardType.SLE4442, state4442.sessionState.detectedType)

        state4442.obtainPscSafe()
        assertEquals(0x07u.toUByte(), mock4442.errorCounter)

        state4442.pscInput = "00 00 00"
        state4442.authenticatePsc()
        assertFalse(state4442.sessionState.isAuthenticated)
        assertEquals(0x03u.toUByte(), mock4442.errorCounter)

        state4442.pscInput = "FF FF FF"
        state4442.authenticatePsc()
        assertTrue(state4442.sessionState.isAuthenticated)
        state4442.updateByteHex(48, "5A")
        state4442.writeSinglePage(48)
        assertEquals(0x5A.toByte(), mock4442.mainMemory[48])

        state4442.pscInput = "12 34 56"
        state4442.requestChangePsc()
        assertTrue(state4442.showChangePscConfirmDialog)
        state4442.confirmChangePsc()
        assertContentEquals(byteArrayOf(0x12, 0x34, 0x56), mock4442.psc)

        val mock4428 = MockSle4428CardState(initialPsc = byteArrayOf(0xAB.toByte(), 0xCD.toByte()))
        val state4428 = SleAppState(MockCardReader(mock4428), catalog, bridge, scope, InMemoryCardLogger { 1000L })
        state4428.connectReader()
        state4428.readCard()
        assertEquals(CardType.SLE4428, state4428.sessionState.detectedType)
        assertEquals(1024, state4428.sessionState.snapshot?.mainMemory?.size)

        state4428.pscInput = "00 00"
        state4428.authenticatePsc()
        assertFalse(state4428.sessionState.isAuthenticated)

        state4428.pscInput = "AB CD"
        state4428.authenticatePsc()
        assertTrue(state4428.sessionState.isAuthenticated)
        state4428.updateByteHex(200, "7E")
        state4428.writeChanges()
        assertEquals(0x7E.toByte(), mock4428.mainMemory[200])

        state4428.togglePendingProtection(200)
        state4428.requestProtectBits()
        assertTrue(state4428.showProtectConfirmDialog)
        state4428.confirmProtectBits()
        assertTrue(mock4428.isAddressProtected(200))

        assertEquals("en", state4428.currentLanguage)
        assertEquals("Read Card", state4428.tr("btn.read"))

        state4428.disconnectReader()
        assertFalse(state4428.sessionState.isConnected)
    }
}
