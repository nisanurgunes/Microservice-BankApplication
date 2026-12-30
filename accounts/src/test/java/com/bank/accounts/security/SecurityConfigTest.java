package com.bank.accounts.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Gerçek imzalı token'larla güvenlik kurallarını dener. Gateway'in yerine açık anahtarı veren küçük
 * bir sunucu, controller'ların yerine her isteğe 200 dönen {@link AlwaysOk} var; veritabanı
 * gerekmiyor.
 */
@WebMvcTest(properties = "spring.cloud.config.enabled=false")
@ContextConfiguration(classes = {SecurityConfig.class, SecurityConfigTest.AlwaysOk.class})
class SecurityConfigTest {

  private static final RSAKey GATEWAY_KEY = newKey("gateway");
  private static final HttpServer GATEWAY = publicKeyServer();

  @Autowired private MockMvc mockMvc;

  @RestController
  static class AlwaysOk {
    @RequestMapping("/**")
    String ok() {
      return "ok";
    }
  }

  @DynamicPropertySource
  static void gatewayAddress(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
        () -> "http://localhost:" + GATEWAY.getAddress().getPort() + "/auth/jwks");
  }

  @AfterAll
  static void stopGateway() {
    GATEWAY.stop(0);
  }

  @ParameterizedTest
  @CsvSource({
    // yol, tokensiz, calisan, yonetici
    "GET, /accounts/fetch, 401, 200, 200",
    "POST, /accounts/create, 401, 200, 200",
    "POST, /ws, 401, 200, 200",
    "PUT, /accounts/update, 401, 403, 200",
    "DELETE, /accounts/delete, 401, 403, 200",
    "POST, /actuator/shutdown, 401, 403, 200",
    "GET, /actuator/env, 401, 403, 200",
    "GET, /actuator/health/readiness, 200, 200, 200",
    "GET, /actuator/prometheus, 200, 200, 200",
    "GET, /v3/api-docs, 200, 200, 200"
  })
  void herkesYalnizcaYetkisiOlaniYapar(
      String method, String path, int anonymous, int user, int admin) throws Exception {
    assertThat(send(method, path, null)).isEqualTo(anonymous);
    assertThat(send(method, path, validToken("USER"))).isEqualTo(user);
    assertThat(send(method, path, validToken("ADMIN"))).isEqualTo(admin);
  }

  @Test
  void suresiGecmisBaskasininVeyaSahteImzaliTokenReddedilir() throws Exception {
    Instant later = Instant.now().plusSeconds(60);
    Instant hourAgo = Instant.now().minusSeconds(3600);

    assertThat(status(token(GATEWAY_KEY, "bank-gateway", "ADMIN", later))).isEqualTo(200);
    assertThat(status(token(GATEWAY_KEY, "bank-gateway", "ADMIN", hourAgo))).isEqualTo(401);
    assertThat(status(token(GATEWAY_KEY, "baska-banka", "ADMIN", later))).isEqualTo(401);
    assertThat(status(token(newKey("gateway"), "bank-gateway", "ADMIN", later))).isEqualTo(401);
  }

  private int status(String token) throws Exception {
    return send("DELETE", "/accounts/delete", token);
  }

  private int send(String method, String path, String token) throws Exception {
    MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(method), path);
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    MockHttpServletResponse response = mockMvc.perform(request).andReturn().getResponse();
    return response.getStatus();
  }

  private static String validToken(String role) throws Exception {
    return token(GATEWAY_KEY, "bank-gateway", role, Instant.now().plusSeconds(60));
  }

  private static String token(RSAKey key, String issuer, String role, Instant expiresAt)
      throws Exception {
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
            new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject("test")
                .expirationTime(Date.from(expiresAt))
                .claim("roles", List.of(role))
                .build());
    jwt.sign(new RSASSASigner(key));
    return jwt.serialize();
  }

  private static RSAKey newKey(String id) {
    try {
      return new RSAKeyGenerator(2048).keyID(id).generate();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static HttpServer publicKeyServer() {
    try {
      byte[] body =
          new JWKSet(GATEWAY_KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext(
          "/auth/jwks",
          exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
          });
      server.start();
      return server;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
