package com.fincore.payments.accounts.application;

import com.fincore.payments.config.PaymentsProperties;
import com.fincore.payments.shared.domain.Currency;
import com.fincore.payments.shared.domain.DomainException;
import com.fincore.payments.shared.security.CallerPrincipal;
import com.fincore.payments.wallets.application.AccountRegistryPort;
import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import com.fincore.payments.wallets.domain.AccountStatus;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Opens MVP accounts inside Payments via {@link AccountRegistryPort}. */
@Service
public class OpenAccountUseCase {

  private final AccountRegistryPort accountRegistryPort;
  private final PaymentsProperties paymentsProperties;

  public OpenAccountUseCase(
      AccountRegistryPort accountRegistryPort, PaymentsProperties paymentsProperties) {
    this.accountRegistryPort = accountRegistryPort;
    this.paymentsProperties = paymentsProperties;
  }

  @Transactional
  public AccountRegistryEntry open(CallerPrincipal caller, String rawCurrency) {
    Currency currency = Currency.parse(rawCurrency == null ? "PEN" : rawCurrency);
    int existingCount = accountRegistryPort.countCustomerAccounts(caller.sub());
    if (existingCount >= paymentsProperties.maxAccountsPerCustomer()) {
      throw DomainException.limitExceeded(
          "Customer cannot hold more than "
              + paymentsProperties.maxAccountsPerCustomer()
              + " accounts");
    }

    UUID accountId = UUID.randomUUID();
    String accountNumber = accountRegistryPort.nextAccountNumber();
    accountRegistryPort.applyAccountOpened(
        null, accountId, accountNumber, caller.sub(), currency.name(), AccountStatus.ACTIVE, 1L);

    return accountRegistryPort
        .findAccountById(accountId)
        .orElseThrow(() -> DomainException.accountNotFound("Created account not found"));
  }
}
