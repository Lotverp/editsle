package com.slereader.core.model

data class ChipData(
    val pos: String,
    val nameKey: String,
    val value: String,
    val descKey: String = "",
    val extraSuffix: String = "",
)

/**
 * Complete ISO/IEC 7816-10 header, manufacturer, IC, DIR, and security summary
 * decoded from ATR + memory bytes `0..29` (works for both live cards and BIN files).
 */
data class ChipInfo(
    val atrHex: String?,
    val detectedType: CardType,
    val headerItems: List<ChipData>,
    val manufacturerItems: List<ChipData>,
    val icItems: List<ChipData>,
    val dirItems: List<ChipData>,
    val securityMemory: SecurityMemory?,
)
