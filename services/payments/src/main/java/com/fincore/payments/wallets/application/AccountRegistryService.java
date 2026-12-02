package com.fincore.payments.wallets.application;

import com.fincore.payments.shared.domain.AccountNotFoundException;
import com.fincore.payments.shared.domain.AccountNumber;
import com.fincore.payments.shared.domain.Currency;
import com.fincore.payments.shared.domain.ForbiddenOperationException;
import com.fincore.payments.shared.security.CallerPrincipal;
import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import com.fincore.payments.wallets.domain.AccountStatus;
import com.fincore.payments.wallets.domain.Wallet;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maintains the local account registry and wallet balances (FR-PAY-001, FR-PAY-002, FR-PAY-070).
 */
@Service
public class AccountRegistryService implements AccountRegistryPort {

  private static final Logger log = LoggerFactory.getLogger(AccountRegistryService.class);

  private final AccountRegistryRepository registryRepository;
  private final WalletRepository walletRepository;
  private final ProcessedEventRepository processedEventRepository;

  public AccountRegistryService(
      AccountRegistryRepository registryRepository,
      WalletRepository walletRepository,
      ProcessedEventRepository processedEventRepository) {
    this.registryRepository = registryRepository;
    this.walletRepository = walletRepository;
    this.processedEventRepository = processedEventRepository;
  }

  @Override
  @Transactional
  public void applyAccountOpened(
      UUID eventId,
      UUID accountId,
      String accountNumber,
      String ownerId,
      String currency,
      AccountStatus status,
      long version) {
    if (eventId != null && !processedEventRepository.markIfAbsent(eventId)) {
      log.info("Ignoring duplicate AccountOpened eventId={}", eventId);
      return;
    }
    Currency.parse(currency);
    boolean inserted =
        registryRepository.insertIfAbsent(
            accountId, accountNumber, ownerId, currency, status, version);
    if (inserted) {
      walletRepository.createCustomerWalletIfAbsent(accountId);
      log.info(
          "Account registered accountId={} accountNumber={}",
          accountId,
          AccountNumber.mask(accountNumber));
    }
  }

  @Override
  @Transactional
  public void applyAccountStatusChanged(
      UUID eventId, UUID accountId, AccountStatus newStatus, long version) {
    if (eventId != null && !processedEventRepository.markIfAbsent(eventId)) {
      log.info("Ignoring duplicate AccountStatusChanged eventId={}", eventId);
      return;
    }
    int updated = registryRepository.updateStatusIfNewer(accountId, newStatus, version);
    if (updated == 0) {
      log.info(
          "Ignored stale or missing AccountStatusChanged accountId={} version={}",
          accountId,
          version);
    } else {
      log.info(
          "Updated account status accountId={} newStatus={} version={}",
          accountId,
          newStatus,
          version);
    }
  }

  @Override
  @Transactional(readOnly = true)
  public int countCustomerAccounts(String ownerId) {
    return registryRepository.countByOwnerId(ownerId);
  }

  @Override
  @Transactional
  public String nextAccountNumber() {
    long seq = registryRepository.nextAccountNumberSeq();
    return String.format("FC%010d", seq);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<AccountRegistryEntry> findAccountById(UUID accountId) {
    return registryRepository.findById(accountId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<AccountRegistryEntry> findAccountByNumber(String accountNumber) {
    return registryRepository.findByAccountNumber(accountNumber);
  }

  @Override
  @Transactional(readOnly = true)
  public List<AccountRegistryEntry> listAccounts(
      String ownerIdFilter, Instant cursorCreatedAt, UUID cursorId, int limit) {
    return registryRepository.list(ownerIdFilter, cursorCreatedAt, cursorId, limit);
  }

  @Transactional(readOnly = true)
  public WalletView getWallet(UUID accountId, CallerPrincipal caller) {
    AccountRegistryEntry account =
        registryRepository
            .findById(accountId)
            .orElseThrow(() -> new AccountNotFoundException("Account not found"));
    if (!caller.isAdmin() && !account.isOwnedBy(caller.sub())) {
      throw new ForbiddenOperationException("Caller does not own this wallet");
    }
    Wallet wallet =
        walletRepository
            .findById(accountId)
            .orElseThrow(() -> new AccountNotFoundException("Wallet not found"));
    return new WalletView(
        account.accountId(),
        account.accountNumber(),
        wallet.balance(),
        account.currency(),
        wallet.updatedAt());
  }

  public record WalletView(
      UUID accountId,
      String accountNumber,
      java.math.BigDecimal balance,
      Currency currency,
      Instant updatedAt) {}
}
