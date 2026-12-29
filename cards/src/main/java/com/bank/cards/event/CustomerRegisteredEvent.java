package com.bank.cards.event;

import java.time.Instant;

/**
 * {@code customer.registered} olayinin tuketici tarafindaki kopyasi.
 *
 * <p>Uretici ile ayni sinif paylasilmiyor: iki servis birbirinden bagimsiz derlenip surumlenebilsin
 * diye her biri kendi kopyasini tutuyor. Alan adlari ayni oldugu surece JSON ikisine de uyar.
 */
public record CustomerRegisteredEvent(
    String eventId,
    String customerId,
    String mobileNumber,
    String accountNumber,
    Instant occurredAt) {}
