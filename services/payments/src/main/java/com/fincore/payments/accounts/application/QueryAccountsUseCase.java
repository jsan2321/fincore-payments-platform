package com.fincore.payments.accounts.application;

import com.fincore.payments.shared.domain.AccountNotFoundException;
import com.fincore.payments.shared.security.CallerPrincipal;
import com.fincore.payments.shared.web.CursorCodec;
import com.fincore.payments.shared.web.CursorPage;
import com.fincore.payments.wallets.application.AccountRegistryPort;
import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads account metadata (no balances) enforcing ownership (FR-ACC-005, FR-ACC-010, FR-ACC-013).
 */
@Service
public class QueryAccountsUseCase {

  private final AccountRegistryPort accountRegistryPort;

  public QueryAccountsUseCase(AccountRegistryPort accountRegistryPort) {
    this.accountRegistryPort = accountRegistryPort;
  }

  @Transactional(readOnly = true)
  public CursorPage<AccountRegistryEntry> list(
      CallerPrincipal caller, String ownerIdParam, String cursorParam, int limit) {
    String effectiveOwner = caller.isAdmin() ? ownerIdParam : caller.sub();
    CursorCodec.Cursor cursor = CursorCodec.decode(cursorParam);
    Instant cursorTs = cursor == null ? null : cursor.createdAt();
    UUID cursorId = cursor == null ? null : cursor.id();

    List<AccountRegistryEntry> rows =
        accountRegistryPort.listAccounts(effectiveOwner, cursorTs, cursorId, limit + 1);

    boolean hasMore = rows.size() > limit;
    List<AccountRegistryEntry> pageItems = hasMore ? rows.subList(0, limit) : rows;
    String nextCursor = null;
    if (hasMore && !pageItems.isEmpty()) {
      AccountRegistryEntry last = pageItems.get(pageItems.size() - 1);
      nextCursor = CursorCodec.encode(last.createdAt(), last.accountId());
    }
    return new CursorPage<>(pageItems, nextCursor);
  }

  @Transactional(readOnly = true)
  public AccountRegistryEntry getById(CallerPrincipal caller, UUID accountId) {
    AccountRegistryEntry entry =
        accountRegistryPort
            .findAccountById(accountId)
            .filter(a -> !"SYSTEM".equals(a.ownerId()))
            .orElseThrow(() -> new AccountNotFoundException("Account not found"));
    if (!caller.isAdmin() && !entry.isOwnedBy(caller.sub())) {
      throw new AccountNotFoundException("Account not found");
    }
    return entry;
  }
}
