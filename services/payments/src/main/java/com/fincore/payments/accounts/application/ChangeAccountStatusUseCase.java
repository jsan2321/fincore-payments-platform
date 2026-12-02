package com.fincore.payments.accounts.application;

import com.fincore.payments.shared.domain.AccountNotFoundException;
import com.fincore.payments.shared.domain.InvalidStateTransitionException;
import com.fincore.payments.wallets.application.AccountRegistryPort;
import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import com.fincore.payments.wallets.domain.AccountStatus;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Transitions an account between ACTIVE and FROZEN (FR-ACC-006, Demo D7). */
@Service
public class ChangeAccountStatusUseCase {

  private final AccountRegistryPort accountRegistryPort;

  public ChangeAccountStatusUseCase(AccountRegistryPort accountRegistryPort) {
    this.accountRegistryPort = accountRegistryPort;
  }

  @Transactional
  public AccountRegistryEntry changeStatus(
      UUID accountId, AccountStatus targetStatus, String reasonCode) {
    AccountRegistryEntry current =
        accountRegistryPort
            .findAccountById(accountId)
            .filter(a -> !"SYSTEM".equals(a.ownerId()))
            .orElseThrow(() -> new AccountNotFoundException("Account not found"));

    if (current.status() == targetStatus) {
      throw new InvalidStateTransitionException(
          "Account is already in status " + targetStatus.name());
    }

    long nextVersion = current.registryVersion() + 1L;
    accountRegistryPort.applyAccountStatusChanged(null, accountId, targetStatus, nextVersion);

    return accountRegistryPort
        .findAccountById(accountId)
        .orElseThrow(() -> new AccountNotFoundException("Account not found"));
  }
}
