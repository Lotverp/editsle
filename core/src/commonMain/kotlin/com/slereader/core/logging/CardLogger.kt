package com.slereader.core.logging

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

enum class LogLevel {
    INFO,
    APDU_TX,
    APDU_RX,
    WRITE,
    SECURITY,
    WARN,
    ERROR,
}

data class LogEntry(
    val timestampEpochMs: Long,
    val level: LogLevel,
    val message: String,
    val messageKey: String? = null,
    val id: Long = 0L,
)

interface CardLogger {
    fun log(level: LogLevel, message: String, messageKey: String? = null)

    fun info(message: String, messageKey: String? = null) = log(LogLevel.INFO, message, messageKey)
    fun warn(message: String, messageKey: String? = null) = log(LogLevel.WARN, message, messageKey)
    fun error(message: String, messageKey: String? = null) = log(LogLevel.ERROR, message, messageKey)
    fun write(message: String, messageKey: String? = null) = log(LogLevel.WRITE, message, messageKey)
    fun security(message: String, messageKey: String? = null) = log(LogLevel.SECURITY, message, messageKey)
}

@OptIn(ExperimentalTime::class)
class InMemoryCardLogger(
    private val clockEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : CardLogger {

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()
    private val nextId = MutableStateFlow(0L)

    override fun log(level: LogLevel, message: String, messageKey: String?) {
        val entry = LogEntry(
            timestampEpochMs = clockEpochMs(),
            level = level,
            message = message,
            messageKey = messageKey,
            id = nextId.updateAndGet { it + 1L },
        )
        _entries.update { current ->
            if (current.size >= MAX_ENTRIES) {
                current.drop(current.size - MAX_ENTRIES + 1) + entry
            } else {
                current + entry
            }
        }
    }

    fun clear() {
        _entries.value = emptyList()
    }

    companion object {
        const val MAX_ENTRIES = 2000
    }
}
