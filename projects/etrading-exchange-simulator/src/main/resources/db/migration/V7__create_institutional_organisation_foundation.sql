-- V7: Multi-organisation & trading-account foundation (IN-101)
-- Approved ADRs: ADR-0012 (app-layer tenancy, no RLS), ADR-0014 (legacy identity quarantine).
-- Strictly additive: zero destructive changes, zero historical order rewriting, zero auto-mapping
-- of existing app_users (ops-admin / ops-trader remain org_id=NULL, desk_id=NULL).

CREATE TABLE organizations (
    org_id      VARCHAR(32)  PRIMARY KEY,
    name        VARCHAR(120) NOT NULL,
    org_type    VARCHAR(20)  NOT NULL CHECK (org_type IN ('BUY_SIDE', 'BROKER_DEALER', 'EXCHANGE', 'LEGACY')),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT ck_organizations_id_format CHECK (org_id ~ '^[A-Z0-9-]+$'),
    -- Supports composite FK type enforcement in client_broker_relationships without triggers.
    CONSTRAINT uq_organizations_id_type UNIQUE (org_id, org_type)
);

CREATE TABLE desks (
    desk_id     VARCHAR(40)  PRIMARY KEY,
    org_id      VARCHAR(32)  NOT NULL REFERENCES organizations (org_id),
    code        VARCHAR(32)  NOT NULL,
    name        VARCHAR(120) NOT NULL,
    desk_type   VARCHAR(24)  NOT NULL CHECK (
                    desk_type IN ('EXECUTION', 'PM', 'SALES_TRADING', 'MARKET_OPS', 'RISK', 'COMPLIANCE', 'OPS')
                ),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT ck_desks_id_format CHECK (desk_id ~ '^[A-Z0-9-]+$'),
    CONSTRAINT uq_desks_org_code UNIQUE (org_id, code),
    -- Supports composite FK enforcement ensuring app_users.desk_id belongs to app_users.org_id.
    CONSTRAINT uq_desks_org_desk UNIQUE (org_id, desk_id)
);

CREATE INDEX idx_desks_org_id ON desks (org_id);

CREATE TABLE trading_accounts (
    account_id   VARCHAR(40)  PRIMARY KEY,
    org_id       VARCHAR(32)  NOT NULL REFERENCES organizations (org_id),
    account_code VARCHAR(40)  NOT NULL,
    name         VARCHAR(120) NOT NULL,
    account_type VARCHAR(24)  NOT NULL CHECK (
                     account_type IN ('CLIENT_FUND', 'PROP', 'BROKER_FACILITATION', 'HOUSE')
                 ),
    active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT ck_trading_accounts_id_format CHECK (account_id ~ '^[A-Z0-9-]+$'),
    CONSTRAINT uq_trading_accounts_org_code UNIQUE (org_id, account_code)
);

CREATE INDEX idx_trading_accounts_org_id ON trading_accounts (org_id);

CREATE TABLE client_broker_relationships (
    relationship_id VARCHAR(64) PRIMARY KEY,
    client_org_id   VARCHAR(32) NOT NULL,
    client_org_type VARCHAR(20) NOT NULL DEFAULT 'BUY_SIDE' CHECK (client_org_type = 'BUY_SIDE'),
    broker_org_id   VARCHAR(32) NOT NULL,
    broker_org_type VARCHAR(20) NOT NULL DEFAULT 'BROKER_DEALER' CHECK (broker_org_type = 'BROKER_DEALER'),
    status          VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED', 'TERMINATED')),
    dma_enabled     BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT ck_cbr_id_format CHECK (relationship_id ~ '^[A-Z0-9-]+$'),
    CONSTRAINT ck_cbr_distinct_orgs CHECK (client_org_id <> broker_org_id),
    CONSTRAINT fk_cbr_client_org FOREIGN KEY (client_org_id, client_org_type)
        REFERENCES organizations (org_id, org_type),
    CONSTRAINT fk_cbr_broker_org FOREIGN KEY (broker_org_id, broker_org_type)
        REFERENCES organizations (org_id, org_type),
    CONSTRAINT uq_cbr_client_broker UNIQUE (client_org_id, broker_org_id)
);

CREATE INDEX idx_cbr_broker_org_id ON client_broker_relationships (broker_org_id);

-- ADR-0014: Nullable institutional references on app_users.
-- NULL means unprovisioned (zero institutional privileges). Existing users are NEVER auto-mapped.
ALTER TABLE app_users
    ADD COLUMN org_id  VARCHAR(32) NULL REFERENCES organizations (org_id),
    ADD COLUMN desk_id VARCHAR(40) NULL,
    ADD CONSTRAINT ck_app_users_desk_requires_org CHECK (desk_id IS NULL OR org_id IS NOT NULL),
    ADD CONSTRAINT fk_app_users_org_desk FOREIGN KEY (org_id, desk_id)
        REFERENCES desks (org_id, desk_id);

-- Deterministic, idempotent seed data (safe if re-run).
INSERT INTO organizations (org_id, name, org_type, active) VALUES
    ('ORG-AM-NORTH',          'Northstar Asset Management',    'BUY_SIDE',      TRUE),
    ('ORG-AM-CREST',          'Crestline Global Capital',      'BUY_SIDE',      TRUE),
    ('ORG-BD-APEX',           'Apex Institutional Securities', 'BROKER_DEALER', TRUE),
    ('ORG-EX-CORE',           'Meridian Core Exchange',        'EXCHANGE',      TRUE),
    ('ORG-LEGACY-UNASSIGNED', 'Legacy Unassigned',             'LEGACY',        FALSE)
ON CONFLICT (org_id) DO NOTHING;

INSERT INTO desks (desk_id, org_id, code, name, desk_type, active) VALUES
    ('DESK-NORTH-EXEC', 'ORG-AM-NORTH', 'EQ_EXEC',      'Equities Execution Desk',        'EXECUTION',     TRUE),
    ('DESK-NORTH-PM',   'ORG-AM-NORTH', 'EQ_PM',        'Equities Portfolio Management',  'PM',            TRUE),
    ('DESK-CREST-EXEC', 'ORG-AM-CREST', 'QUANT_EXEC',   'Quant Equities Execution',       'EXECUTION',     TRUE),
    ('DESK-APEX-ST',    'ORG-BD-APEX',  'EQ_SALES_TRD', 'Cash Equities Sales-Trading',    'SALES_TRADING', TRUE),
    ('DESK-APEX-ALGO',  'ORG-BD-APEX',  'ALGO_EXEC',    'Algorithmic Execution Desk',     'EXECUTION',     TRUE),
    ('DESK-EX-OPS',     'ORG-EX-CORE',  'MKT_OPS',      'Market Operations',              'MARKET_OPS',    TRUE),
    ('DESK-EX-SURV',    'ORG-EX-CORE',  'SURV',         'Surveillance & Compliance',      'COMPLIANCE',    TRUE)
ON CONFLICT (desk_id) DO NOTHING;

INSERT INTO trading_accounts (account_id, org_id, account_code, name, account_type, active) VALUES
    ('ACCT-NORTH-EQ-A', 'ORG-AM-NORTH', 'FUND-EQ-A',     'Northstar US Equities Fund A',    'CLIENT_FUND',         TRUE),
    ('ACCT-NORTH-EQ-B', 'ORG-AM-NORTH', 'FUND-EQ-B',     'Northstar Global Growth Fund B',  'CLIENT_FUND',         TRUE),
    ('ACCT-CREST-EQ-1', 'ORG-AM-CREST', 'CREST-QUANT-1', 'Crestline Systematic Equities',   'CLIENT_FUND',         TRUE),
    ('ACCT-APEX-FACIL', 'ORG-BD-APEX',  'APEX-FACIL',    'Apex Client Facilitation',        'BROKER_FACILITATION', TRUE)
ON CONFLICT (account_id) DO NOTHING;

INSERT INTO client_broker_relationships (
    relationship_id, client_org_id, client_org_type, broker_org_id, broker_org_type, status, dma_enabled
) VALUES
    ('CBR-NORTH-APEX', 'ORG-AM-NORTH', 'BUY_SIDE', 'ORG-BD-APEX', 'BROKER_DEALER', 'ACTIVE', TRUE),
    ('CBR-CREST-APEX', 'ORG-AM-CREST', 'BUY_SIDE', 'ORG-BD-APEX', 'BROKER_DEALER', 'ACTIVE', TRUE)
ON CONFLICT (relationship_id) DO NOTHING;
