package com.bank.accounts.loan;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountTransactionRepository extends JpaRepository<AccountTransaction, Long> {

  boolean existsByReferenceIdAndType(String referenceId, AccountTransaction.Type type);

  List<AccountTransaction> findTop50ByAccountNumberOrderByIdDesc(String accountNumber);
}
