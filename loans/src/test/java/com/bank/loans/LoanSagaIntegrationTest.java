package com.bank.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.bank.loans.entity.Loans;
import com.bank.loans.entity.Loans.LoanStatus;
import com.bank.loans.outbox.OutboxRepository;
import com.bank.loans.repository.LoansRepository;
import com.bank.loans.service.LoansService;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** Gerçek MySQL (konteyner) ve test içinde açılan Kafka ile kredi Saga'sı ve Idempotency-Key. */
@Testcontainers(disabledWithoutDocker = true)
@EmbeddedKafka(partitions = 3, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@DirtiesContext // uygulama, veritabanı konteynerinden önce kapansın
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {"eureka.client.enabled=false", "spring.cloud.config.enabled=false"})
class LoanSagaIntegrationTest {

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

  @Autowired private LoansService loansService;
  @Autowired private LoansRepository loansRepository;
  @Autowired private OutboxRepository outboxRepository;
  @Autowired private KafkaTemplate<String, String> kafkaTemplate;

  @Test
  void paraYatincaKrediAktifOlur() {
    Loans loan = newLoan("5550000001");
    assertThat(loan.getStatus()).isEqualTo(LoanStatus.PENDING);
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(
            () ->
                assertThat(outboxRepository.findAll())
                    .filteredOn(event -> event.getPayload().contains(loan.getLoanId()))
                    .singleElement()
                    .satisfies(event -> assertThat(event.getPublishedAt()).isNotNull()));

    reply(loan, true);

    awaitStatus(loan, LoanStatus.ACTIVE);
  }

  @Test
  void paraYatmazsaKrediIptalEdilirVeGecCevapBunuDegistirmez() {
    Loans loan = newLoan("5550000002");

    reply(loan, false);
    awaitStatus(loan, LoanStatus.CANCELLED);
    assertThat(reload(loan).getCancelReason()).isEqualTo("hesap yok");

    reply(loan, true);
    Loans marker = newLoan("5550000003");
    // Aynı anahtarla gönderildiği için aynı bölümde, geç cevaptan sonra işlenir.
    kafkaTemplate.send("loan.disbursement-result", loan.getLoanId(), result(marker, true));
    awaitStatus(marker, LoanStatus.ACTIVE);
    assertThat(reload(loan).getStatus()).isEqualTo(LoanStatus.CANCELLED);
  }

  @Test
  void ayniAnahtarlaAyniAndaGelenIsteklerTekKrediAcar() throws Exception {
    String key = UUID.randomUUID().toString();

    runTogether(8, i -> loansService.createNewLoan("5550000004", key));
    loansService.createNewLoan("5550000004", key);

    assertThat(loansOf("5550000004")).hasSize(1);
  }

  private Loans newLoan(String mobile) {
    loansService.createNewLoan(mobile, null);
    return loansOf(mobile).getFirst();
  }

  private List<Loans> loansOf(String mobile) {
    return loansRepository.findAll().stream()
        .filter(loan -> loan.getCustomerMobileNumber().equals(mobile))
        .toList();
  }

  private Loans reload(Loans loan) {
    return loansRepository.findById(loan.getLoanId()).orElseThrow();
  }

  private void awaitStatus(Loans loan, LoanStatus expected) {
    await()
        .atMost(Duration.ofSeconds(60))
        .untilAsserted(() -> assertThat(reload(loan).getStatus()).isEqualTo(expected));
  }

  private void reply(Loans loan, boolean success) {
    kafkaTemplate.send("loan.disbursement-result", loan.getLoanId(), result(loan, success));
  }

  private static String result(Loans loan, boolean success) {
    return "{\"eventId\":\"%s\",\"loanId\":\"%s\",\"success\":%s,\"reason\":\"hesap yok\"}"
        .formatted(UUID.randomUUID(), loan.getLoanId(), success);
  }

  /** Aynı işi aynı anda birçok thread ile çalıştırır ve başarılı olanları sayar. */
  private static int runTogether(int threads, IntConsumer task) throws Exception {
    AtomicInteger succeeded = new AtomicInteger();
    CountDownLatch start = new CountDownLatch(1);
    try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
      for (int i = 0; i < threads; i++) {
        int index = i;
        pool.submit(
            () -> {
              start.await();
              task.accept(index);
              return succeeded.incrementAndGet();
            });
      }
      start.countDown();
    }
    return succeeded.get();
  }
}
