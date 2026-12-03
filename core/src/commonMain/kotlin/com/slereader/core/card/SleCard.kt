package com.slereader.core.card

import com.slereader.core.model.CardSnapshot
import com.slereader.core.model.CardType
import com.slereader.core.model.ChipInfo
import com.slereader.core.model.Page16
import com.slereader.core.model.ProtectionMap
import com.slereader.core.model.SecurityMemory

/**
 * Common contract for synchronous SLE card drivers (`SLE4442`/`SLE5542`, `SLE4428`).
 *
 * All write, protect, and PSC-change operations enforce `isAuthenticated == true`
 * inside `core` regardless of UI state.
 */
interface SleCard {
    val cardType: CardType
    val memorySize: Int
    val pscLength: Int
    val isAuthenticated: Boolean
    val mainMemory: ByteArray
    val pages: List<Page16>
    val protectionMap: ProtectionMap?
    val securityMemory: SecurityMemory?

    suspend fun readAll(): ByteArray
    suspend fun readRange(addr: Int, length: Int): ByteArray
    suspend fun readPage(addrFrom: Int): Page16
    suspend fun readProtectionMap(): ProtectionMap
    suspend fun readSecurityMemory(): SecurityMemory?

    /**
     * Verifies [psc] against the card and validates hardware state post-AUTH.
     * Never falls back to accepting `SW1=90` blindly.
     */
    suspend fun authenticate(psc: ByteArray): SecurityMemory

    /**
     * Read-only safe PSC inspection (supported on SLE4442/SLE5542 only).
     * Never transmits `VERIFY_PSC` and never consumes error counter attempts.
     */
    suspend fun recoverPscSafe(): SecurityMemory

    suspend fun writeBytes(addr: Int, data: ByteArray)
    suspend fun writePage(page: Page16)

    /**
     * Differential write: compares [newMemory] against cached [mainMemory] and transmits
     * only modified contiguous byte ranges (max 16 bytes per APDU).
     * Returns the list of written address ranges.
     */
    suspend fun writeChanges(newMemory: ByteArray): List<IntRange>

    /**
     * Irreversibly sets OTP protection bits for [indices].
     * Requires [confirmed] = `true`; otherwise throws [com.slereader.core.model.CardException.ConfirmationRequired].
     */
    suspend fun protectBytes(indices: List<Int>, confirmed: Boolean)

    suspend fun changePsc(newPsc: ByteArray)

    fun decodeChipInfo(): ChipInfo
    fun snapshot(): CardSnapshot
}
