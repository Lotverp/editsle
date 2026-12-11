package com.slereader.ui.state

import com.slereader.core.model.CardType
import kotlinx.serialization.Serializable

@Serializable
data class SavedPinEntry(
    val id: String,
    val label: String,
    val cardType: CardType,
    val pscHex: String,
    val lastUsedEpochMs: Long? = null,
)

@Serializable
data class PinVaultPayload(
    val entries: List<SavedPinEntry> = emptyList(),
)

@Serializable
data class EncryptedVaultEnvelope(
    val version: Int = 1,
    val saltBase64: String,
    val ivBase64: String,
    val ciphertextBase64: String,
)
