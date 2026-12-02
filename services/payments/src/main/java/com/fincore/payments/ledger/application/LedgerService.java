package com.fincore.payments.ledger.application;

import com.fincore.payments.ledger.domain.LedgerEntry;
import com.fincore.payments.shared.domain.AccountNotFoundException;
import com.fincore.payments.shared.domain.ForbiddenOperationException;
import com.fincore.payments.shared.security.CallerPrincipal;
import com.fincore.payments.shared.web.CursorCodec;
import com.fincore.payments.shared.web.CursorPage;
import com.fincore.payments.wallets.application.AccountRegistryPort;
import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LedgerService implements LedgerPort {

  private final LedgerRepository ledgerRepository;
  private final AccountRegistryPort accountRegistryPort;

  public LedgerService(LedgerRepository ledgerRepository, AccountRegistryPort accountRegistryPort) {
    this.ledgerRepository = ledgerRepository;
    this.accountRegistryPort = accountRegistryPort;
  }

  @Override
  public void recordDoubleEntry(
      UUID transferId,
      UUID sourceAccountId,
      UUID destinationAccountId,
      BigDecimal amount,
      Instant createdAt) {
    ledgerRepository.insertDoubleEntry(
        transferId, sourceAccountId, destinationAccountId, amount, createdAt);
  }

  @Transactional(readOnly = true)
  public CursorPage<LedgerEntry> listByAccount(
      UUID accountId, CallerPrincipal caller, String cursorParam, int limit) {
    AccountRegistryEntry account =
        accountRegistryPort
            .findAccountById(accountId)
            .orElseThrow(() -> new AccountNotFoundException("Account not found"));
    if (!caller.isAdmin() && !account.isOwnedBy(caller.sub())) {
      throw new ForbiddenOperationException("Caller does not own this wallet");
    }
    CursorCodec.Cursor cursor = CursorCodec.decode(cursorParam);
    Instant cursorTs = cursor == null ? null : cursor.createdAt();
    UUID cursorId = cursor == null ? null : cursor.id();

    List<LedgerEntry> rows =
        ledgerRepository.findByAccount(accountId, cursorTs, cursorId, limit + 1);
    boolean hasMore = rows.size() > limit;
    List<LedgerEntry> pageItems = hasMore ? rows.subList(0, limit) : rows;
    String nextCursor = null;
    if (hasMore && !pageItems.isEmpty()) {
      LedgerEntry last = pageItems.get(pageItems.size() - 1);
      nextCursor = CursorCodec.encode(last.createdAt(), last.id());
    }
    return new CursorPage<>(pageItems, nextCursor);
  }
}
