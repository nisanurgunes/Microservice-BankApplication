package com.bank.accounts.loan;

import java.math.BigDecimal;

/** Kredi Saga'sında {@code loans} ile konuşulan mesajlar. */
public final class LoanMessages {

  private LoanMessages() {}

  public record DisbursementRequested(
      String eventId, String loanId, String mobileNumber, BigDecimal amount) {}

  public record DisbursementResult(String eventId, String loanId, boolean success, String reason) {}
}
