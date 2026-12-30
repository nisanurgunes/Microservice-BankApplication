package com.bank.accounts.service.client;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Gelen isteğin token'ını cards ve loans çağrılarına ekler. Böylece onlar da isteği kimin adına
 * yaptığımızı görür ve kendi yetki denetimini yapar.
 */
@Component
public class BearerTokenInterceptor implements RequestInterceptor {

  @Override
  public void apply(RequestTemplate template) {
    if (SecurityContextHolder.getContext().getAuthentication()
        instanceof JwtAuthenticationToken user) {
      template.header(HttpHeaders.AUTHORIZATION, "Bearer " + user.getToken().getTokenValue());
    }
  }
}
