package com.bank.accounts.service.client;

import com.bank.accounts.dto.CustomerDetailsDto.PartStatus;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * Başka servise yapılan çağrıyı circuit breaker ile korur.
 *
 * <p>Servis art arda hata verirse devre açılır: bir süre hiç aranmaz, cevap hemen döner. Böylece
 * bozuk bir servis bizim thread'lerimizi bekletmez. Bekleme süresi bitince birkaç deneme çağrısıyla
 * düzelip düzelmediğine bakılır.
 */
@Component
public class DownstreamClient {

  private static final Logger log = LoggerFactory.getLogger(DownstreamClient.class);

  private final CircuitBreakerRegistry circuitBreakers;

  public DownstreamClient(CircuitBreakerRegistry circuitBreakers) {
    this.circuitBreakers = circuitBreakers;
  }

  public record Part<T>(PartStatus status, T body) {}

  public <T> Part<T> fetch(String service, Supplier<ResponseEntity<T>> call) {
    try {
      T body = circuitBreakers.circuitBreaker(service).executeSupplier(call).getBody();
      return new Part<>(PartStatus.READY, body);
    } catch (FeignException.NotFound e) {
      return new Part<>(PartStatus.NOT_FOUND, null);
    } catch (CallNotPermittedException e) {
      return new Part<>(PartStatus.UNAVAILABLE, null);
    } catch (RuntimeException e) {
      log.warn("{} servisinden bilgi alinamadi: {}", service, e.toString());
      return new Part<>(PartStatus.UNAVAILABLE, null);
    }
  }
}
