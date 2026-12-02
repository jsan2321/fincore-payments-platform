-- FinCore Payments Schema (MVP) - FR-PAY-004, FR-PAY-030..034, FR-PAY-051, FR-PAY-060..065, FR-PAY-073..074
CREATE SCHEMA IF NOT EXISTS payments;

CREATE SEQUENCE IF NOT EXISTS payments.account_number_seq
    START WITH 100
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

CREATE TABLE payments.account_registry (
    account_id        UUID PRIMARY KEY,
    account_number    VARCHAR(16) NOT NULL,
    owner_id          VARCHAR(128) NOT NULL,
    currency          CHAR(3) NOT NULL,
    status            VARCHAR(16) NOT NULL,
    registry_version  BIGINT NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_account_registry_number UNIQUE (account_number),
    CONSTRAINT ck_account_registry_currency CHECK (currency = 'PEN'),
    CONSTRAINT ck_account_registry_status CHECK (status IN ('ACTIVE', 'FROZEN')),
    CONSTRAINT ck_account_registry_version CHECK (registry_version >= 1)
);

CREATE INDEX idx_account_registry_owner
    ON payments.account_registry (owner_id);

CREATE TABLE payments.wallets (
    account_id  UUID PRIMARY KEY,
    balance     NUMERIC(19, 4) NOT NULL DEFAULT 0.0000,
    type        VARCHAR(16) NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_wallets_account FOREIGN KEY (account_id) REFERENCES payments.account_registry (account_id),
    CONSTRAINT ck_wallets_type CHECK (type IN ('CUSTOMER', 'SYSTEM')),
    CONSTRAINT ck_wallets_non_negative_balance CHECK (type = 'SYSTEM' OR balance >= 0)
);

CREATE TABLE payments.transfers (
    id                      UUID PRIMARY KEY,
    type                    VARCHAR(16) NOT NULL,
    source_account_id       UUID NOT NULL,
    destination_account_id  UUID NOT NULL,
    amount                  NUMERIC(19, 4) NOT NULL,
    currency                CHAR(3) NOT NULL,
    status                  VARCHAR(16) NOT NULL,
    reference               VARCHAR(140),
    caller                  VARCHAR(128) NOT NULL,
    correlation_id          VARCHAR(64) NOT NULL,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_transfers_source FOREIGN KEY (source_account_id) REFERENCES payments.wallets (account_id),
    CONSTRAINT fk_transfers_dest FOREIGN KEY (destination_account_id) REFERENCES payments.wallets (account_id),
    CONSTRAINT ck_transfers_type CHECK (type IN ('TRANSFER', 'DEPOSIT')),
    CONSTRAINT ck_transfers_distinct_accounts CHECK (source_account_id <> destination_account_id),
    CONSTRAINT ck_transfers_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_transfers_currency CHECK (currency = 'PEN'),
    CONSTRAINT ck_transfers_status CHECK (status IN ('COMPLETED'))
);

CREATE INDEX idx_transfers_source_created
    ON payments.transfers (source_account_id, created_at DESC, id DESC);

CREATE INDEX idx_transfers_dest_created
    ON payments.transfers (destination_account_id, created_at DESC, id DESC);

CREATE TABLE payments.ledger_entries (
    id           UUID PRIMARY KEY,
    transfer_id  UUID NOT NULL,
    account_id   UUID NOT NULL,
    direction    VARCHAR(8) NOT NULL,
    amount       NUMERIC(19, 4) NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_ledger_transfer FOREIGN KEY (transfer_id) REFERENCES payments.transfers (id),
    CONSTRAINT fk_ledger_wallet FOREIGN KEY (account_id) REFERENCES payments.wallets (account_id),
    CONSTRAINT ck_ledger_direction CHECK (direction IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_ledger_amount_positive CHECK (amount > 0),
    CONSTRAINT uq_ledger_transfer_direction UNIQUE (transfer_id, direction)
);

CREATE INDEX idx_ledger_account_created
    ON payments.ledger_entries (account_id, created_at DESC, id DESC);

CREATE TABLE payments.idempotency_keys (
    caller           VARCHAR(128) NOT NULL,
    idempotency_key  VARCHAR(64) NOT NULL,
    fingerprint      CHAR(64) NOT NULL,
    transfer_id      UUID NOT NULL,
    response_status  SMALLINT NOT NULL,
    response_body    JSONB NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT pk_idempotency_keys PRIMARY KEY (caller, idempotency_key),
    CONSTRAINT fk_idempotency_transfer FOREIGN KEY (transfer_id) REFERENCES payments.transfers (id)
);

CREATE INDEX idx_idempotency_created_at
    ON payments.idempotency_keys (created_at);

CREATE TABLE payments.outbox_events (
    id               BIGSERIAL PRIMARY KEY,
    event_id         UUID NOT NULL,
    event_type       VARCHAR(64) NOT NULL,
    payload          JSONB NOT NULL,
    status           VARCHAR(16) NOT NULL,
    attempts         INTEGER NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_at     TIMESTAMPTZ,
    CONSTRAINT uq_outbox_event_id UNIQUE (event_id),
    CONSTRAINT ck_outbox_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX idx_outbox_pending
    ON payments.outbox_events (next_attempt_at)
    WHERE status = 'PENDING';

CREATE INDEX idx_outbox_published_at
    ON payments.outbox_events (published_at)
    WHERE status = 'PUBLISHED';

CREATE TABLE payments.processed_events (
    event_id      UUID PRIMARY KEY,
    processed_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Append-only protection for ledger_entries (FR-PAY-030) and transfers (FR-PAY-073)
CREATE OR REPLACE FUNCTION payments.prevent_modification()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% on %.% is forbidden (append-only table)',
        TG_OP, TG_TABLE_SCHEMA, TG_TABLE_NAME;
END;
$$;

CREATE TRIGGER trg_ledger_entries_immutable
    BEFORE UPDATE OR DELETE ON payments.ledger_entries
    FOR EACH ROW EXECUTE FUNCTION payments.prevent_modification();

CREATE TRIGGER trg_transfers_immutable
    BEFORE UPDATE OR DELETE ON payments.transfers
    FOR EACH ROW EXECUTE FUNCTION payments.prevent_modification();

-- System TREASURY wallet (FR-PAY-004): sole wallet permitted to hold a negative balance
INSERT INTO payments.account_registry (
    account_id, account_number, owner_id, currency, status, registry_version
) VALUES (
    '00000000-0000-0000-0000-000000000001',
    'FC0000000000',
    'SYSTEM',
    'PEN',
    'ACTIVE',
    1
) ON CONFLICT DO NOTHING;

INSERT INTO payments.wallets (account_id, balance, type, updated_at)
VALUES ('00000000-0000-0000-0000-000000000001', 0.0000, 'SYSTEM', NOW())
ON CONFLICT DO NOTHING;
