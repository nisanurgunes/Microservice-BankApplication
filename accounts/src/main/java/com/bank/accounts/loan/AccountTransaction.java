package com.bank.accounts.loan;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

/** Hesap hareketi. Unique index sayesinde aynı kredi bir hesaba iki kez yatırılamaz. */
@Entity
@Table(
    name = "account_transactions",
    indexes = {
      @Index(name = "ux_tx_reference_type", columnList = "reference_id, type", unique = true),
      @Index(name = "ix_tx_account", columnList = "account_number, id")
    })
public class AccountTransaction {

  public enum Type {
    LOAN_DISBURSEMENT
  }

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "account_number", nullable = false, length = 20)
  private String accountNumber;

  /** Hareketin kaynağı; kredide kredinin kimliği. */
  @Column(name = "reference_id", nullable = false, length = 36)
  private String referenceId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 30)
  private Type type;

  @Column(nullable = false, precision = 19, scale = 2)
  private BigDecimal amount;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected AccountTransaction() {}

  public AccountTransaction(
      String accountNumber, String referenceId, Type type, BigDecimal amount) {
    this.accountNumber = accountNumber;
    this.referenceId = referenceId;
    this.type = type;
    this.amount = amount;
    this.createdAt = Instant.now();
  }

  public String getReferenceId() {
    return referenceId;
  }

  public Type getType() {
    return type;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
