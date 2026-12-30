package com.bank.accounts.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

class OutboxRelayTest {

  private final OutboxRepository repository = mock(OutboxRepository.class);

  @SuppressWarnings("unchecked")
  private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);

  private final OutboxRelay relay = new OutboxRelay(repository, kafka);

  @Test
  void kafkaKapaliykenOlayBeklerVeKafkaGelinceGider() {
    OutboxEvent first = new OutboxEvent("konu", "1", "{}");
    OutboxEvent second = new OutboxEvent("konu", "2", "{}");
    when(repository.findTop100ByPublishedAtIsNullOrderById()).thenReturn(List.of(first, second));
    when(kafka.send(any(), any(), any()))
        .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("kafka kapali")));

    relay.publishPending();

    assertThat(first.getPublishedAt()).isNull();
    // Sıra bozulmasın: ilki gitmeden ikincisi denenmez.
    verify(kafka, never()).send("konu", "2", "{}");

    CompletableFuture<SendResult<String, String>> ok = CompletableFuture.completedFuture(null);
    when(kafka.send(any(), any(), any())).thenReturn(ok);

    relay.publishPending();

    assertThat(first.getPublishedAt()).isNotNull();
    assertThat(second.getPublishedAt()).isNotNull();
  }
}
