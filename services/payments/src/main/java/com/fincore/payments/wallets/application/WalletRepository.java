package com.fincore.payments.wallets.application;

import com.fincore.payments.wallets.domain.Wallet;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WalletRepository {

  void createCustomerWalletIfAbsent(UUID accountId);

  Optional<Wallet> findById(UUID accountId);

  List<LockedWallet> lockWalletsOrdered(UUID firstAccountId, UUID secondAccountId);

  void adjustBalance(UUID accountId, BigDecimal delta);

  record LockedWallet(
      UUID accountId,
      String accountNumber,
      String ownerId,
      com.fincore.payments.wallets.domain.AccountStatus status,
      com.fincore.payments.wallets.domain.WalletType type,
      BigDecimal balance) {}
}
