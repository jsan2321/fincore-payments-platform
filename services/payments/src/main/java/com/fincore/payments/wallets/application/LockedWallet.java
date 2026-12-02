package com.fincore.payments.wallets.application;

import com.fincore.payments.wallets.domain.AccountStatus;
import com.fincore.payments.wallets.domain.WalletType;
import java.math.BigDecimal;
import java.util.UUID;

/** Wallet + registry row locked via {@code SELECT... FOR UPDATE} during money movement. */
public record LockedWallet(
    UUID accountId,
    String accountNumber,
    String ownerId,
    AccountStatus status,
    WalletType type,
    BigDecimal balance) {}
