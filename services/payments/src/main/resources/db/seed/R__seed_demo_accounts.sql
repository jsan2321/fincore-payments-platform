-- Demo accounts for local development (NFR-POR-002).
-- Wallets start at 0.0000 so balance == sum(ledger_entries) holds; fund via POST /v1/deposits (Demo D1).
INSERT INTO payments.account_registry (
    account_id, account_number, owner_id, currency, status, registry_version
) VALUES
    ('10000001-0000-4000-8000-000000000001', 'FC0000000001', '11111111-1111-1111-1111-111111111111', 'PEN', 'ACTIVE', 1),
    ('10000002-0000-4000-8000-000000000002', 'FC0000000002', '22222222-2222-2222-2222-222222222222', 'PEN', 'ACTIVE', 1),
    ('10000003-0000-4000-8000-000000000003', 'FC0000000003', '11111111-1111-1111-1111-111111111111', 'PEN', 'ACTIVE', 1)
ON CONFLICT DO NOTHING;

INSERT INTO payments.wallets (account_id, balance, type, updated_at)
VALUES
    ('10000001-0000-4000-8000-000000000001', 0.0000, 'CUSTOMER', NOW()),
    ('10000002-0000-4000-8000-000000000002', 0.0000, 'CUSTOMER', NOW()),
    ('10000003-0000-4000-8000-000000000003', 0.0000, 'CUSTOMER', NOW())
ON CONFLICT DO NOTHING;
