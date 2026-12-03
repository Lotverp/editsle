package com.slereader.core

import com.slereader.core.card.CardFactory
import com.slereader.core.card.Sle4428Card
import com.slereader.core.logging.InMemoryCardLogger
import com.slereader.core.model.CardException
import com.slereader.core.model.CardType
import com.slereader.core.protocol.toHexString
import com.slereader.core.reader.MockCardReader
import com.slereader.core.reader.MockSle4428CardState
import com.slereader.core.reader.MockVerifySwMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Sle4428CardTest {

    @Test
    fun wrong_psc_fails_across_all_sw_variants_and_never_uses_FF_B0_03_FD_01() = runTest {
        val realPsc = byteArrayOf(0x12, 0x34)
        val wrongPsc = byteArrayOf(0x00, 0x00)

        for (mode in MockVerifySwMode.entries) {
            val mockState = MockSle4428CardState(initialPsc = realPsc, verifySwMode = mode)
            val reader = MockCardReader(mockState)
            val conn = reader.connect(reader.listReaders().single())
            val card = Sle4428Card(conn, InMemoryCardLogger { 1000L })

            card.readAll()
            assertFalse(card.isAuthenticated)

            assertFailsWith<CardException.AuthenticationFailed>(
                "SLE4428 wrong PSC must fail under $mode",
            ) {
                card.authenticate(wrongPsc)
            }
            assertFalse(card.isAuthenticated)

            val hexApdus = reader.transmittedApdus.map { it.toHexString() }
            assertFalse(
                hexApdus.any { it == "FF B0 03 FD 01" },
                "Must not emit FF B0 03 FD 01",
            )
        }
    }

    @Test
    fun read_auth_write_protect_and_security_area_guard_on_sle4428() = runTest {
        val psc = byteArrayOf(0xAB.toByte(), 0xCD.toByte())
        val mockState = MockSle4428CardState(initialPsc = psc)
        val reader = MockCardReader(mockState)
        val conn = reader.connect(reader.listReaders().single())
        val card = Sle4428Card(conn, InMemoryCardLogger { 1000L })

        val full = card.readAll()
        assertEquals(1024, full.size)
        // Before auth, PSC bytes 1022..1023 are masked as 00 00
        assertEquals(0x00.toByte(), full[1022])
        assertEquals(0x00.toByte(), full[1023])

        card.authenticate(psc)
        assertTrue(card.isAuthenticated)

        // Security area 1021..1023 cannot be written or protected via generic operations
        assertFailsWith<CardException.SecurityAreaProtected> {
            card.writeBytes(1020, byteArrayOf(0x11, 0x22))
        }
        assertFailsWith<CardException.SecurityAreaProtected> {
            val badChanges = card.mainMemory.copyOf()
            badChanges[1022] = 0x55
            card.writeChanges(badChanges)
        }
        assertFailsWith<CardException.SecurityAreaProtected> {
            card.protectBytes(listOf(1021), confirmed = true)
        }

        // Write 20 bytes (splits into chunks <= 16)
        val payload = ByteArray(20) { (it + 1).toByte() }
        card.writeBytes(100, payload)
        assertContentEquals(payload, mockState.mainMemory.copyOfRange(100, 120))

        // Protect requires confirmation and chunks > 16 safely
        assertFailsWith<CardException.ConfirmationRequired> {
            card.protectBytes((100..119).toList(), confirmed = false)
        }
        card.protectBytes((100..119).toList(), confirmed = true)
        for (addr in 100..119) {
            assertTrue(card.protectionMap!!.isProtected(addr))
        }
        assertFailsWith<CardException.ProtectedByteWrite> {
            card.writeBytes(105, byteArrayOf(0x77))
        }

        // Change 2-byte PSC
        val newPsc = byteArrayOf(0x42, 0x24)
        card.changePsc(newPsc)
        conn.close()

        val conn2 = reader.connect(reader.listReaders().single())
        val card2 = Sle4428Card(conn2, InMemoryCardLogger { 1000L })
        assertFailsWith<CardException.AuthenticationFailed> { card2.authenticate(psc) }
        card2.authenticate(newPsc)
        assertTrue(card2.isAuthenticated)
    }

    @Test
    fun sle5528_is_blocked_with_todo_until_hardware_verified() = runTest {
        val atr5528 = byteArrayOf(0x3B, 0x04, 0x00, 0x00, 0x28, 0x10, 0x20, 0x30, 0x40)
        val reader = MockCardReader(atr5528, { _ -> error("Should not transmit") })
        val conn = reader.connect(reader.listReaders().single())
        assertFailsWith<CardException.UnsupportedCardType> {
            CardFactory.create(CardType.SLE5528, conn, InMemoryCardLogger { 1000L })
        }
    }
}
