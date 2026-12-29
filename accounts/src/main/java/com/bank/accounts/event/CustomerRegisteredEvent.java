package com.bank.accounts.event;

import java.time.Instant;

/**
 * Bir müşteri ve ilk hesabı oluşturulduğunda yayınlanan olay.
 *
 * <p>{@code eventId} tüketicinin idempotent olabilmesi için var. Kafka en az bir kez teslim
 * garantisi verir: yeniden deneme, yeniden dengeleme ya da offset'in işlenmeden önce
 * kaydedilememesi yüzünden aynı olay iki kez gelebilir. Tüketici bu kimliği daha önce işlediğini
 * görürse atlar.
 */
public record CustomerRegisteredEvent(
    String eventId,
    String customerId,
    String mobileNumber,
    String accountNumber,
    Instant occurredAt) {}
