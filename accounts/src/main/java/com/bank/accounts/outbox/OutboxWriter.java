package com.bank.accounts.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Olayı outbox tablosuna yazar. Açık bir transaction yoksa hata verir (MANDATORY). */
@Component
public class OutboxWriter {

  private final OutboxRepository outboxRepository;
  private final ObjectMapper objectMapper;

  public OutboxWriter(OutboxRepository outboxRepository, ObjectMapper objectMapper) {
    this.outboxRepository = outboxRepository;
    this.objectMapper = objectMapper;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void append(String topic, String key, Object event) {
    try {
      outboxRepository.save(new OutboxEvent(topic, key, objectMapper.writeValueAsString(event)));
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Olay JSON'a cevrilemedi: " + topic, e);
    }
  }
}
