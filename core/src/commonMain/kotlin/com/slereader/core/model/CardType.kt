package com.slereader.core.model

/**
 * Supported synchronous memory card families.
 *
 * Memory sizes, PSC lengths, and error counter widths are derived from the
 * Infineon SLE4442 / SLE4428 datasheets.
 */
enum class CardType(
    val displayName: String,
    val memorySizeBytes: Int?,
    val pscLengthBytes: Int?,
    val protectionBitCount: Int?,
    val maxErrorAttempts: Int?,
    val acsSelectCode: Byte?,
) {
    SLE4442(
        displayName = "SLE4442",
        memorySizeBytes = 256,
        pscLengthBytes = 3,
        protectionBitCount = 32,
        maxErrorAttempts = 3,
        acsSelectCode = 0x06,
    ),
    SLE5542(
        displayName = "SLE5542",
        memorySizeBytes = 256,
        pscLengthBytes = 3,
        protectionBitCount = 32,
        maxErrorAttempts = 3,
        acsSelectCode = 0x06,
    ),
    SLE4428(
        displayName = "SLE4428",
        memorySizeBytes = 1024,
        pscLengthBytes = 2,
        protectionBitCount = 1024,
        maxErrorAttempts = 8,
        acsSelectCode = 0x05,
    ),
    SLE5528(
        displayName = "SLE5528",
        memorySizeBytes = 1024,
        pscLengthBytes = 2,
        protectionBitCount = 1024,
        maxErrorAttempts = 8,
        acsSelectCode = null, // TODO: verify ACR39U card-type select vs 3WBP framing before enabling
    ),
    UNKNOWN(
        displayName = "UNKNOWN",
        memorySizeBytes = null,
        pscLengthBytes = null,
        protectionBitCount = null,
        maxErrorAttempts = null,
        acsSelectCode = null,
    );

    val is2WireFamily: Boolean
        get() = this == SLE4442 || this == SLE5542

    val is3WireFamily: Boolean
        get() = this == SLE4428 || this == SLE5528
}
