package com.bank.accounts.event;

import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/** {@code customer.registered} konusuna olay yayınlar. */
@Component
public class CustomerEventPublisher {

  private static final Logger log = LoggerFactory.getLogger(CustomerEventPublisher.class);

  private final KafkaTemplate<String, Object> kafkaTemplate;
  private final String topic;

  public CustomerEventPublisher(
      KafkaTemplate<String, Object> kafkaTemplate,
      @Value("${app.kafka.customer-registered-topic}") String topic) {
    this.kafkaTemplate = kafkaTemplate;
    this.topic = topic;
  }

  /**
   * Anahtar olarak telefon numarası kullanılıyor: aynı müşterinin olayları aynı bölüme (partition)
   * düşer, böylece o müşteri için sıra korunur. Anahtar verilmezse olaylar bölümlere dağılır ve
   * sıra garantisi kalmaz.
   *
   * <p>Gönderim asenkron. Broker'a yazılamazsa olay kaybolur; kalıcı çözüm olayı veritabanına yazıp
   * ayrı bir işle göndermek (outbox). Bu projede davranışı görünür kılmak için log var.
   */
  public void publishCustomerRegistered(
      String customerId, String mobileNumber, String accountNumber) {
    CustomerRegisteredEvent event =
        new CustomerRegisteredEvent(
            UUID.randomUUID().toString(), customerId, mobileNumber, accountNumber, Instant.now());

    kafkaTemplate
        .send(topic, mobileNumber, event)
        .whenComplete(
            (result, failure) -> {
              if (failure != null) {
                log.error("customer.registered yayinlanamadi: {}", event.eventId(), failure);
              } else {
                log.info(
                    "customer.registered yayinlandi: eventId={} partition={} offset={}",
                    event.eventId(),
                    result.getRecordMetadata().partition(),
                    result.getRecordMetadata().offset());
              }
            });
  }
}
