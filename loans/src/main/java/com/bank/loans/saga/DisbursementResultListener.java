package com.bank.loans.saga;

import com.bank.loans.entity.Loans;
import com.bank.loans.repository.LoansRepository;
import com.bank.loans.saga.LoanMessages.DisbursementResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kredi Saga'sının son adımı.
 *
 * <p>Para yatırıldıysa kredi ACTIVE olur. Yatırılamadıysa kredi CANCELLED yapılır: iki servisin
 * veritabanı ayrı olduğu için ortak rollback yoktur, ilk adım yeni bir işlemle telafi edilir
 * (compensating transaction).
 */
@Component
public class DisbursementResultListener {

  private static final Logger log = LoggerFactory.getLogger(DisbursementResultListener.class);

  private final LoansRepository loansRepository;

  public DisbursementResultListener(LoansRepository loansRepository) {
    this.loansRepository = loansRepository;
  }

  @KafkaListener(topics = "${app.kafka.disbursement-result-topic}")
  @Transactional
  public void onDisbursementResult(DisbursementResult result) {
    if (result.loanId() == null) {
      throw new IllegalArgumentException("Kredi kimligi yok: " + result);
    }
    Loans loan =
        loansRepository
            .findById(result.loanId())
            .orElseThrow(() -> new IllegalArgumentException("Kredi yok: " + result.loanId()));
    // Sonuç daha önce işlendiyse durum PENDING değildir; tekrar gelen mesaj bir şey değiştirmez.
    if (loan.getStatus() != Loans.LoanStatus.PENDING) {
      return;
    }
    if (result.success()) {
      loan.setStatus(Loans.LoanStatus.ACTIVE);
    } else {
      loan.setStatus(Loans.LoanStatus.CANCELLED);
      loan.setCancelReason(result.reason());
    }
    log.info("Kredi sonuclandi: loanId={} durum={}", loan.getLoanId(), loan.getStatus());
  }
}
