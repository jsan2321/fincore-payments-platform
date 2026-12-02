package com.fincore.payments.accounts.adapters.in.web;

import com.fincore.payments.accounts.application.ChangeAccountStatusUseCase;
import com.fincore.payments.accounts.application.OpenAccountUseCase;
import com.fincore.payments.accounts.application.QueryAccountsUseCase;
import com.fincore.payments.shared.security.CallerPrincipal;
import com.fincore.payments.shared.web.CursorPage;
import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import com.fincore.payments.wallets.domain.AccountStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** MVP minimal accounts API inside Payments (FR-ACC-003, 005, 006, 010, 013). */
@RestController
@RequestMapping("/v1/accounts")
@Tag(name = "Accounts (MVP)", description = "Account opening, listing, and status lifecycle")
@SecurityRequirement(name = "bearer-jwt")
public class AccountController {

  private final OpenAccountUseCase openAccountUseCase;
  private final QueryAccountsUseCase queryAccountsUseCase;
  private final ChangeAccountStatusUseCase changeAccountStatusUseCase;

  public AccountController(
      OpenAccountUseCase openAccountUseCase,
      QueryAccountsUseCase queryAccountsUseCase,
      ChangeAccountStatusUseCase changeAccountStatusUseCase) {
    this.openAccountUseCase = openAccountUseCase;
    this.queryAccountsUseCase = queryAccountsUseCase;
    this.changeAccountStatusUseCase = changeAccountStatusUseCase;
  }

  @PostMapping
  @PreAuthorize("hasRole('CUSTOMER')")
  @Operation(summary = "Open a new PEN account for the authenticated customer")
  public ResponseEntity<AccountResponse> openAccount(
      @Valid @RequestBody(required = false) OpenAccountRequest request,
      Authentication authentication) {
    CallerPrincipal caller = CallerPrincipal.from(authentication);
    String currency = request == null ? "PEN" : request.currency();
    AccountRegistryEntry created = openAccountUseCase.open(caller, currency);
    return ResponseEntity.status(HttpStatus.CREATED).body(AccountResponse.from(created));
  }

  @GetMapping
  @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
  @Operation(summary = "List accounts (own accounts for customer, all for admin)")
  public CursorPage<AccountResponse> listAccounts(
      @RequestParam(required = false) String ownerId,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
      Authentication authentication) {
    CallerPrincipal caller = CallerPrincipal.from(authentication);
    CursorPage<AccountRegistryEntry> page =
        queryAccountsUseCase.list(caller, ownerId, cursor, limit);
    return new CursorPage<>(
        page.items().stream().map(AccountResponse::from).toList(), page.nextCursor());
  }

  @GetMapping("/{id}")
  @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
  @Operation(summary = "Get account details by ID (never returns balance)")
  public AccountResponse getAccount(@PathVariable UUID id, Authentication authentication) {
    CallerPrincipal caller = CallerPrincipal.from(authentication);
    return AccountResponse.from(queryAccountsUseCase.getById(caller, id));
  }

  @PatchMapping("/{id}/status")
  @PreAuthorize("hasRole('ADMIN')")
  @Operation(summary = "Freeze or unfreeze an account (Admin only)")
  public AccountResponse changeStatus(
      @PathVariable UUID id, @Valid @RequestBody ChangeAccountStatusRequest request) {
    AccountRegistryEntry updated =
        changeAccountStatusUseCase.changeStatus(id, request.status(), request.reasonCode());
    return AccountResponse.from(updated);
  }

  public record OpenAccountRequest(String currency) {}

  public record ChangeAccountStatusRequest(
      @NotNull AccountStatus status,
      @NotBlank @Pattern(regexp = "^[A-Z0-9_]{1,64}$") String reasonCode) {}

  public record AccountResponse(
      UUID accountId,
      String accountNumber,
      String ownerId,
      String currency,
      String status,
      long version,
      Instant createdAt) {

    public static AccountResponse from(AccountRegistryEntry entry) {
      return new AccountResponse(
          entry.accountId(),
          entry.accountNumber(),
          entry.ownerId(),
          entry.currency().name(),
          entry.status().name(),
          entry.registryVersion(),
          entry.createdAt());
    }
  }
}
