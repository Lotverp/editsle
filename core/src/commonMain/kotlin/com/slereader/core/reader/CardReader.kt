package com.slereader.core.reader

/**
 * Platform-independent card reader abstraction (PC/SC on desktop, USB Host CCID on Android, or mock).
 */
interface CardReader {
    suspend fun listReaders(): List<ReaderDevice>

    suspend fun requestReaderPermission(): List<ReaderDevice> = listReaders()

    suspend fun connect(device: ReaderDevice): CardConnection

    fun selectPreferredReader(readers: List<ReaderDevice>): ReaderDevice? =
        readers.firstOrNull { it.isAcsPreferred } ?: readers.firstOrNull()
}
