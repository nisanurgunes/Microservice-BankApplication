package com.bank.cards.dto;

import com.bank.cards.entity.Cards;
import java.math.BigDecimal;
import java.util.Map;

public record CardSummary(
    long cardCount, BigDecimal totalLimit, Map<Cards.CardType, Long> countByType) {}
