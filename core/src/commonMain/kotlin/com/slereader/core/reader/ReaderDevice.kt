package com.slereader.core.reader

/**
 * Abstract representation of a smart card reader device (PC/SC or USB Host).
 */
data class ReaderDevice(
    val id: String,
    val name: String,
) {
    val isAcsPreferred: Boolean
        get() {
            val upper = name.uppercase()
            return "ACS" in upper || "ACR" in upper
        }
}
