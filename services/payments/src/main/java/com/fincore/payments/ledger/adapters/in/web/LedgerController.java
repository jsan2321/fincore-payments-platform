package com.fincore.payments.ledger.adapters.in.web;

import com.fincore.payments.ledger.application.LedgerService;
import com.fincore.payments.ledger.domain.LedgerEntry;
import com.fincore.payments.shared.domain.Money;
import com.fincore.payments.shared.security.CallerPrincipal;
import com.fincore.payments.shared.web.CursorPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/wallets/{accountId}/ledger")
@Tag(name = "Wallets", description = "Wallet balance and ledger entry queries")
@SecurityRequirement(name = "bearer-jwt")
public class LedgerController {

  private final LedgerService ledgerService;

  public LedgerController(LedgerService ledgerService) {
    this.ledgerService = ledgerService;
  }

  @GetMapping
  @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
  @Operation(summary = "List ledger entries for a wallet, newest first")
  public CursorPage<LedgerEntryResponse> listEntries(
      @PathVariable UUID accountId,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
      Authentication authentication) {
    CallerPrincipal caller = CallerPrincipal.from(authentication);
    CursorPage<LedgerEntry> page = ledgerService.listByAccount(accountId, caller, cursor, limit);
    return new CursorPage<>(
        page.items().stream().map(LedgerEntryResponse::from).toList(), page.nextCursor());
  }

  public record LedgerEntryResponse(
      UUID entryId,
      UUID transferId,
      String direction,
      String amount,
      String currency,
      Instant createdAt) {

    public static LedgerEntryResponse from(LedgerEntry entry) {
      return new LedgerEntryResponse(
          entry.id(),
          entry.transferId(),
          entry.direction().name(),
          Money.format(entry.amount()),
          "PEN",
          entry.createdAt());
    }
  }
}
