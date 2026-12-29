package com.bank.cards.event;

import com.bank.cards.entity.ProcessedEvent;
import com.bank.cards.repository.ProcessedEventRepository;
import com.bank.cards.service.CardCreationResult;
import com.bank.cards.service.CardsService;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Yeni kaydolan musteri icin baslangic karti acar.
 *
 * <p>Tuketici idempotent: olay kimligi {@code processed_events} tablosunda tutuluyor ve kart ile
 * ayni islemde yaziliyor. Ayni olay tekrar gelirse is yapilmadan donuluyor.
 */
@Component
public class CustomerRegisteredListener {

  private static final Logger log = LoggerFactory.getLogger(CustomerRegisteredListener.class);
  private static final String EVENT_TYPE = "customer.registered";

  private final CardsService cardsService;
  private final ProcessedEventRepository processedEventRepository;

  public CustomerRegisteredListener(
      CardsService cardsService, ProcessedEventRepository processedEventRepository) {
    this.cardsService = cardsService;
    this.processedEventRepository = processedEventRepository;
  }

  @KafkaListener(topics = "${app.kafka.customer-registered-topic}")
  @Transactional
  public void onCustomerRegistered(CustomerRegisteredEvent event) {
    validate(event);

    // Once kontrol, sonra yazma: iki tuketici ayni olayi ayni anda alirsa ikincisi birincil
    // anahtar ihlali alir, yeniden denemede bu kontrol onu yakalar ve is tekrar yapilmaz.
    if (processedEventRepository.existsById(event.eventId())) {
      log.info("Olay zaten islenmis, atlaniyor: eventId={}", event.eventId());
      return;
    }

    CardCreationResult created = cardsService.createCardIfAbsent(event.mobileNumber());
    processedEventRepository.save(new ProcessedEvent(event.eventId(), EVENT_TYPE, Instant.now()));
    String outcome =
        switch (created) {
          case CardCreationResult.Created a -> "kart acildi";
          case CardCreationResult.AlreadyExists b -> "kart zaten vardi";
        };
    log.info(
        "Olay islendi: eventId={} mobileNumber={} sonuc={}",
        event.eventId(),
        event.mobileNumber(),
        outcome);
  }

  /**
   * Eksik alanli bir olay yeniden denemekle duzelmez, bu yuzden {@code IllegalArgumentException}
   * yeniden denenmeyecek hatalar arasinda: dogrudan DLT'ye gidiyor.
   */
  private void validate(CustomerRegisteredEvent event) {
    if (event == null
        || !StringUtils.hasText(event.eventId())
        || !StringUtils.hasText(event.mobileNumber())) {
      throw new IllegalArgumentException("Gecersiz customer.registered olayi: " + event);
    }
  }
}
