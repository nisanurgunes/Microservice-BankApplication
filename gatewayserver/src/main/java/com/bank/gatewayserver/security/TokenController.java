package com.bank.gatewayserver.security;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Kullanıcı adı ve şifreyi denetler, süreli bir token verir. */
@RestController
public class TokenController {

  private final AuthenticationManager authenticationManager;
  private final JwtEncoder jwtEncoder;
  private final SecurityProperties properties;
  private final Map<String, Object> publicKeys;

  public TokenController(
      AuthenticationManager authenticationManager,
      JwtEncoder jwtEncoder,
      SecurityProperties properties,
      RSAKey jwtKey) {
    this.authenticationManager = authenticationManager;
    this.jwtEncoder = jwtEncoder;
    this.properties = properties;
    this.publicKeys = new JWKSet(jwtKey.toPublicJWK()).toJSONObject();
  }

  public record TokenRequest(String username, String password) {}

  public record TokenResponse(String accessToken, String tokenType, long expiresIn) {}

  @PostMapping("/auth/token")
  public TokenResponse createToken(@RequestBody TokenRequest request) {
    Authentication user =
        authenticationManager.authenticate(
            UsernamePasswordAuthenticationToken.unauthenticated(
                request.username(), request.password()));
    List<String> roles =
        user.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .map(role -> role.substring("ROLE_".length()))
            .toList();
    Instant now = Instant.now();
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(SecurityConfig.ISSUER)
            .subject(user.getName())
            .issuedAt(now)
            .expiresAt(now.plus(properties.tokenTtl()))
            .claim(SecurityConfig.ROLES_CLAIM, roles)
            .build();
    JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
    String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    return new TokenResponse(token, "Bearer", properties.tokenTtl().toSeconds());
  }

  /** Servislerin token denetlemek için okuduğu açık anahtar. */
  @GetMapping("/auth/jwks")
  public Map<String, Object> publicKeys() {
    return publicKeys;
  }

  /** Kullanıcı adı mı şifre mi yanlış söylenmez; yoksa kullanıcı adları denenerek bulunabilir. */
  @ExceptionHandler(AuthenticationException.class)
  public ProblemDetail handleLoginFailure() {
    return ProblemDetail.forStatusAndDetail(
        HttpStatus.UNAUTHORIZED, "Kullanici adi veya sifre hatali");
  }
}
