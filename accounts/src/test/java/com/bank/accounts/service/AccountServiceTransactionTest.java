package com.bank.accounts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bank.accounts.dto.CustomerDto;
import com.bank.accounts.entity.Accounts;
import com.bank.accounts.entity.Customer;
import com.bank.accounts.event.CustomerEventPublisher;
import com.bank.accounts.event.CustomerRegisteredEvent;
import com.bank.accounts.repository.AccountsRepository;
import com.bank.accounts.repository.CustomerRepository;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/** Musteri ve hesap tek islemde yaziliyor, Kafka olayi yalnizca commit'ten sonra gidiyor. */
@SpringJUnitConfig(AccountServiceTransactionTest.Config.class)
@TestPropertySource(
    properties = {
      "address.defaultBranchAddress=Test Sube",
      "app.kafka.customer-registered-topic=customer.registered"
    })
class AccountServiceTransactionTest {

  /** Veritabani olmadan yalnizca commit ve rollback cagrilarini kaydeder. */
  interface TransactionLog {
    void commit();

    void rollback();
  }

  @Configuration
  @EnableTransactionManagement
  @Import({AccountService.class, CustomerEventPublisher.class})
  static class Config {
    @Bean
    PlatformTransactionManager transactionManager(TransactionLog log) {
      return new AbstractPlatformTransactionManager() {
        @Override
        protected Object doGetTransaction() {
          return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {}

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
          log.commit();
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
          log.rollback();
        }
      };
    }
  }

  @MockBean private TransactionLog transactionLog;
  @MockBean private AccountsRepository accountsRepository;
  @MockBean private CustomerRepository customerRepository;
  @MockBean private KafkaTemplate<String, Object> kafkaTemplate;

  @Autowired private AccountService accountService;

  private final CustomerDto customer =
      new CustomerDto("Deneme Musteri", "deneme@example.com", "5551112233");

  @BeforeEach
  void setUp() {
    when(customerRepository.save(any(Customer.class))).thenAnswer(call -> call.getArgument(0));
    when(kafkaTemplate.send(any(), any(), any())).thenReturn(new CompletableFuture<>());
  }

  @Test
  void ikiKayitTekCommitleYazilirVeOlayCommittenSonraGider() {
    when(accountsRepository.save(any(Accounts.class))).thenAnswer(call -> call.getArgument(0));

    accountService.createAccount(customer);

    ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
    InOrder order = inOrder(customerRepository, accountsRepository, transactionLog, kafkaTemplate);
    order.verify(customerRepository).save(any(Customer.class));
    order.verify(accountsRepository).save(any(Accounts.class));
    order.verify(transactionLog).commit();
    order.verify(kafkaTemplate).send(eq("customer.registered"), eq("5551112233"), event.capture());
    assertThat(event.getValue())
        .isInstanceOfSatisfying(
            CustomerRegisteredEvent.class,
            sent -> {
              assertThat(sent.eventId()).isNotBlank();
              assertThat(sent.mobileNumber()).isEqualTo("5551112233");
              assertThat(sent.accountNumber()).hasSize(10);
            });
  }

  @Test
  void hesapYazilamazsaIslemGeriAlinirVeOlayGitmez() {
    when(accountsRepository.save(any(Accounts.class)))
        .thenThrow(new IllegalStateException("veritabani hatasi"));

    assertThatThrownBy(() -> accountService.createAccount(customer))
        .isInstanceOf(IllegalStateException.class);

    verify(transactionLog).rollback();
    verify(transactionLog, never()).commit();
    verify(kafkaTemplate, never()).send(any(), any(), any());
  }
}
