package com.bank.cards.service;

public sealed interface CardCreationResult {
  record Created(String cardId) implements CardCreationResult {}

  record AlreadyExists(String cardId) implements CardCreationResult {}
}
