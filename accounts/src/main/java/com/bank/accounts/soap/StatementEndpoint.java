package com.bank.accounts.soap;

import com.bank.accounts.entity.Accounts;
import com.bank.accounts.loan.AccountTransaction;
import com.bank.accounts.loan.AccountTransactionRepository;
import com.bank.accounts.repository.AccountsRepository;
import com.bank.accounts.soap.StatementMessages.GetStatementRequest;
import com.bank.accounts.soap.StatementMessages.GetStatementResponse;
import com.bank.accounts.soap.StatementMessages.Transaction;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;
import org.springframework.ws.soap.server.endpoint.annotation.FaultCode;
import org.springframework.ws.soap.server.endpoint.annotation.SoapFault;

/** SOAP ile hesap özeti. REST konuşamayan kurumsal sistemler için. */
@Endpoint
public class StatementEndpoint {

  private final AccountsRepository accountsRepository;
  private final AccountTransactionRepository transactionRepository;

  public StatementEndpoint(
      AccountsRepository accountsRepository, AccountTransactionRepository transactionRepository) {
    this.accountsRepository = accountsRepository;
    this.transactionRepository = transactionRepository;
  }

  @PayloadRoot(namespace = StatementMessages.NAMESPACE, localPart = "getStatementRequest")
  @ResponsePayload
  public GetStatementResponse getStatement(@RequestPayload GetStatementRequest request) {
    Accounts account =
        accountsRepository
            .findByAccountNumber(request.accountNumber)
            .orElseThrow(() -> new UnknownAccountException(request.accountNumber));
    GetStatementResponse response = new GetStatementResponse();
    response.accountNumber = account.getAccountNumber();
    response.balance = account.getBalance();
    transactionRepository
        .findTop50ByAccountNumberOrderByIdDesc(account.getAccountNumber())
        .forEach(transaction -> response.transactions.add(toMessage(transaction)));
    return response;
  }

  private static Transaction toMessage(AccountTransaction source) {
    Transaction target = new Transaction();
    target.referenceId = source.getReferenceId();
    target.type = source.getType().name();
    target.amount = source.getAmount();
    target.createdAt = source.getCreatedAt().toString();
    return target;
  }

  /** İstemci hatası olarak SOAP Fault'a çevrilir. */
  @SoapFault(faultCode = FaultCode.CLIENT)
  static class UnknownAccountException extends RuntimeException {
    UnknownAccountException(String accountNumber) {
      super("Hesap bulunamadi: " + accountNumber);
    }
  }
}
