package com.bank.accounts.service;

import com.bank.accounts.dto.AccountsDto;
import com.bank.accounts.dto.CustomerDto;
import com.bank.accounts.entity.Accounts;
import com.bank.accounts.entity.Customer;
import com.bank.accounts.event.CustomerRegisteredEvent;
import com.bank.accounts.exception.CustomerAlreadyExistException;
import com.bank.accounts.exception.ResourceNotFoundException;
import com.bank.accounts.mapper.AccountsMapper;
import com.bank.accounts.mapper.CustomerMapper;
import com.bank.accounts.outbox.OutboxWriter;
import com.bank.accounts.repository.AccountsRepository;
import com.bank.accounts.repository.CustomerRepository;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

  private final AccountsRepository accountsRepository;
  private final CustomerRepository customerRepository;
  private final OutboxWriter outboxWriter;
  private final String customerRegisteredTopic;

  public AccountService(
      AccountsRepository accountsRepository,
      CustomerRepository customerRepository,
      OutboxWriter outboxWriter,
      @Value("${app.kafka.customer-registered-topic}") String customerRegisteredTopic,
      @Value("${address.defaultBranchAddress}") String defaultBranchAddress) {
    this.accountsRepository = accountsRepository;
    this.customerRepository = customerRepository;
    this.outboxWriter = outboxWriter;
    this.customerRegisteredTopic = customerRegisteredTopic;
    this.defaultBranchAddress = defaultBranchAddress;
  }

  private final String defaultBranchAddress;

  /**
   * Müşteri, ilk hesap ve "müşteri kaydoldu" olayı tek transaction'da yazılır: üçü de vardır ya da
   * hiçbiri. Olayı Kafka'ya {@code OutboxRelay} gönderir; anahtar telefon numarasıdır, böylece aynı
   * müşterinin olayları aynı bölüme düşer.
   */
  @Transactional
  public void createAccount(CustomerDto customerDto) {

    Customer customer = CustomerMapper.mapToCustomerEntity(customerDto);

    if (customerRepository
        .findByCustomerMobileNumber(customerDto.customerMobileNumber())
        .isPresent()) {
      throw new CustomerAlreadyExistException("Customer exists");
    }

    Customer savedCustomer = customerRepository.save(customer);

    Accounts account = new Accounts();
    account.setCustomerId(savedCustomer.getCustomerId());
    account.setAccountNumber(generateAccountNumber());
    account.setAccountType(Accounts.AccountType.CHECKING);
    account.setBranchAddress(defaultBranchAddress);

    Accounts savedAccount = accountsRepository.save(account);

    outboxWriter.append(
        customerRegisteredTopic,
        savedCustomer.getCustomerMobileNumber(),
        new CustomerRegisteredEvent(
            UUID.randomUUID().toString(),
            savedCustomer.getCustomerId(),
            savedCustomer.getCustomerMobileNumber(),
            savedAccount.getAccountNumber(),
            Instant.now()));
  }

  private String generateAccountNumber() {
    return Long.toString(
        ThreadLocalRandom.current().nextLong(1_000_000_000L, 10_000_000_000L)); // 10 hane
  }

  public AccountsDto getAccountInformation(String accountsId) {
    Accounts accounts =
        accountsRepository
            .findByAccountsId(accountsId)
            .orElseThrow(() -> new ResourceNotFoundException("Account", "customerId", accountsId));
    return AccountsMapper.mapToAccountsDto(accounts);
  }

  public AccountsDto getAccountInformationByMobile(String mobileNumber) {
    return customerRepository
        .findByCustomerMobileNumber(mobileNumber)
        .flatMap(customer -> accountsRepository.findByCustomerId(customer.getCustomerId()))
        .map(AccountsMapper::mapToAccountsDto)
        .orElseThrow(() -> new ResourceNotFoundException("Account", "mobileNumber", mobileNumber));
  }

  public boolean updateAccountsStatus(String accountsId, Accounts.AccountType accountType) {
    Accounts accounts =
        accountsRepository
            .findByAccountsId(accountsId)
            .orElseThrow(() -> new ResourceNotFoundException("Account", "accountsId", accountsId));
    accounts.setAccountType(accountType);
    accountsRepository.save(accounts);
    return true;
  }

  public boolean updateCustomerDetails(String customerId, CustomerDto customerDto) {
    boolean isUpdated = false;
    Customer customer =
        customerRepository
            .findByCustomerId(customerId)
            .orElseThrow(() -> new ResourceNotFoundException("Customer", "customerId", customerId));
    Accounts account =
        accountsRepository
            .findByCustomerId(customer.getCustomerId())
            .orElseThrow(() -> new ResourceNotFoundException("Account", "customerId", customerId));
    if (customerDto != null && account.getAccountType() != Accounts.AccountType.INACTIVE) {
      customer.setCustomerName(customerDto.customerName());
      customer.setCustomerEmail(customerDto.customerEmail());
      customer.setCustomerMobileNumber(customerDto.customerMobileNumber());
      customerRepository.save(customer);
      isUpdated = true;
    }
    return isUpdated;
  }

  @Transactional
  public boolean deleteAccount(String accountsId) {
    Accounts account =
        accountsRepository
            .findByAccountsId(accountsId)
            .orElseThrow(
                () -> new ResourceNotFoundException("Customer", "mobileNumber", accountsId));
    accountsRepository.deleteByCustomerId(account.getCustomerId());
    if (account.getCustomerId() != null) {
      Customer customer =
          customerRepository
              .findByCustomerId(account.getCustomerId())
              .orElseThrow(
                  () ->
                      new ResourceNotFoundException(
                          "Customer", "customerId", account.getCustomerId()));
      customerRepository.delete(customer);
    }
    return true;
  }
}
