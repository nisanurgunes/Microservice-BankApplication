package com.bank.loans.service;

import com.bank.loans.dto.LoansDto;
import com.bank.loans.entity.Loans;
import com.bank.loans.exception.ResourceNotFoundException;
import com.bank.loans.mapper.LoansMapper;
import com.bank.loans.outbox.OutboxWriter;
import com.bank.loans.repository.LoansRepository;
import com.bank.loans.saga.LoanMessages.DisbursementRequested;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoansService {

  private final LoansRepository loansRepository;
  private final OutboxWriter outboxWriter;
  private final String disbursementRequestedTopic;

  public LoansService(
      LoansRepository loansRepository,
      OutboxWriter outboxWriter,
      @Value("${app.kafka.disbursement-requested-topic}") String disbursementRequestedTopic) {
    this.loansRepository = loansRepository;
    this.outboxWriter = outboxWriter;
    this.disbursementRequestedTopic = disbursementRequestedTopic;
  }

  /**
   * Kredi Saga'sını başlatır: kredi PENDING yazılır, paranın hesaba yatırılması için {@code
   * accounts}'a olay gider. Sonucu {@code DisbursementResultListener} işler.
   */
  @Transactional
  public void createNewLoan(String mobileNumber, String idempotencyKey) {
    if (idempotencyKey != null && loansRepository.existsByIdempotencyKey(idempotencyKey)) {
      return;
    }

    Loans newLoan = new Loans();

    String loanNumber =
        Long.toString(ThreadLocalRandom.current().nextLong(100_000_000_000L, 1_000_000_000_000L));
    newLoan.setLoanNumber(loanNumber);

    newLoan.setCustomerMobileNumber(mobileNumber);
    newLoan.setLoanType(Loans.LoanType.PERSONAL);

    newLoan.setTotalLoan(new BigDecimal("100000.00"));
    newLoan.setAmountPaid(BigDecimal.ZERO);
    newLoan.setOutstandingAmount(newLoan.getTotalLoan());

    newLoan.setCreatedBy("SYSTEM");
    newLoan.setCreatedAt(LocalDateTime.now());

    newLoan.setIdempotencyKey(idempotencyKey);
    Loans savedLoan = loansRepository.save(newLoan);
    outboxWriter.append(
        disbursementRequestedTopic,
        mobileNumber,
        new DisbursementRequested(
            UUID.randomUUID().toString(),
            savedLoan.getLoanId(),
            mobileNumber,
            savedLoan.getTotalLoan()));
  }

  public LoansDto fetchLoan(String loanNumber) {
    Loans loans =
        loansRepository
            .findByLoanNumber(loanNumber)
            .orElseThrow(() -> new ResourceNotFoundException("Loan", "loanNumber", loanNumber));
    return LoansMapper.mapToLoansDto(loans);
  }

  public LoansDto fetchLoanByMobileNumber(String mobileNumber) {
    Loans loans =
        loansRepository
            .findFirstByCustomerMobileNumberOrderByCreatedAtDesc(mobileNumber)
            .orElseThrow(() -> new ResourceNotFoundException("Loan", "mobileNumber", mobileNumber));
    return LoansMapper.mapToLoansDto(loans);
  }

  public boolean updateLoan(LoansDto loansDto) {
    Loans loans =
        loansRepository
            .findByLoanNumber(loansDto.loanNumber())
            .orElseThrow(
                () -> new ResourceNotFoundException("Loan", "LoanNumber", loansDto.loanNumber()));
    loans.setCustomerMobileNumber(loansDto.customerMobileNumber());
    loans.setLoanType(Loans.LoanType.valueOf(loansDto.loanType().toUpperCase()));
    loans.setTotalLoan(loansDto.totalLoan());
    loans.setAmountPaid(loansDto.amountPaid());
    loans.setOutstandingAmount(loansDto.outstandingAmount());
    loansRepository.save(loans);
    return true;
  }

  public boolean deleteLoan(String loanNumber) {
    Loans loans =
        loansRepository
            .findByLoanNumber(loanNumber)
            .orElseThrow(() -> new ResourceNotFoundException("Loan", "loanNumber", loanNumber));
    loansRepository.deleteById(loans.getLoanId());
    return true;
  }
}
