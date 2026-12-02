package com.fincore.payments.transfers.application;

import java.util.UUID;

/**
 * Seam called after ledger and wallet balance updates inside the transfer transaction.
 *
 * <p>No-op in production; overridden in {@code TS-07} fault-injection tests to verify full atomic
 * rollback of transfers, ledger entries, wallet balances, idempotency keys, and outbox rows.
 */
@FunctionalInterface
public interface PostPostingHook {
  void afterPosting(UUID transferId);
}
