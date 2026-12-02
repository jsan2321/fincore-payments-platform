package com.fincore.payments.wallets.adapters.in.web;

import com.fincore.payments.shared.domain.Money;
import com.fincore.payments.shared.security.CallerPrincipal;
import com.fincore.payments.wallets.application.AccountRegistryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/wallets")
@Tag(name = "Wallets", description = "Wallet balance queries (FR-PAY-070)")
@SecurityRequirement(name = "bearer-jwt")
public class WalletController {

  private final AccountRegistryService registryService;

  public WalletController(AccountRegistryService registryService) {
    this.registryService = registryService;
  }

  @GetMapping("/{accountId}")
  @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
  @Operation(summary = "Get wallet balance for an account")
  public WalletResponse getWallet(@PathVariable UUID accountId, Authentication authentication) {
    CallerPrincipal caller = CallerPrincipal.from(authentication);
    AccountRegistryService.WalletView view = registryService.getWallet(accountId, caller);
    return new WalletResponse(
        view.accountId(),
        view.accountNumber(),
        Money.format(view.balance()),
        view.currency().name(),
        view.updatedAt());
  }

  public record WalletResponse(
      UUID accountId, String accountNumber, String balance, String currency, Instant updatedAt) {}
}
