package com.bank.accounts.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Kafka'ya gönderilmeyi bekleyen olay. İş verisiyle aynı transaction'da yazılır: ya ikisi de vardır
 * ya hiçbiri. {@code publishedAt} boşsa olay henüz gönderilmemiştir.
 */
@Entity
@Table(
    name = "outbox_events",
    indexes = @Index(name = "ix_outbox_pending", columnList = "published_at, id"))
public class OutboxEvent {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, updatable = false)
  private String topic;

  @Column(name = "message_key", nullable = false, updatable = false)
  private String messageKey;

  @Column(nullable = false, updatable = false, length = 4000)
  private String payload;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "published_at")
  private Instant publishedAt;

  protected OutboxEvent() {}

  public OutboxEvent(String topic, String messageKey, String payload) {
    this.topic = topic;
    this.messageKey = messageKey;
    this.payload = payload;
    this.createdAt = Instant.now();
  }

  public void markPublished() {
    this.publishedAt = Instant.now();
  }

  public Long getId() {
    return id;
  }

  public String getTopic() {
    return topic;
  }

  public String getMessageKey() {
    return messageKey;
  }

  public String getPayload() {
    return payload;
  }

  public Instant getPublishedAt() {
    return publishedAt;
  }
}
