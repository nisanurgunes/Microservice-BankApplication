package com.bank.gatewayserver;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.JWKSet;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Gateway'in istegi dogru servise ilettigini ve yetkisiz istegi durdurdugunu dogrular. Servislerin
 * yerine, aldigi istegin adresini geri donen kucuk HTTP sunuculari var; Eureka gerekmiyor.
 */
@AutoConfigureObservability // /actuator/prometheus testlerde varsayilan olarak kapali
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "eureka.client.enabled=false",
      "spring.cloud.config.enabled=false",
      "app.security.users.calisan.password=test-calisan",
      "app.security.users.yonetici.password=test-yonetici"
    })
class GatewayRoutingTest {

  private static final HttpServer ACCOUNTS = echoServer("accounts");
  private static final HttpServer CARDS = echoServer("cards");
  private static final HttpServer LOANS = echoServer("loans");

  private static final HttpClient CLIENT = HttpClient.newHttpClient();

  private static volatile String lastAuthorization;

  @LocalServerPort private int port;
  @Autowired private JwtEncoder jwtEncoder;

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
    "/ws/statement.wsdl, accounts /ws/statement.wsdl",
    "/loans/get-info?loanNumber=1, loans /loans/get-info?loanNumber=1"
  })
  void istekDogruServiseVeYolaGider(String requested, String received) throws Exception {
    HttpResponse<String> response = send("GET", requested, login("calisan"), "");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo(received);
  }

  @ParameterizedTest
  @CsvSource({
    // yol, tokensiz, calisan, yonetici
    "GET, /accounts/get-info?accountsId=1, 401, 200, 200",
    "POST, /accounts/create, 401, 200, 200",
    "POST, /loans/create?mobileNumber=5551112233, 401, 200, 200",
    "POST, /ws, 401, 200, 200",
    "PUT, /accounts/update, 401, 403, 200",
    "DELETE, /cards/delete?mobileNumber=5551112233, 401, 403, 200",
    "GET, /cards/summary, 401, 403, 200",
    "GET, /actuator/env, 401, 403, 200",
    "GET, /actuator/health/readiness, 200, 200, 200",
    "GET, /actuator/prometheus, 200, 200, 200"
  })
  void herkesYalnizcaYetkisiOlaniYapar(
      String method, String path, int anonymous, int user, int admin) throws Exception {
    assertThat(send(method, path, null, "{}").statusCode()).isEqualTo(anonymous);
    assertThat(send(method, path, login("calisan"), "{}").statusCode()).isEqualTo(user);
    assertThat(send(method, path, login("yonetici"), "{}").statusCode()).isEqualTo(admin);
  }

  @Test
  void tokenServiseDeIletilir() throws Exception {
    String token = login("calisan");

    send("GET", "/loans/get-info?loanNumber=1", token, "");

    assertThat(lastAuthorization).isEqualTo("Bearer " + token);
  }

  @Test
  void acikAnahtarAdresiOzelAnahtariVermez() throws Exception {
    HttpResponse<String> response = send("GET", "/auth/jwks", null, "");

    assertThat(response.statusCode()).isEqualTo(200);
    Map<String, Object> key = JWKSet.parse(response.body()).getKeys().getFirst().toJSONObject();
    assertThat(key).containsKeys("kid", "n", "e").doesNotContainKeys("d", "p", "q");
  }

  @Test
  void yanlisSifreyeTokenVerilmez() throws Exception {
    String body = "{\"username\":\"calisan\",\"password\":\"yanlis\"}";

    HttpResponse<String> response = send("POST", "/auth/token", null, body);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.body()).doesNotContain("accessToken");
  }

  @Test
  void suresiGecmisBaskasininVeyaOynanmisTokenReddedilir() throws Exception {
    Instant now = Instant.now();
    String valid = token("bank-gateway", now, now.plusSeconds(60));
    String expired = token("bank-gateway", now.minusSeconds(7200), now.minusSeconds(3600));
    String foreign = token("baska-banka", now, now.plusSeconds(60));
    String[] parts = login("calisan").split("\\.");
    String payload =
        new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
            .replace("USER", "ADMIN");
    String tampered =
        parts[0]
            + "."
            + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes())
            + "."
            + parts[2];

    assertThat(send("GET", "/cards/summary", valid, "").statusCode()).isEqualTo(200);
    assertThat(send("GET", "/cards/summary", expired, "").statusCode()).isEqualTo(401);
    assertThat(send("GET", "/cards/summary", foreign, "").statusCode()).isEqualTo(401);
    assertThat(send("GET", "/cards/summary", tampered, "").statusCode()).isEqualTo(401);
  }

  private String token(String issuer, Instant issuedAt, Instant expiresAt) {
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(issuer)
            .subject("test")
            .issuedAt(issuedAt)
            .expiresAt(expiresAt)
            .claim("roles", List.of("ADMIN"))
            .build();
    JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
    return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
  }

  private String login(String username) throws Exception {
    String body = "{\"username\":\"%s\",\"password\":\"test-%s\"}".formatted(username, username);
    HttpResponse<String> response = send("POST", "/auth/token", null, body);
    assertThat(response.statusCode()).isEqualTo(200);
    return new ObjectMapper().readTree(response.body()).get("accessToken").asText();
  }

  private HttpResponse<String> send(String method, String path, String token, String body)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json")
            .method(method, HttpRequest.BodyPublishers.ofString(body));
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    return CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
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
            lastAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
            byte[] body = (name + " " + exchange.getRequestURI()).getBytes(StandardCharsets.UTF_8);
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
