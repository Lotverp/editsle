package com.slereader.core.model

/**
 * Immutable snapshot of the currently loaded card or BIN dump.
 */
data class CardSnapshot(
    val cardType: CardType,
    val atr: ByteArray?,
    val mainMemory: ByteArray,
    val pages: List<Page16>,
    val protectionMap: ProtectionMap?,
    val securityMemory: SecurityMemory?,
    val isAuthenticated: Boolean,
    val chipInfo: ChipInfo,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CardSnapshot) return false
        return cardType == other.cardType &&
            (atr?.contentEquals(other.atr) ?: (other.atr == null)) &&
            mainMemory.contentEquals(other.mainMemory) &&
            pages == other.pages &&
            protectionMap == other.protectionMap &&
            securityMemory == other.securityMemory &&
            isAuthenticated == other.isAuthenticated &&
            chipInfo == other.chipInfo
    }

    override fun hashCode(): Int {
        var result = cardType.hashCode()
        result = 31 * result + (atr?.contentHashCode() ?: 0)
        result = 31 * result + mainMemory.contentHashCode()
        result = 31 * result + pages.hashCode()
        result = 31 * result + (protectionMap?.hashCode() ?: 0)
        result = 31 * result + (securityMemory?.hashCode() ?: 0)
        result = 31 * result + isAuthenticated.hashCode()
        result = 31 * result + chipInfo.hashCode()
        return result
    }
}
