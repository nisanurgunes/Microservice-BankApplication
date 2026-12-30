package com.bank.accounts.soap;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** {@code ws/statement.xsd} sözleşmesinin Java karşılığı. */
public final class StatementMessages {

  static final String NAMESPACE = "http://bank.com/accounts/statement";

  private StatementMessages() {}

  @XmlRootElement(name = "getStatementRequest", namespace = NAMESPACE)
  @XmlAccessorType(XmlAccessType.FIELD)
  public static class GetStatementRequest {
    @XmlElement(namespace = NAMESPACE, required = true)
    String accountNumber;
  }

  @XmlRootElement(name = "getStatementResponse", namespace = NAMESPACE)
  @XmlAccessorType(XmlAccessType.FIELD)
  public static class GetStatementResponse {
    @XmlElement(namespace = NAMESPACE)
    String accountNumber;

    @XmlElement(namespace = NAMESPACE)
    BigDecimal balance;

    @XmlElement(namespace = NAMESPACE, name = "transaction")
    List<Transaction> transactions = new ArrayList<>();
  }

  @XmlAccessorType(XmlAccessType.FIELD)
  public static class Transaction {
    @XmlElement(namespace = NAMESPACE)
    String referenceId;

    @XmlElement(namespace = NAMESPACE)
    String type;

    @XmlElement(namespace = NAMESPACE)
    BigDecimal amount;

    @XmlElement(namespace = NAMESPACE)
    String createdAt;
  }
}
