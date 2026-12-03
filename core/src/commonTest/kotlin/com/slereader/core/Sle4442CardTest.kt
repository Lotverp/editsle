package com.slereader.core

import com.slereader.core.card.Sle4442Card
import com.slereader.core.logging.InMemoryCardLogger
import com.slereader.core.logging.LogLevel
import com.slereader.core.model.CardException
import com.slereader.core.model.CardType
import com.slereader.core.protocol.toHexString
import com.slereader.core.reader.MockCardReader
import com.slereader.core.reader.MockSle4442CardState
import com.slereader.core.reader.MockVerifySwMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Sle4442CardTest {

    @Test
    fun verify_with_000000_when_psc_is_FFFFFF_must_fail_and_leave_ec_at_0x03() = runTest {
        val defaultPsc = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        val wrongZeroPsc = byteArrayOf(0x00, 0x00, 0x00)

        for (mode in MockVerifySwMode.entries) {
            val mockState = MockSle4442CardState(
                initialPsc = defaultPsc,
                initialErrorCounter = 0x07u,
                verifySwMode = mode,
            )
            val reader = MockCardReader(mockState)
            val device = reader.listReaders().single()
            val conn = reader.connect(device)
            val logger = InMemoryCardLogger { 1000L }
            val card = Sle4442Card(CardType.SLE4442, conn, logger)

            val txBeforeAuth = reader.transmittedApdus.size

            val ex = assertFailsWith<CardException.AuthenticationFailed>(
                "Mode $mode must reject wrong PSC 00 00 00",
            ) {
                card.authenticate(wrongZeroPsc)
            }

            assertFalse(card.isAuthenticated, "Card must NOT be authenticated in mode $mode")
            assertEquals(0x03u.toUByte(), card.securityMemory?.rawErrorCounter)
            assertEquals(2, card.securityMemory?.attemptsRemaining)
            assertEquals(2, ex.attemptsRemaining)
            assertEquals(0x03u.toUByte(), ex.rawErrorCounter)

            val authApdus = reader.transmittedApdus.drop(txBeforeAuth).map { it.toHexString() }
            assertEquals(
                listOf(
                    "FF B1 00 00 04",          // 1. Pre-check Security Memory
                    "FF 20 00 00 03 00 00 00", // 2. VERIFY with 00 00 00
                    "FF B1 00 00 04",          // 3. Post-check Security Memory (EC=03, PSC=00 00 00)
                ),
                authApdus,
                "Unexpected APDU sequence for mode $mode",
            )

            // Subsequent write must be blocked by core without transmitting FF D0
            val countBeforeWrite = reader.transmittedApdus.size
            assertFailsWith<CardException.NotAuthenticated> {
                card.writeBytes(0x20, byteArrayOf(0xAA.toByte()))
            }
            assertEquals(countBeforeWrite, reader.transmittedApdus.size)
        }
    }

    @Test
    fun verify_with_000000_succeeds_when_real_psc_actually_is_000000() = runTest {
        val zeroPsc = byteArrayOf(0x00, 0x00, 0x00)
        val mockState = MockSle4442CardState(initialPsc = zeroPsc, initialErrorCounter = 0x07u)
        val reader = MockCardReader(mockState)
        val conn = reader.connect(reader.listReaders().single())
        val card = Sle4442Card(CardType.SLE4442, conn, InMemoryCardLogger { 1000L })

        val sm = card.authenticate(zeroPsc)
        assertTrue(card.isAuthenticated)
        assertEquals(0x07u.toUByte(), sm.rawErrorCounter)
        assertEquals(3, sm.attemptsRemaining)
    }

    @Test
    fun authenticate_aborts_before_sending_FF20_when_ec_is_zero() = runTest {
        val mockState = MockSle4442CardState(initialErrorCounter = 0x00u)
        val reader = MockCardReader(mockState)
        val conn = reader.connect(reader.listReaders().single())
        val card = Sle4442Card(CardType.SLE4442, conn, InMemoryCardLogger { 1000L })

        assertFailsWith<CardException.CardLocked> {
            card.authenticate(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        }

        val sent = reader.transmittedApdus.map { it.toHexString() }
        assertEquals(listOf("FF B1 00 00 04"), sent)
        assertFalse(sent.any { it.startsWith("FF 20") })
        assertFalse(card.isAuthenticated)
    }

    @Test
    fun three_wrong_attempts_lock_card_and_fourth_never_transmits_verify() = runTest {
        val mockState = MockSle4442CardState(
            initialPsc = byteArrayOf(0x11, 0x22, 0x33),
            initialErrorCounter = 0x07u,
        )
        val reader = MockCardReader(mockState)
        val conn = reader.connect(reader.listReaders().single())
        val card = Sle4442Card(CardType.SLE4442, conn, InMemoryCardLogger { 1000L })

        val wrong = byteArrayOf(0x99.toByte(), 0x99.toByte(), 0x99.toByte())
        assertFailsWith<CardException.AuthenticationFailed> { card.authenticate(wrong) }
        assertEquals(2, card.securityMemory?.attemptsRemaining)

        assertFailsWith<CardException.AuthenticationFailed> { card.authenticate(wrong) }
        assertEquals(1, card.securityMemory?.attemptsRemaining)

        assertFailsWith<CardException.AuthenticationFailed> { card.authenticate(wrong) }
        assertEquals(0, card.securityMemory?.attemptsRemaining)

        val countBeforeFourth = reader.transmittedApdus.size
        assertFailsWith<CardException.CardLocked> { card.authenticate(wrong) }
        assertEquals(
            listOf("FF B1 00 00 04"),
            reader.transmittedApdus.drop(countBeforeFourth).map { it.toHexString() },
        )
    }

    @Test
    fun recover_psc_safe_never_consumes_attempts() = runTest {
        val psc = byteArrayOf(0x12, 0x34, 0x56)
        val mockState = MockSle4442CardState(initialPsc = psc, initialErrorCounter = 0x07u)
        val reader = MockCardReader(mockState)
        val conn = reader.connect(reader.listReaders().single())
        val card = Sle4442Card(CardType.SLE4442, conn, InMemoryCardLogger { 1000L })

        // Pre-auth: PSC is masked (00 00 00), safe recovery rejects without sending FF 20
        assertFailsWith<CardException.PscUnreadable> { card.recoverPscSafe() }
        assertEquals(0x07u.toUByte(), mockState.errorCounter)
        assertFalse(reader.transmittedApdus.any { it[1] == 0x20.toByte() })

        // Post-auth: PSC is visible in security memory
        card.authenticate(psc)
        val recovered = card.recoverPscSafe()
        assertContentEquals(psc, recovered.rawPscBytes)
    }

    @Test
    fun write_protect_and_change_psc_enforce_auth_confirmation_and_logging() = runTest {
        val initialPsc = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        val mem = ByteArray(256) { 0xFF.toByte() }
        mem[0] = 0xA2.toByte()
        mem[1] = 0x13
        val mockState = MockSle4442CardState(initialMemory = mem, initialPsc = initialPsc)
        val reader = MockCardReader(mockState)
        val conn = reader.connect(reader.listReaders().single())
        val logger = InMemoryCardLogger { 1000L }
        val card = Sle4442Card(CardType.SLE4442, conn, logger)

        card.readAll()

        // Unauthenticated write / protect / changePsc all blocked
        assertFailsWith<CardException.NotAuthenticated> { card.writeBytes(32, byteArrayOf(0x41)) }
        assertFailsWith<CardException.NotAuthenticated> { card.protectBytes(listOf(5), confirmed = true) }
        assertFailsWith<CardException.NotAuthenticated> { card.changePsc(byteArrayOf(0x11, 0x22, 0x33)) }

        card.authenticate(initialPsc)

        // Protect requires explicit confirmation
        assertFailsWith<CardException.ConfirmationRequired> {
            card.protectBytes(listOf(0, 1), confirmed = false)
        }
        card.protectBytes(listOf(0, 1), confirmed = true)
        assertTrue(card.protectionMap!!.isProtected(0))
        assertTrue(card.protectionMap!!.isProtected(1))
        // Verify compare-and-protect sent actual memory bytes (0xA2, 0x13), not hardcoded 0xFF
        val protectApdus = reader.transmittedApdus
            .filter { it.size == 6 && it[1] == 0xD1.toByte() }
            .map { it.toHexString() }
        assertEquals(
            listOf("FF D1 00 00 01 A2", "FF D1 00 01 01 13"),
            protectApdus,
        )

        // Writing protected byte is blocked before APDU
        assertFailsWith<CardException.ProtectedByteWrite> {
            card.writeBytes(0, byteArrayOf(0x00))
        }

        // Differential write only writes modified bytes
        val edited = card.mainMemory
        edited[32] = 0x48
        edited[33] = 0x49
        val writtenRanges = card.writeChanges(edited)
        assertEquals(listOf(32..33), writtenRanges)
        assertEquals(0x48.toByte(), mockState.mainMemory[32])
        assertEquals(0x49.toByte(), mockState.mainMemory[33])
        assertTrue(logger.entries.value.any { it.level == LogLevel.WRITE })

        // Change PSC and verify new PSC on reconnect
        val newPsc = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        card.changePsc(newPsc)
        conn.close()

        val conn2 = reader.connect(reader.listReaders().single())
        val card2 = Sle4442Card(CardType.SLE4442, conn2, logger)
        assertFailsWith<CardException.AuthenticationFailed> { card2.authenticate(initialPsc) }
        card2.authenticate(newPsc)
        assertTrue(card2.isAuthenticated)
    }
}
