package com.bank.accounts.repository;

import com.bank.accounts.entity.Accounts;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface AccountsRepository extends JpaRepository<Accounts, String> {
  Optional<Accounts> findByAccountsId(String accountsId);

  Optional<Accounts> findByCustomerId(String customerId);

  Optional<Accounts> findByAccountNumber(String accountNumber);

  /**
   * Bakiyeyi veritabanında tek adımda artırır. Önce okuyup sonra yazsaydık, aynı anda gelen iki
   * işlemden biri diğerinin yazdığını silebilirdi (lost update).
   *
   * @return güncellenen satır sayısı; hesap yoksa ya da kapalıysa 0
   */
  @Modifying
  @Query(
      "update Accounts a set a.balance = a.balance + :amount"
          + " where a.accountNumber = :accountNumber"
          + " and a.accountType <> INACTIVE")
  int credit(String accountNumber, BigDecimal amount);

  @Transactional
  @Modifying
  void deleteByCustomerId(String customerId);
}
