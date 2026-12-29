package com.bank.cards.event;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bank.cards.entity.ProcessedEvent;
import com.bank.cards.repository.ProcessedEventRepository;
import com.bank.cards.service.CardCreationResult;
import com.bank.cards.service.CardsService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Tuketicinin idempotent olmasi ve gecersiz olayi yeniden denememesi. */
@ExtendWith(MockitoExtension.class)
class CustomerRegisteredListenerTest {

  @Mock private CardsService cardsService;
  @Mock private ProcessedEventRepository processedEventRepository;

  @InjectMocks private CustomerRegisteredListener listener;

  private CustomerRegisteredEvent event(String eventId, String mobileNumber) {
    return new CustomerRegisteredEvent(
        eventId, "customer-1", mobileNumber, "1234567890", Instant.now());
  }

  @Test
  void shouldCreateCardAndSaveEventWhenEventIsNew() {
    CustomerRegisteredEvent event = event(UUID.randomUUID().toString(), "5551112233");
    when(processedEventRepository.existsById(event.eventId())).thenReturn(false);
    when(cardsService.createCardIfAbsent("5551112233"))
        .thenReturn(new CardCreationResult.Created("card-1"));

    listener.onCustomerRegistered(event);

    verify(cardsService).createCardIfAbsent("5551112233");
    verify(processedEventRepository).save(any(ProcessedEvent.class));
  }

  @Test
  void shouldDoNothingWhenEventIsAlreadyProcessed() {
    CustomerRegisteredEvent event = event(UUID.randomUUID().toString(), "5551112233");
    when(processedEventRepository.existsById(event.eventId())).thenReturn(true);

    listener.onCustomerRegistered(event);

    verify(cardsService, never()).createCardIfAbsent(any());
    verify(processedEventRepository, never()).save(any(ProcessedEvent.class));
  }

  @Test
  void shouldRejectEventWhenMobileNumberIsBlank() {
    CustomerRegisteredEvent event = event(UUID.randomUUID().toString(), "  ");

    assertThatThrownBy(() -> listener.onCustomerRegistered(event))
        .isInstanceOf(IllegalArgumentException.class);

    verify(cardsService, never()).createCardIfAbsent(any());
    verify(processedEventRepository, never()).save(any(ProcessedEvent.class));
  }
}
