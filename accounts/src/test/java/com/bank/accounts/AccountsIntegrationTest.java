package com.bank.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

import com.bank.accounts.dto.CustomerDto;
import com.bank.accounts.entity.Accounts;
import com.bank.accounts.loan.LoanDisbursementListener;
import com.bank.accounts.loan.LoanMessages.DisbursementRequested;
import com.bank.accounts.outbox.OutboxEvent;
import com.bank.accounts.outbox.OutboxRepository;
import com.bank.accounts.repository.AccountsRepository;
import com.bank.accounts.repository.CustomerRepository;
import com.bank.accounts.service.AccountService;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Gerçek MySQL (konteyner) ve test içinde açılan Kafka ile outbox, eşzamanlılık, kredi yatırma ve
 * SOAP.
 */
@Testcontainers(disabledWithoutDocker = true)
@EmbeddedKafka(partitions = 3, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@DirtiesContext // uygulama, veritabanı konteynerinden önce kapansın
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {"eureka.client.enabled=false", "spring.cloud.config.enabled=false"})
class AccountsIntegrationTest {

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

  @Autowired private AccountService accountService;
  @Autowired private LoanDisbursementListener disbursementListener;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private AccountsRepository accountsRepository;
  @Autowired private OutboxRepository outboxRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private ConsumerFactory<String, String> consumerFactory;
  @Autowired private TestRestTemplate restTemplate;

  /**
   * İmza denetimi SecurityConfigTest'te; burada token'ın kendisi değil, kabul edilmesi gerekiyor.
   */
  @MockBean private JwtDecoder jwtDecoder;

  @Test
  void musteriKaydiOutboxUzerindenKafkayaUlasir() {
    String mobile = newCustomer();

    assertThat(readUntil("customer.registered", mobile)).contains(mobile);
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(
            () ->
                assertThat(eventsOf(mobile))
                    .hasSize(1)
                    .allSatisfy(event -> assertThat(event.getPublishedAt()).isNotNull()));
  }

  @Test
  void islemGeriAlinirsaMusteriDeOlayDaKalmaz() {
    String mobile = randomMobile();

    assertThatThrownBy(
            () ->
                transactionTemplate.executeWithoutResult(
                    status -> {
                      accountService.createAccount(customer(mobile));
                      throw new IllegalStateException("commit'ten once hata");
                    }))
        .isInstanceOf(IllegalStateException.class);

    assertThat(customerRepository.findByCustomerMobileNumber(mobile)).isEmpty();
    assertThat(eventsOf(mobile)).isEmpty();
  }

  @Test
  void ayniTelefonlaAyniAndaGelenKayitlardanYalnizcaBiriAcilir() throws Exception {
    String mobile = randomMobile();

    int succeeded = runTogether(8, i -> accountService.createAccount(customer(mobile)));

    assertThat(succeeded).isEqualTo(1);
    assertThat(customerRepository.findByCustomerMobileNumber(mobile)).isPresent();
    assertThat(eventsOf(mobile)).hasSize(1);
  }

  @Test
  void ayniKrediIkiKezGelirseBakiyeBirKezArtar() {
    String mobile = newCustomer();
    DisbursementRequested request = disbursement(mobile, "100000.00");

    disbursementListener.onDisbursementRequested(request);
    disbursementListener.onDisbursementRequested(request);

    assertThat(accountOf(mobile).getBalance()).isEqualByComparingTo("100000.00");
  }

  @Test
  void ayniAndaYatanKredilerinHicbiriKaybolmaz() throws Exception {
    String mobile = newCustomer();

    int succeeded =
        runTogether(
            8, i -> disbursementListener.onDisbursementRequested(disbursement(mobile, "10.00")));

    assertThat(succeeded).isEqualTo(8);
    assertThat(accountOf(mobile).getBalance()).isEqualByComparingTo("80.00");
  }

  @Test
  void hesabiOlmayanaKrediYatmazVeBasarisizCevapGider() {
    DisbursementRequested request = disbursement(randomMobile(), "100.00");

    disbursementListener.onDisbursementRequested(request);

    assertThat(readUntil("loan.disbursement-result", request.loanId()))
        .contains("\"success\":false");
  }

  @Test
  void soapIleHesapOzetiAlinir() {
    String mobile = newCustomer();
    DisbursementRequested request = disbursement(mobile, "250.00");
    disbursementListener.onDisbursementRequested(request);

    when(jwtDecoder.decode("test"))
        .thenReturn(
            Jwt.withTokenValue("test")
                .header("alg", "none")
                .claim("roles", List.of("USER"))
                .build());

    ResponseEntity<String> found = soap(accountOf(mobile).getAccountNumber());
    ResponseEntity<String> unknown = soap("0000000000");

    assertThat(found.getStatusCode().value()).isEqualTo(200);
    assertThat(found.getBody()).contains("250.00").contains(request.loanId());
    assertThat(unknown.getBody()).contains("Fault").contains("Hesap bulunamadi");
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth("test");
    ResponseEntity<String> wsdl =
        restTemplate.exchange(
            "/ws/statement.wsdl", HttpMethod.GET, new HttpEntity<>(headers), String.class);
    assertThat(wsdl.getBody()).contains("getStatementRequest");
    assertThat(
            restTemplate.getForEntity("/ws/statement.wsdl", String.class).getStatusCode().value())
        .isEqualTo(401);
  }

  private ResponseEntity<String> soap(String accountNumber) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.TEXT_XML);
    headers.setBearerAuth("test");
    String body =
        """
        <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
            xmlns:s="http://bank.com/accounts/statement">
          <soapenv:Body>
            <s:getStatementRequest><s:accountNumber>%s</s:accountNumber></s:getStatementRequest>
          </soapenv:Body>
        </soapenv:Envelope>
        """
            .formatted(accountNumber);
    return restTemplate.postForEntity("/ws", new HttpEntity<>(body, headers), String.class);
  }

  private String newCustomer() {
    String mobile = randomMobile();
    accountService.createAccount(customer(mobile));
    return mobile;
  }

  private Accounts accountOf(String mobile) {
    String customerId =
        customerRepository.findByCustomerMobileNumber(mobile).orElseThrow().getCustomerId();
    return accountsRepository.findByCustomerId(customerId).orElseThrow();
  }

  private List<OutboxEvent> eventsOf(String key) {
    return outboxRepository.findAll().stream()
        .filter(event -> event.getMessageKey().equals(key))
        .toList();
  }

  /** Konuyu baştan okur ve anahtarı verilen mesajı bekler. */
  private String readUntil(String topic, String key) {
    try (Consumer<String, String> consumer =
        consumerFactory.createConsumer(UUID.randomUUID().toString(), "test")) {
      consumer.subscribe(List.of(topic));
      long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
      while (System.nanoTime() < deadline) {
        for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
          if (key.equals(record.key())) {
            return record.value();
          }
        }
      }
    }
    throw new AssertionError(topic + " konusunda mesaj yok: " + key);
  }

  private static CustomerDto customer(String mobile) {
    return new CustomerDto("Deneme Musteri", "deneme@example.com", mobile);
  }

  private static DisbursementRequested disbursement(String mobile, String amount) {
    return new DisbursementRequested(
        UUID.randomUUID().toString(), UUID.randomUUID().toString(), mobile, new BigDecimal(amount));
  }

  private static String randomMobile() {
    return Long.toString(ThreadLocalRandom.current().nextLong(5_000_000_000L, 6_000_000_000L));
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
