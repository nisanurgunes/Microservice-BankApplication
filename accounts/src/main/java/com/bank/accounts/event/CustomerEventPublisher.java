package com.bank.accounts.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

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
   * Veritabani islemi (transaction) basariyla tamamlandiktan sonra calisir; islem geri alinirsa hic
   * cagrilmaz.
   *
   * <p>Anahtar olarak telefon numarası kullanılıyor: aynı müşterinin olayları aynı bölüme
   * (partition) düşer, böylece o müşteri için sıra korunur. Anahtar verilmezse olaylar bölümlere
   * dağılır ve sıra garantisi kalmaz.
   *
   * <p>Gönderim asenkron. Broker'a yazılamazsa olay kaybolur; kalıcı çözüm olayı veritabanına yazıp
   * ayrı bir işle göndermek (outbox). Bu projede davranışı görünür kılmak için log var.
   */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void publishCustomerRegistered(CustomerRegisteredEvent event) {
    kafkaTemplate
        .send(topic, event.mobileNumber(), event)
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
