package com.bank.cards.service;

import com.bank.cards.constants.CardsConstants;
import com.bank.cards.dto.CardSummary;
import com.bank.cards.dto.CardsDto;
import com.bank.cards.entity.Cards;
import com.bank.cards.exception.CardAlreadyExistsException;
import com.bank.cards.exception.ResourceNotFoundException;
import com.bank.cards.mapper.CardsMapper;
import com.bank.cards.repository.CardsRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@AllArgsConstructor
public class CardsService {

  private CardsRepository cardsRepository;

  public void createCard(String mobileNumber) {
    Optional<Cards> optionalCards = cardsRepository.findByCustomerMobileNumber(mobileNumber);
    if (optionalCards.isPresent()) {
      throw new CardAlreadyExistsException(
          "Card already registered with given mobileNumber " + mobileNumber);
    }
    cardsRepository.save(createNewCard(mobileNumber));
  }

  /**
   * Karti yoksa acar, varsa hicbir sey yapmaz. Olay tuketicisi bunu kullaniyor: ayni olayin ikinci
   * kez gelmesi hata degil, yapilacak is yok demektir. REST ucundaki {@link #createCard} ise
   * cagiran kisiye kartin zaten var oldugunu soylemek icin hata atmaya devam ediyor.
   *
   * @return kart bu cagriyla olustuysa {@code true}
   */
  public CardCreationResult createCardIfAbsent(String mobileNumber) {
    Optional<Cards> existingCard = cardsRepository.findByCustomerMobileNumber(mobileNumber);
    if (existingCard.isPresent()) {
      return new CardCreationResult.AlreadyExists(existingCard.get().getCardId());
    }
    Cards savedCard = cardsRepository.save(createNewCard(mobileNumber));
    return new CardCreationResult.Created(savedCard.getCardId());
  }

  private Cards createNewCard(String mobileNumber) {
    Cards newCard = new Cards();

    long number = ThreadLocalRandom.current().nextLong(100_000_000_000L, 1_000_000_000_000L);
    newCard.setCardNumber(Long.toString(number));

    newCard.setCustomerMobileNumber(mobileNumber);
    newCard.setCardType(Cards.CardType.CREDIT);

    newCard.setTotalLimit(BigDecimal.valueOf(CardsConstants.NEW_CARD_LIMIT));
    newCard.setAmountUsed(new BigDecimal(0));
    newCard.setAvailableAmount(newCard.getTotalLimit());

    newCard.setCreatedBy("SYSTEM");
    newCard.setCreatedAt(LocalDateTime.now());

    return newCard;
  }

  public CardsDto fetchCard(String mobileNumber) {
    Cards cards =
        cardsRepository
            .findByCustomerMobileNumber(mobileNumber)
            .orElseThrow(() -> new ResourceNotFoundException("Card", "mobileNumber", mobileNumber));
    return CardsMapper.mapToCardsDto(cards);
  }

  public boolean updateCard(CardsDto cardsDto) {
    Cards cards =
        cardsRepository
            .findByCardNumber(cardsDto.cardNumber())
            .orElseThrow(
                () -> new ResourceNotFoundException("Card", "CardNumber", cardsDto.cardNumber()));
    cards.setCustomerMobileNumber(cardsDto.mobileNumber());
    cards.setCardType(Cards.CardType.valueOf(cardsDto.cardType().toUpperCase()));
    cards.setTotalLimit(cardsDto.totalLimit());
    cards.setAmountUsed(cardsDto.amountUsed());
    cards.setAvailableAmount(cardsDto.availableAmount());
    cardsRepository.save(cards);
    return true;
  }

  public boolean deleteCard(String mobileNumber) {
    Cards cards =
        cardsRepository
            .findByCustomerMobileNumber(mobileNumber)
            .orElseThrow(() -> new ResourceNotFoundException("Card", "mobileNumber", mobileNumber));
    cardsRepository.deleteById(cards.getCardId());
    return true;
  }

  public CardSummary getCardSummary() {
    List<Cards> cards = cardsRepository.findAll();
    BigDecimal totalLimit =
        cards.stream()
            .map(card -> card.getTotalLimit())
            .reduce(BigDecimal.ZERO, (sum, limit) -> sum.add(limit));
    Map<Cards.CardType, Long> countByType =
        cards.stream()
            .collect(Collectors.groupingBy(card -> card.getCardType(), Collectors.counting()));

    return new CardSummary(cards.size(), totalLimit, countByType);
  }
}
