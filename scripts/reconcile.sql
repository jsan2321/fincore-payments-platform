-- FinCore Financial Reconciliation Queries (FR-PAY-031, 032, 033, 060, NFR-REL-002, TS-17)
-- All queries MUST return 0 rows.

-- 1. Negative balances on non-system wallets
SELECT account_id, balance, type
FROM payments.wallets
WHERE type <> 'SYSTEM' AND balance < 0;

-- 2. Unbalanced transfers (must have exactly 2 entries summing to 0)
SELECT t.id AS transfer_id,
       COUNT(le.id) AS entry_count,
       COALESCE(SUM(CASE WHEN le.direction = 'CREDIT' THEN le.amount ELSE -le.amount END), 0) AS signed_sum
FROM payments.transfers t
LEFT JOIN payments.ledger_entries le ON le.transfer_id = t.id
GROUP BY t.id
HAVING COUNT(le.id) <> 2
    OR COALESCE(SUM(CASE WHEN le.direction = 'CREDIT' THEN le.amount ELSE -le.amount END), 0) <> 0;

-- 3. Wallet materialized balance vs. ledger sum mismatch
SELECT w.account_id,
       w.balance AS wallet_balance,
       COALESCE(SUM(CASE WHEN le.direction = 'CREDIT' THEN le.amount ELSE -le.amount END), 0) AS ledger_balance
FROM payments.wallets w
LEFT JOIN payments.ledger_entries le ON le.account_id = w.account_id
GROUP BY w.account_id, w.balance
HAVING w.balance <> COALESCE(SUM(CASE WHEN le.direction = 'CREDIT' THEN le.amount ELSE -le.amount END), 0);

-- 4. Committed transfers missing an outbox event
SELECT t.id AS transfer_id
FROM payments.transfers t
LEFT JOIN payments.outbox_events o ON (o.payload->'payload'->>'transferId')::uuid = t.id
WHERE o.id IS NULL;
