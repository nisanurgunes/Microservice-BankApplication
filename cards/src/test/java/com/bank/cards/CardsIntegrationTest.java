package com.bank.cards;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.bank.cards.entity.Cards;
import com.bank.cards.event.CustomerRegisteredEvent;
import com.bank.cards.repository.CardsRepository;
import com.bank.cards.repository.ProcessedEventRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** Gerçek MySQL (konteyner) ve test içinde açılan Kafka ile kart açma. */
@Testcontainers(disabledWithoutDocker = true)
@EmbeddedKafka(partitions = 3, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@DirtiesContext // uygulama, veritabanı konteynerinden önce kapansın
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {"eureka.client.enabled=false", "spring.cloud.config.enabled=false"})
class CardsIntegrationTest {

  // Veri dosyaları bellekte: disk yavaşken MySQL'in açılması dakikalar sürüyor.
  @Container
  static final MySQLContainer MYSQL =
      new MySQLContainer("mysql:26.10.0")
          .withTmpFs(Map.of("/var/lib/mysql", "rw"))
          .withCommand("--skip-log-bin", "--performance-schema=OFF")
          .withStartupTimeoutSeconds(300);

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
    registry.add("spring.datasource.username", MYSQL::getUsername);
    registry.add("spring.datasource.password", MYSQL::getPassword);
  }

  @Autowired private KafkaTemplate<String, Object> kafkaTemplate;
  @Autowired private KafkaListenerEndpointRegistry listeners;
  @Autowired private CardsRepository cardsRepository;
  @Autowired private ProcessedEventRepository processedEventRepository;

  @Test
  void ucBolumuUcThreadOkur() {
    var container =
        (ConcurrentMessageListenerContainer<?, ?>)
            listeners.getListenerContainers().iterator().next();

    await()
        .atMost(Duration.ofSeconds(60))
        .untilAsserted(
            () ->
                assertThat(container.getContainers())
                    .hasSize(3)
                    .allSatisfy(c -> assertThat(c.getAssignedPartitions()).hasSize(1)));
  }

  @Test
  void ayniOlayIkiKezGelirseTekKartAcilir() {
    CustomerRegisteredEvent event = event("5550000001");
    CustomerRegisteredEvent last = event("5550000001");

    kafkaTemplate.send("customer.registered", event.mobileNumber(), event);
    kafkaTemplate.send("customer.registered", event.mobileNumber(), event);
    kafkaTemplate.send("customer.registered", last.mobileNumber(), last);

    // Aynı anahtar aynı bölüme düşer; sonuncusu işlendiyse öncekiler de işlenmiştir.
    await()
        .atMost(Duration.ofSeconds(60))
        .until(() -> processedEventRepository.existsById(last.eventId()));
    assertThat(cardsRepository.findAll())
        .filteredOn(card -> card.getCustomerMobileNumber().equals("5550000001"))
        .hasSize(1);
  }

  @Test
  void eskiSurumuKaydetmekReddedilir() {
    Cards card = new Cards();
    card.setCustomerMobileNumber("5550000002");
    card.setCardNumber("123456789012");
    card.setTotalLimit(BigDecimal.TEN);
    card.setAmountUsed(BigDecimal.ZERO);
    card.setAvailableAmount(BigDecimal.TEN);
    String id = cardsRepository.save(card).getCardId();
    Cards first = cardsRepository.findById(id).orElseThrow();
    Cards second = cardsRepository.findById(id).orElseThrow();

    first.setAmountUsed(BigDecimal.ONE);
    cardsRepository.save(first);
    second.setAmountUsed(BigDecimal.TWO);

    assertThatThrownBy(() -> cardsRepository.save(second))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  private static CustomerRegisteredEvent event(String mobile) {
    return new CustomerRegisteredEvent(
        UUID.randomUUID().toString(), "customer-1", mobile, "1234567890", Instant.now());
  }
}
