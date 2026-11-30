CREATE TABLE IF NOT EXISTS agents (
    id BIGSERIAL PRIMARY KEY,
    login VARCHAR(50) NOT NULL UNIQUE,
    full_name VARCHAR(200) NOT NULL,
    phone VARCHAR(30) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    recovery_hash VARCHAR(255) NOT NULL,
    token_version BIGINT NOT NULL DEFAULT 0,
    email VARCHAR(254),
    pending_email VARCHAR(254),
    verify_hash VARCHAR(64),
    verify_until BIGINT,
    verify_after BIGINT,
    reset_hash VARCHAR(64),
    reset_until BIGINT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS properties (
    id BIGSERIAL PRIMARY KEY,
    agent_id BIGINT NOT NULL REFERENCES agents(id),
    address VARCHAR(255) NOT NULL,
    client_full_name VARCHAR(200) NOT NULL,
    client_phone VARCHAR(30) NOT NULL,
    comment VARCHAR(2000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, agent_id)
);

CREATE TABLE IF NOT EXISTS deals (
    id BIGSERIAL PRIMARY KEY,
    agent_id BIGINT NOT NULL REFERENCES agents(id),
    property_id BIGINT NOT NULL,
    deal_date DATE NOT NULL,
    commission_amount NUMERIC(12,2) NOT NULL CHECK (commission_amount >= 0),
    client_full_name VARCHAR(200) NOT NULL,
    client_phone VARCHAR(30) NOT NULL,
    comment VARCHAR(2000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (property_id, agent_id) REFERENCES properties(id, agent_id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS properties_agent_idx ON properties(agent_id);
CREATE INDEX IF NOT EXISTS deals_agent_date_idx ON deals(agent_id, deal_date);
CREATE INDEX IF NOT EXISTS deals_property_idx ON deals(property_id);

CREATE UNIQUE INDEX IF NOT EXISTS agents_email_uq ON agents(email);
CREATE UNIQUE INDEX IF NOT EXISTS agents_reset_uq ON agents(reset_hash);
