package com.slereader.core.model

/**
 * Typed domain exceptions raised by the core card protocol and security layers.
 *
 * Each exception carries an optional i18n [messageKey] matching the original
 * `i18n/<lang>.json` keys where applicable.
 */
sealed class CardException(
    override val message: String,
    val messageKey: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause) {

    class NotAuthenticated(
        message: String = "PIN authentication required first.",
        messageKey: String = "msg.psc_required",
    ) : CardException(message, messageKey)

    class CardLocked(
        message: String = "Card is locked (counter = 0).",
        messageKey: String = "error.card_is_locked",
    ) : CardException(message, messageKey)

    class AuthenticationFailed(
        val attemptsRemaining: Int?,
        val rawErrorCounter: UByte?,
        val sw1: Int? = null,
        val sw2: Int? = null,
        message: String = "Authentication failed.",
        messageKey: String = "log.auth_fail",
    ) : CardException(message, messageKey)

    class InvalidPscFormat(
        val expectedBytes: Int,
        val actualBytes: Int,
        message: String = "Invalid PSC length: expected $expectedBytes bytes, got $actualBytes.",
    ) : CardException(
        message = message,
        messageKey = if (expectedBytes == 3) "error.pin_must_be_3bytes" else "error.psc_must_be_2bytes",
    )

    class InvalidAddress(
        message: String = "Invalid address.",
        messageKey: String = "error.invalid_address",
    ) : CardException(message, messageKey)

    class ProtectedByteWrite(
        val protectedAddresses: List<Int>,
        message: String = "Byte is protected and cannot be written: $protectedAddresses",
        messageKey: String = "log.write_protected",
    ) : CardException(message, messageKey)

    class SecurityAreaProtected(
        val addresses: List<Int>,
        message: String = "Security area addresses cannot be modified via generic write/protect: $addresses",
    ) : CardException(message)

    class ConfirmationRequired(
        message: String = "Explicit user confirmation is required for irreversible protection operation.",
        messageKey: String = "msg.confirm_protection_text",
    ) : CardException(message, messageKey)

    class UnsupportedCardType(
        val cardType: CardType,
        message: String = "Unsupported or unverified card type: ${cardType.displayName}",
        messageKey: String = "error.unsupported_card_type",
    ) : CardException(message, messageKey)

    class PscUnreadable(
        message: String = "PIN is not visible (00 00 00). Cannot recover without consuming attempts.",
        messageKey: String = "log.psc_unreadable",
    ) : CardException(message, messageKey)

    class SwError(
        val sw1: Int,
        val sw2: Int,
        val operation: String,
        message: String = "SW Error ${sw1.toString(16).uppercase().padStart(2, '0')}${sw2.toString(16).uppercase().padStart(2, '0')} in $operation",
        messageKey: String = "log.sw_error",
    ) : CardException(message, messageKey)

    class TransportError(
        message: String,
        messageKey: String = "error.transmit_apdu",
        cause: Throwable? = null,
    ) : CardException(message, messageKey, cause)
}
