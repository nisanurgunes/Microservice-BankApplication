package com.bank.gatewayserver;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Gateway'in istegi dogru servise ve dogru yola ilettigini dogrular. Servislerin yerine, aldigi
 * istegin adresini geri donen kucuk HTTP sunuculari var; Eureka gerekmiyor.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"eureka.client.enabled=false", "spring.cloud.config.enabled=false"})
class GatewayRoutingTest {

  private static final HttpServer ACCOUNTS = echoServer("accounts");
  private static final HttpServer CARDS = echoServer("cards");
  private static final HttpServer LOANS = echoServer("loans");

  @Autowired private TestRestTemplate restTemplate;

  @DynamicPropertySource
  static void serviceInstances(DynamicPropertyRegistry registry) {
    register(registry, "accounts", ACCOUNTS);
    register(registry, "cards", CARDS);
    register(registry, "loans", LOANS);
  }

  @AfterAll
  static void stopServers() {
    ACCOUNTS.stop(0);
    CARDS.stop(0);
    LOANS.stop(0);
  }

  @ParameterizedTest
  @CsvSource({
    "/cards/fetch?mobileNumber=5551112233, cards /api/fetch?mobileNumber=5551112233",
    "/accounts/get-info?accountsId=1, accounts /accounts/get-info?accountsId=1",
    "/loans/get-info?loanNumber=1, loans /loans/get-info?loanNumber=1"
  })
  void istekDogruServiseVeYolaGider(String requested, String received) {
    ResponseEntity<String> response = restTemplate.getForEntity(requested, String.class);

    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(response.getBody()).isEqualTo(received);
  }

  private static void register(DynamicPropertyRegistry registry, String name, HttpServer server) {
    registry.add(
        "spring.cloud.discovery.client.simple.instances." + name + "[0].uri",
        () -> "http://localhost:" + server.getAddress().getPort());
  }

  private static HttpServer echoServer(String name) {
    try {
      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext(
          "/",
          exchange -> {
            byte[] body =
                (name + " " + exchange.getRequestURI()).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
          });
      server.start();
      return server;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
