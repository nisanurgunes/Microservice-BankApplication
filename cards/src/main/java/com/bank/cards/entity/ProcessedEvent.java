package com.bank.cards.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Islenmis olaylarin kaydi. Birincil anahtar olayin kimligi: ayni olay ikinci kez geldiginde satir
 * zaten vardir ve tuketici isi tekrar yapmaz.
 *
 * <p>Satir, kartla ayni islemde (transaction) yaziliyor. Boylece ikisi birlikte kaydedilir ya da
 * birlikte geri alinir; "kart olustu ama olay islenmis gorunmedi" durumu olusamaz.
 */
@Entity
@Table(name = "processed_events")
public class ProcessedEvent {

  @Id
  @Column(name = "event_id", nullable = false, updatable = false)
  private String eventId;

  @Column(name = "event_type", nullable = false)
  private String eventType;

  @Column(name = "processed_at", nullable = false)
  private Instant processedAt;

  protected ProcessedEvent() {}

  public ProcessedEvent(String eventId, String eventType, Instant processedAt) {
    this.eventId = eventId;
    this.eventType = eventType;
    this.processedAt = processedAt;
  }

  public String getEventId() {
    return eventId;
  }

  public String getEventType() {
    return eventType;
  }

  public Instant getProcessedAt() {
    return processedAt;
  }
}
