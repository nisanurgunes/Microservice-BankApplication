package com.bank.accounts.outbox;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface OutboxRepository extends JpaRepository<OutboxEvent, Long> {

  /** Satırlar kilitlenir: servisin iki kopyası aynı olayı aynı anda göndermesin. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  List<OutboxEvent> findTop100ByPublishedAtIsNullOrderById();

  @Modifying
  @Query("delete from OutboxEvent e where e.publishedAt < :limit")
  int deletePublishedBefore(Instant limit);
}
