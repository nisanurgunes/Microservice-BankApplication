package com.bank.cards.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Tuketici hata yonetimi.
 *
 * <p>Gecici bir hatada (ornegin veritabani erisilemiyor) kayit bir saniye arayla iki kez daha
 * deneniyor; ucunde de basarisiz olursa kayit {@code <konu>.DLT} konusuna yaziliyor ve tuketici
 * sonraki mesaja geciyor. Boylece tek bir bozuk mesaj butun bolumu (partition) tikamiyor.
 *
 * <p>Gecersiz icerik yeniden denemekle duzelmez: dogrulama hatasi ve cozumlenemeyen JSON dogrudan
 * DLT'ye gidiyor.
 */
@Configuration
public class KafkaConsumerConfig {

  private static final Logger log = LoggerFactory.getLogger(KafkaConsumerConfig.class);

  /**
   * Konu burada da tanimli: cards, accounts'tan once acilirsa Kafka konuyu tek bolumle
   * olusturuyordu ve kartlar gecikiyordu.
   */
  @Bean
  public NewTopic customerRegisteredTopic(
      @Value("${app.kafka.customer-registered-topic}") String topic) {
    return TopicBuilder.name(topic).partitions(3).replicas(1).build();
  }

  @Bean
  public NewTopic customerRegisteredDltTopic(
      @Value("${app.kafka.customer-registered-topic}") String topic) {
    return TopicBuilder.name(topic + ".DLT").partitions(3).replicas(1).build();
  }

  @Bean
  public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, Object> kafkaTemplate) {
    DeadLetterPublishingRecoverer recoverer =
        new DeadLetterPublishingRecoverer(
            kafkaTemplate,
            // -1: bolumu Kafka secsin, DLT konusunun bolum sayisi farkli olabilir.
            (record, exception) -> new TopicPartition(record.topic() + ".DLT", -1));

    DefaultErrorHandler errorHandler =
        new DefaultErrorHandler(
            (record, exception) -> {
              log.warn(
                  "Kayit DLT'ye gonderiliyor: topic={} partition={} offset={} hata={}",
                  record.topic(),
                  record.partition(),
                  record.offset(),
                  exception.getMessage());
              recoverer.accept(record, exception);
            },
            new FixedBackOff(1000L, 2));

    errorHandler.addNotRetryableExceptions(IllegalArgumentException.class);
    return errorHandler;
  }
}
