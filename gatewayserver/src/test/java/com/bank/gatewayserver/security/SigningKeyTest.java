package com.bank.gatewayserver.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.RSAKey;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class SigningKeyTest {

  @Test
  void pemAnahtariOkunurVeKimligiHerSeferindeAynidir() throws Exception {
    KeyPair pair = newPair(2048);

    RSAKey first = SecurityConfig.readKey(pem(pair));
    RSAKey second = SecurityConfig.readKey(pem(pair));

    assertThat(first.toRSAPublicKey().getModulus())
        .isEqualTo(((RSAPublicKey) pair.getPublic()).getModulus());
    assertThat(first.getKeyID()).isEqualTo(second.getKeyID()).isNotBlank();
  }

  @Test
  void kisaVeyaBozukAnahtarlaAcilmaz() throws Exception {
    String weak = pem(newPair(1024));

    assertThatThrownBy(() -> SecurityConfig.readKey(weak)).hasMessageContaining("2048");
    assertThatThrownBy(() -> SecurityConfig.readKey("anahtar-degil"))
        .hasMessageContaining("JWT_PRIVATE_KEY")
        .hasMessageNotContaining("anahtar-degil");
  }

  private static KeyPair newPair(int bits) throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(bits);
    return generator.generateKeyPair();
  }

  private static String pem(KeyPair pair) {
    byte[] newLine = "\n".getBytes(StandardCharsets.UTF_8);
    return "-----BEGIN PRIVATE KEY-----\n"
        + Base64.getMimeEncoder(64, newLine).encodeToString(pair.getPrivate().getEncoded())
        + "\n-----END PRIVATE KEY-----\n";
  }
}
