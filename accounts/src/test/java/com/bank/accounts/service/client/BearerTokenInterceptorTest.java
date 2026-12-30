package com.bank.accounts.service.client;

import static org.assertj.core.api.Assertions.assertThat;

import feign.RequestTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class BearerTokenInterceptorTest {

  private final BearerTokenInterceptor interceptor = new BearerTokenInterceptor();

  @AfterEach
  void clearUser() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void gelenTokenDigerServiseTasinir() {
    Jwt jwt = Jwt.withTokenValue("gelen-token").header("alg", "RS256").subject("calisan").build();
    SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    RequestTemplate request = new RequestTemplate();

    interceptor.apply(request);

    assertThat(request.headers().get("Authorization")).containsExactly("Bearer gelen-token");
  }

  @Test
  void kullaniciYoksaBaslikEklenmez() {
    RequestTemplate request = new RequestTemplate();

    interceptor.apply(request);

    assertThat(request.headers()).doesNotContainKey("Authorization");
  }
}
