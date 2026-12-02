package com.fincore.payments.transfers.application;

import com.fincore.payments.shared.domain.AccountNotFoundException;
import com.fincore.payments.shared.domain.ForbiddenOperationException;
import com.fincore.payments.shared.domain.TransferNotFoundException;
import com.fincore.payments.shared.security.CallerPrincipal;
import com.fincore.payments.shared.web.CursorCodec;
import com.fincore.payments.shared.web.CursorPage;
import com.fincore.payments.transfers.domain.Transfer;
import com.fincore.payments.wallets.application.AccountRegistryPort;
import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read queries for transfers with customer ownership filtering (FR-PAY-072). */
@Service
public class QueryTransfersUseCase {

  private final TransferRepository transferRepository;
  private final AccountRegistryPort accountRegistryPort;

  public QueryTransfersUseCase(
      TransferRepository transferRepository, AccountRegistryPort accountRegistryPort) {
    this.transferRepository = transferRepository;
    this.accountRegistryPort = accountRegistryPort;
  }

  @Transactional(readOnly = true)
  public Transfer getById(CallerPrincipal caller, UUID transferId) {
    Transfer transfer =
        transferRepository
            .findById(transferId)
            .orElseThrow(() -> new TransferNotFoundException("Transfer not found"));

    if (!caller.isAdmin()) {
      boolean ownsSource =
          accountRegistryPort
              .findAccountById(transfer.sourceAccountId())
              .map(a -> a.isOwnedBy(caller.sub()))
              .orElse(false);
      boolean ownsDest =
          accountRegistryPort
              .findAccountById(transfer.destinationAccountId())
              .map(a -> a.isOwnedBy(caller.sub()))
              .orElse(false);
      if (!ownsSource && !ownsDest) {
        throw new TransferNotFoundException("Transfer not found");
      }
    }
    return transfer;
  }

  @Transactional(readOnly = true)
  public CursorPage<Transfer> list(
      CallerPrincipal caller,
      UUID accountId,
      Instant from,
      Instant to,
      String cursorParam,
      int limit) {
    if (!caller.isAdmin() && accountId != null) {
      AccountRegistryEntry account =
          accountRegistryPort
              .findAccountById(accountId)
              .orElseThrow(() -> new AccountNotFoundException("Account not found"));
      if (!account.isOwnedBy(caller.sub())) {
        throw new ForbiddenOperationException("Caller does not own the requested account");
      }
    }

    CursorCodec.Cursor cursor = CursorCodec.decode(cursorParam);
    Instant cursorTs = cursor == null ? null : cursor.createdAt();
    UUID cursorId = cursor == null ? null : cursor.id();
    String ownerFilter = caller.isAdmin() ? null : caller.sub();

    List<Transfer> rows =
        transferRepository.findFiltered(
            ownerFilter, accountId, from, to, cursorTs, cursorId, limit + 1);
    boolean hasMore = rows.size() > limit;
    List<Transfer> pageItems = hasMore ? rows.subList(0, limit) : rows;
    String nextCursor = null;
    if (hasMore && !pageItems.isEmpty()) {
      Transfer last = pageItems.get(pageItems.size() - 1);
      nextCursor = CursorCodec.encode(last.createdAt(), last.id());
    }
    return new CursorPage<>(pageItems, nextCursor);
  }
}
