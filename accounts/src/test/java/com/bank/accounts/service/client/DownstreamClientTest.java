package com.bank.accounts.service.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.bank.accounts.dto.CustomerDetailsDto.PartStatus;
import feign.FeignException;
import feign.Request;
import feign.Request.HttpMethod;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

/** Ayarları application.yml'den okur; böylece gerçek eşikler denenir. */
@SpringJUnitConfig(
    classes = DownstreamClient.class,
    initializers = ConfigDataApplicationContextInitializer.class)
@ImportAutoConfiguration(
    io.github.resilience4j.springboot3.circuitbreaker.autoconfigure.CircuitBreakerAutoConfiguration
        .class)
@TestPropertySource(properties = "spring.cloud.config.enabled=false")
class DownstreamClientTest {

  @Autowired private DownstreamClient client;
  @Autowired private CircuitBreakerRegistry registry;

  @Test
  void surekliHataVerenServisArtikAranmaz() {
    AtomicInteger calls = new AtomicInteger();
    for (int i = 0; i < 30; i++) {
      var part =
          client.fetch(
              "cards",
              () -> {
                calls.incrementAndGet();
                throw new IllegalStateException("servis kapali");
              });
      assertThat(part.status()).isEqualTo(PartStatus.UNAVAILABLE);
    }
    assertThat(calls).hasValue(10);
  }

  @Test
  void kartinHenuzOlmamasiDevreyiAcmaz() {
    Request request = Request.create(HttpMethod.GET, "/api/fetch", Map.of(), null, null, null);
    for (int i = 0; i < 30; i++) {
      var part =
          client.fetch(
              "loans",
              () -> {
                throw new FeignException.NotFound("yok", request, null, null);
              });
      assertThat(part.status()).isEqualTo(PartStatus.NOT_FOUND);
    }
    var ok = client.fetch("loans", () -> ResponseEntity.ok("kredi"));
    assertThat(ok.status()).isEqualTo(PartStatus.READY);
    assertThat(ok.body()).isEqualTo("kredi");
  }
}
