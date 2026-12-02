package com.fincore.payments.wallets.adapters.in.web.dto;

import com.fincore.payments.shared.domain.Money;
import com.fincore.payments.wallets.application.WalletView;
import java.time.Instant;
import java.util.UUID;

public record WalletResponse(
    UUID accountId, String accountNumber, String balance, String currency, Instant updatedAt) {

  public static WalletResponse from(WalletView view) {
    return new WalletResponse(
        view.accountId(),
        view.accountNumber(),
        Money.format(view.balance()),
        view.currency().name(),
        view.updatedAt());
  }
}
