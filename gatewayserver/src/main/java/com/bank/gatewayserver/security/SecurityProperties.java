package com.bank.gatewayserver.security;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Giriş ayarları.
 *
 * @param jwtPrivateKey token imza anahtarı (RSA, PKCS#8 PEM). Boşsa açılışta rastgele üretilir.
 * @param tokenTtl token'ın geçerlilik süresi
 * @param users kullanıcı adı ve bilgileri
 */
@ConfigurationProperties("app.security")
public record SecurityProperties(
    @DefaultValue("") String jwtPrivateKey,
    @DefaultValue("30m") Duration tokenTtl,
    @DefaultValue Map<String, User> users) {

  public enum Role {
    /** Şube çalışanı: görüntüler ve yeni kayıt açar. */
    USER,
    /** Yönetici: ayrıca günceller, siler ve yönetim uçlarını kullanır. */
    ADMIN
  }

  public record User(@DefaultValue("") String password, Role role) {}
}
