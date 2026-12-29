package com.bank.accounts.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Konuyu uygulama açılışında oluşturur. Üç bölüm (partition), tek kopya (replica): tek düğümlü
 * geliştirme kurulumunda kopya sayısı 1'den büyük olamaz.
 */
@Configuration
public class KafkaTopicConfig {

  @Bean
  public NewTopic customerRegisteredTopic(
      @Value("${app.kafka.customer-registered-topic}") String topic) {
    return TopicBuilder.name(topic).partitions(3).replicas(1).build();
  }
}
