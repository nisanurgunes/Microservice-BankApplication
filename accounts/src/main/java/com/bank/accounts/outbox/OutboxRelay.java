package com.bank.accounts.outbox;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Outbox'ta bekleyen olayları sırayla Kafka'ya gönderir.
 *
 * <p>Kafka kapalıysa olay tabloda kalır ve sonraki turda yeniden denenir. Gönderdikten sonra commit
 * edemeden kapanırsak olay ikinci kez gider; bu yüzden tüketiciler idempotent olmak zorunda.
 */
@Component
public class OutboxRelay {

  private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
  private static final Duration RETENTION = Duration.ofDays(7);

  private final OutboxRepository outboxRepository;
  private final KafkaTemplate<String, String> kafkaTemplate;

  public OutboxRelay(
      OutboxRepository outboxRepository, KafkaTemplate<String, String> kafkaTemplate) {
    this.outboxRepository = outboxRepository;
    this.kafkaTemplate = kafkaTemplate;
  }

  /**
   * READ_COMMITTED şart: MySQL'in varsayılan seviyesinde kilitli okuma, tabloya yeni satır
   * eklenmesini de bekletir ve müşteri kaydı Kafka'nın hızına bağlı kalırdı.
   */
  @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:500}")
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void publishPending() {
    for (OutboxEvent event : outboxRepository.findTop100ByPublishedAtIsNullOrderById()) {
      try {
        kafkaTemplate
            .send(event.getTopic(), event.getMessageKey(), event.getPayload())
            .get(10, TimeUnit.SECONDS);
        event.markPublished();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      } catch (Exception e) {
        // Sıra bozulmasın diye burada duruluyor; kalanlar sonraki turda denenecek.
        log.warn(
            "Outbox olayi gonderilemedi, tekrar denenecek: id={} neden={}",
            event.getId(),
            e.toString());
        return;
      }
    }
  }

  @Scheduled(cron = "0 0 3 * * *")
  @Transactional
  public void deleteOldEvents() {
    int deleted = outboxRepository.deletePublishedBefore(Instant.now().minus(RETENTION));
    log.info("Gonderilmis {} eski outbox olayi silindi", deleted);
  }
}
