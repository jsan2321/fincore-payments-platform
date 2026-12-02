package com.fincore.payments.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Reusable TS-17 ledger reconciliation checks (FR-PAY-031, 032, 033, 060, NFR-REL-002). Every check
 * must return 0 discrepancy rows.
 */
public final class LedgerReconciliationAssertions {

  private LedgerReconciliationAssertions() {}

  public static void assertZeroDiscrepancies(JdbcClient jdbc) {
    List<Map<String, Object>> negativeBalances =
        jdbc.sql(
                """
                SELECT account_id, balance, type
                FROM payments.wallets
                WHERE type <> 'SYSTEM' AND balance < 0
                """)
            .query()
            .listOfRows();
    assertThat(negativeBalances).as("Negative non-system balances").isEmpty();

    List<Map<String, Object>> unbalancedTransfers =
        jdbc.sql(
                """
                SELECT t.id AS transfer_id,
                       COUNT(le.id) AS entry_count,
                       COALESCE(SUM(CASE WHEN le.direction = 'CREDIT' THEN le.amount ELSE -le.amount END), 0) AS signed_sum
                FROM payments.transfers t
                LEFT JOIN payments.ledger_entries le ON le.transfer_id = t.id
                GROUP BY t.id
                HAVING COUNT(le.id) <> 2
                    OR COALESCE(SUM(CASE WHEN le.direction = 'CREDIT' THEN le.amount ELSE -le.amount END), 0) <> 0
                """)
            .query()
            .listOfRows();
    assertThat(unbalancedTransfers).as("Unbalanced transfers").isEmpty();

    List<Map<String, Object>> walletMismatches =
        jdbc.sql(
                """
                SELECT w.account_id,
                       w.balance AS wallet_balance,
                       COALESCE(SUM(CASE WHEN le.direction = 'CREDIT' THEN le.amount ELSE -le.amount END), 0) AS ledger_balance
                FROM payments.wallets w
                LEFT JOIN payments.ledger_entries le ON le.account_id = w.account_id
                GROUP BY w.account_id, w.balance
                HAVING w.balance <> COALESCE(SUM(CASE WHEN le.direction = 'CREDIT' THEN le.amount ELSE -le.amount END), 0)
                """)
            .query()
            .listOfRows();
    assertThat(walletMismatches).as("Wallet vs ledger balance mismatches").isEmpty();

    List<Map<String, Object>> missingOutbox =
        jdbc.sql(
                """
                SELECT t.id AS transfer_id
                FROM payments.transfers t
                LEFT JOIN payments.outbox_events o ON (o.payload->'payload'->>'transferId')::uuid = t.id
                WHERE o.id IS NULL
                """)
            .query()
            .listOfRows();
    assertThat(missingOutbox).as("Committed transfers missing outbox rows").isEmpty();
  }
}
