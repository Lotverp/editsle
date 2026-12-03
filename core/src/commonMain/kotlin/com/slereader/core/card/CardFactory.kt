package com.slereader.core.card

import com.slereader.core.logging.CardLogger
import com.slereader.core.model.CardException
import com.slereader.core.model.CardType
import com.slereader.core.reader.CardConnection

object CardFactory {
    fun create(
        cardType: CardType,
        connection: CardConnection,
        logger: CardLogger,
    ): SleCard = when (cardType) {
        CardType.SLE4442 -> Sle4442Card(CardType.SLE4442, connection, logger)
        CardType.SLE5542 -> Sle4442Card(CardType.SLE5542, connection, logger)
        CardType.SLE4428 -> Sle4428Card(connection, logger)
        CardType.SLE5528 -> throw CardException.UnsupportedCardType(
            cardType = CardType.SLE5528,
            message = "SLE5528 is disabled pending hardware protocol verification (3WBP vs ACS).",
        )
        CardType.UNKNOWN -> throw CardException.UnsupportedCardType(CardType.UNKNOWN)
    }
}
