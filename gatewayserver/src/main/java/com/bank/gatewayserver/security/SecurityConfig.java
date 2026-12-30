package com.bank.gatewayserver.security;

import com.bank.gatewayserver.security.SecurityProperties.Role;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import jakarta.servlet.DispatcherType;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Dışarıdan gelen her istek burada denetlenir; geçerli token'ı olmayan istek servislere ulaşmaz.
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfig {

  static final String ISSUER = "bank-gateway";
  static final String ROLES_CLAIM = "roles";

  private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);
  private static final int MIN_KEY_BITS = 2048;

  @Bean
  public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    return http
        // Oturum ve çerez yok, token her istekte başlıkta geliyor; bu yüzden CSRF riski de yok.
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth ->
                auth.dispatcherTypeMatchers(DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers(HttpMethod.POST, "/auth/token")
                    .permitAll()
                    // Yalnızca açık anahtar: servisler token'ı bununla denetliyor
                    .requestMatchers(HttpMethod.GET, "/auth/jwks")
                    .permitAll()
                    // Sağlık kontrolü ve Prometheus token gönderemiyor
                    .requestMatchers(HttpMethod.GET, "/actuator/health/**", "/actuator/prometheus")
                    .permitAll()
                    .requestMatchers("/actuator/**", "/cards/summary")
                    .hasRole(Role.ADMIN.name())
                    .requestMatchers(HttpMethod.GET)
                    .hasAnyRole(Role.USER.name(), Role.ADMIN.name())
                    .requestMatchers(HttpMethod.POST, "/*/create", "/ws/**")
                    .hasAnyRole(Role.USER.name(), Role.ADMIN.name())
                    // Güncelleme, silme ve ileride eklenecek diğer her şey
                    .anyRequest()
                    .hasRole(Role.ADMIN.name()))
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
        .build();
  }

  /**
   * İmza anahtarı çifti. Özel yarısı yalnızca gateway'de durur; servisler açık yarısıyla token'ı
   * denetleyebilir ama üretemez.
   */
  @Bean
  public RSAKey jwtKey(SecurityProperties properties) throws JOSEException {
    if (properties.jwtPrivateKey().isBlank()) {
      log.warn(
          "JWT_PRIVATE_KEY verilmedi; gecici anahtar uretildi, yeniden acilista tokenlar gecersiz");
      return new RSAKeyGenerator(MIN_KEY_BITS)
          .keyUse(KeyUse.SIGNATURE)
          .algorithm(JWSAlgorithm.RS256)
          .keyIDFromThumbprint(true)
          .generate();
    }
    return readKey(properties.jwtPrivateKey());
  }

  static RSAKey readKey(String pem) throws JOSEException {
    RSAPublicKey publicKey;
    RSAPrivateCrtKey privateKey;
    try {
      byte[] bytes = pem.strip().getBytes(StandardCharsets.UTF_8);
      privateKey =
          (RSAPrivateCrtKey) RsaKeyConverters.pkcs8().convert(new ByteArrayInputStream(bytes));
      publicKey =
          (RSAPublicKey)
              KeyFactory.getInstance("RSA")
                  .generatePublic(
                      new RSAPublicKeySpec(
                          privateKey.getModulus(), privateKey.getPublicExponent()));
    } catch (GeneralSecurityException | RuntimeException e) {
      // Asıl hata eklenmiyor: mesajında anahtarın bir parçası olabilir
      throw new IllegalStateException("JWT_PRIVATE_KEY okunamadi; PKCS#8 PEM bekleniyor");
    }
    if (publicKey.getModulus().bitLength() < MIN_KEY_BITS) {
      throw new IllegalStateException("JWT_PRIVATE_KEY en az 2048 bit olmali");
    }
    return new RSAKey.Builder(publicKey)
        .privateKey(privateKey)
        .keyUse(KeyUse.SIGNATURE)
        .algorithm(JWSAlgorithm.RS256)
        .keyIDFromThumbprint()
        .build();
  }

  @Bean
  public JwtEncoder jwtEncoder(RSAKey jwtKey) {
    return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwtKey)));
  }

  /** İmzayı, süreyi ve token'ı bizim üretip üretmediğimizi denetler. */
  @Bean
  public JwtDecoder jwtDecoder(RSAKey jwtKey) throws JOSEException {
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(jwtKey.toRSAPublicKey()).build();
    decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
    return decoder;
  }

  @Bean
  public JwtAuthenticationConverter jwtAuthenticationConverter() {
    JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
    authorities.setAuthoritiesClaimName(ROLES_CLAIM);
    authorities.setAuthorityPrefix("ROLE_");
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(authorities);
    return converter;
  }

  @Bean
  public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  /** Şifresi verilmeyen kullanıcı hiç açılmaz: boş şifreyle giriş olmasın. */
  @Bean
  public UserDetailsService userDetailsService(
      SecurityProperties properties, PasswordEncoder passwordEncoder) {
    InMemoryUserDetailsManager users = new InMemoryUserDetailsManager();
    properties
        .users()
        .forEach(
            (name, user) -> {
              if (user.password().isBlank()) {
                log.warn("{} kullanicisinin sifresi verilmedi, bu kullanici acilmadi", name);
                return;
              }
              users.createUser(
                  User.withUsername(name)
                      .password(passwordEncoder.encode(user.password()))
                      .roles(user.role().name())
                      .build());
            });
    return users;
  }

  @Bean
  public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration)
      throws Exception {
    return configuration.getAuthenticationManager();
  }
}
