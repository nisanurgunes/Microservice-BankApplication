package com.bank.accounts.loan;

import com.bank.accounts.entity.Accounts;
import com.bank.accounts.entity.Customer;
import com.bank.accounts.loan.AccountTransaction.Type;
import com.bank.accounts.loan.LoanMessages.DisbursementRequested;
import com.bank.accounts.loan.LoanMessages.DisbursementResult;
import com.bank.accounts.outbox.OutboxWriter;
import com.bank.accounts.repository.AccountsRepository;
import com.bank.accounts.repository.CustomerRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kredi Saga'sının hesap tarafı: kredi tutarını müşterinin hesabına yatırır ve sonucu bildirir.
 *
 * <p>Bakiye, hareket kaydı ve cevap olayı aynı transaction'da yazılır. Aynı istek ikinci kez
 * gelirse hareket kaydı zaten vardır ve bakiye değişmez.
 */
@Component
public class LoanDisbursementListener {

  private final CustomerRepository customerRepository;
  private final AccountsRepository accountsRepository;
  private final AccountTransactionRepository transactionRepository;
  private final OutboxWriter outboxWriter;
  private final String resultTopic;

  public LoanDisbursementListener(
      CustomerRepository customerRepository,
      AccountsRepository accountsRepository,
      AccountTransactionRepository transactionRepository,
      OutboxWriter outboxWriter,
      @Value("${app.kafka.disbursement-result-topic}") String resultTopic) {
    this.customerRepository = customerRepository;
    this.accountsRepository = accountsRepository;
    this.transactionRepository = transactionRepository;
    this.outboxWriter = outboxWriter;
    this.resultTopic = resultTopic;
  }

  @KafkaListener(topics = "${app.kafka.disbursement-requested-topic}")
  @Transactional
  public void onDisbursementRequested(DisbursementRequested request) {
    validate(request);
    if (transactionRepository.existsByReferenceIdAndType(
        request.loanId(), Type.LOAN_DISBURSEMENT)) {
      return;
    }
    Optional<Accounts> account =
        customerRepository
            .findByCustomerMobileNumber(request.mobileNumber())
            .map(Customer::getCustomerId)
            .flatMap(accountsRepository::findByCustomerId);
    if (account.isEmpty()) {
      reply(request, "Musterinin hesabi yok");
      return;
    }
    String accountNumber = account.get().getAccountNumber();
    if (accountsRepository.credit(accountNumber, request.amount()) == 0) {
      reply(request, "Hesap kullanima kapali");
      return;
    }
    transactionRepository.save(
        new AccountTransaction(
            accountNumber, request.loanId(), Type.LOAN_DISBURSEMENT, request.amount()));
    reply(request, null);
  }

  private void reply(DisbursementRequested request, String failureReason) {
    outboxWriter.append(
        resultTopic,
        request.loanId(),
        new DisbursementResult(
            UUID.randomUUID().toString(), request.loanId(), failureReason == null, failureReason));
  }

  private static void validate(DisbursementRequested request) {
    if (request.loanId() == null
        || request.mobileNumber() == null
        || request.amount() == null
        || request.amount().signum() <= 0) {
      throw new IllegalArgumentException("Gecersiz kredi yatirma istegi: " + request);
    }
  }
}
