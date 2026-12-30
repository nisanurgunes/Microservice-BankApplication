package com.bank.accounts.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin.NewTopics;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.converter.RecordMessageConverter;
import org.springframework.kafka.support.converter.StringJsonMessageConverter;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Konuları uygulama açılışında oluşturur. Üç bölüm (partition), tek kopya (replica): tek düğümlü
 * geliştirme kurulumunda kopya sayısı 1'den büyük olamaz.
 */
@Configuration
public class KafkaTopicConfig {

  @Bean
  public NewTopics accountTopics(
      @Value("${app.kafka.customer-registered-topic}") String customerRegistered,
      @Value("${app.kafka.disbursement-requested-topic}") String disbursementRequested,
      @Value("${app.kafka.disbursement-result-topic}") String disbursementResult) {
    return new NewTopics(
        topic(customerRegistered),
        topic(disbursementRequested),
        topic(disbursementRequested + ".DLT"),
        topic(disbursementResult));
  }

  /** JSON metnini, dinleyici metodun parametresindeki sınıfa çevirir. */
  @Bean
  public RecordMessageConverter kafkaMessageConverter(ObjectMapper objectMapper) {
    return new StringJsonMessageConverter(objectMapper);
  }

  /** Bir saniye arayla iki ek deneme; yine olmazsa kayıt DLT'ye gider ve kuyruk tıkanmaz. */
  @Bean
  public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate) {
    DefaultErrorHandler errorHandler =
        new DefaultErrorHandler(
            new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, exception) -> new TopicPartition(record.topic() + ".DLT", -1)),
            new FixedBackOff(1000L, 2));
    errorHandler.addNotRetryableExceptions(IllegalArgumentException.class);
    return errorHandler;
  }

  private static NewTopic topic(String name) {
    return TopicBuilder.name(name).partitions(3).replicas(1).build();
  }
}
