-- Initial schema for the shared support queue.
-- Enumerations are stored as text with CHECK constraints rather than native Postgres enums:
-- adding a value later is a one-line constraint change instead of ALTER TYPE.

CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    full_name     VARCHAR(120) NOT NULL,
    role          VARCHAR(20)  NOT NULL CHECK (role IN ('SUPERVISOR', 'AGENT')),
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
-- Emails are compared case-insensitively.
CREATE UNIQUE INDEX ux_users_email ON users (lower(email));

CREATE TABLE tickets (
    id                  BIGSERIAL PRIMARY KEY,
    subject             VARCHAR(200)  NOT NULL,
    description         TEXT          NOT NULL,
    requester_name      VARCHAR(120)  NOT NULL,
    requester_email     VARCHAR(254)  NOT NULL,
    priority            VARCHAR(10)   NOT NULL CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    category            VARCHAR(20)   NOT NULL CHECK (category IN ('BUG', 'BILLING', 'HOW_TO', 'FEATURE_REQUEST', 'ACCOUNT', 'OTHER')),
    status              VARCHAR(10)   NOT NULL CHECK (status IN ('NEW', 'OPEN', 'PENDING', 'RESOLVED', 'CLOSED')),
    assignee_id         BIGINT        REFERENCES users (id),
    created_by_id       BIGINT        NOT NULL REFERENCES users (id),
    created_at          TIMESTAMPTZ   NOT NULL,
    updated_at          TIMESTAMPTZ   NOT NULL,
    resolved_at         TIMESTAMPTZ,
    closed_at           TIMESTAMPTZ,
    archived_at         TIMESTAMPTZ,

    -- SLA clock (see docs/schema.md). The clock only runs while status is NEW or OPEN.
    -- sla_cycle increments every time a resolved/closed ticket is reopened; alert
    -- acknowledgements are scoped to a cycle, so a reopened ticket can alert again.
    sla_cycle           INTEGER       NOT NULL DEFAULT 1,
    sla_target_minutes  INTEGER       NOT NULL CHECK (sla_target_minutes > 0),
    sla_elapsed_seconds BIGINT        NOT NULL DEFAULT 0 CHECK (sla_elapsed_seconds >= 0),
    sla_running_since   TIMESTAMPTZ,
    -- Denormalised: running_since + (target - elapsed). NULL whenever the clock is paused,
    -- which makes "breaching / at risk" a plain indexed range query.
    sla_due_at          TIMESTAMPTZ,

    version             BIGINT        NOT NULL DEFAULT 0,

    CONSTRAINT ck_tickets_clock_consistent CHECK (
        (sla_running_since IS NULL AND sla_due_at IS NULL)
        OR (sla_running_since IS NOT NULL AND sla_due_at IS NOT NULL)
    ),
    CONSTRAINT ck_tickets_clock_only_when_active CHECK (
        sla_running_since IS NULL OR status IN ('NEW', 'OPEN')
    ),
    CONSTRAINT ck_tickets_closed_has_timestamp CHECK (status <> 'CLOSED' OR closed_at IS NOT NULL)
);

CREATE INDEX ix_tickets_assignee   ON tickets (assignee_id) WHERE archived_at IS NULL;
CREATE INDEX ix_tickets_status     ON tickets (status)      WHERE archived_at IS NULL;
CREATE INDEX ix_tickets_created_at ON tickets (created_at);
CREATE INDEX ix_tickets_updated_at ON tickets (updated_at);
CREATE INDEX ix_tickets_sla_due    ON tickets (sla_due_at)  WHERE sla_due_at IS NOT NULL AND archived_at IS NULL;

-- Many-to-many: agents collaborating on tickets (the primary assignee lives on tickets).
CREATE TABLE ticket_collaborators (
    ticket_id   BIGINT      NOT NULL REFERENCES tickets (id),
    user_id     BIGINT      NOT NULL REFERENCES users (id),
    added_by_id BIGINT      NOT NULL REFERENCES users (id),
    added_at    TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (ticket_id, user_id)
);
CREATE INDEX ix_collaborators_user ON ticket_collaborators (user_id);

-- One-to-many: a reply belongs to exactly one ticket. Append-only (trigger below).
CREATE TABLE replies (
    id          BIGSERIAL PRIMARY KEY,
    ticket_id   BIGINT      NOT NULL REFERENCES tickets (id),
    -- The signed-in user who recorded the reply. For customer replies this is the agent who
    -- logged it, since there is no inbound email integration (see docs/architecture.md).
    author_id   BIGINT      NOT NULL REFERENCES users (id),
    author_kind VARCHAR(10) NOT NULL CHECK (author_kind IN ('AGENT', 'CUSTOMER')),
    internal    BOOLEAN     NOT NULL,
    body        TEXT        NOT NULL CHECK (length(btrim(body)) > 0),
    created_at  TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_replies_customer_not_internal CHECK (NOT (author_kind = 'CUSTOMER' AND internal))
);
CREATE INDEX ix_replies_ticket ON replies (ticket_id, created_at, id);

-- The ticket timeline. Append-only (trigger below).
CREATE TABLE ticket_events (
    id         BIGSERIAL PRIMARY KEY,
    ticket_id  BIGINT      NOT NULL REFERENCES tickets (id),
    actor_id   BIGINT      NOT NULL REFERENCES users (id),
    type       VARCHAR(30) NOT NULL CHECK (type IN (
                   'CREATED', 'STATUS_CHANGED', 'REASSIGNED', 'REPLY_ADDED', 'EDITED',
                   'COLLABORATOR_ADDED', 'COLLABORATOR_REMOVED', 'ARCHIVED', 'RESTORED',
                   'SLA_ACKNOWLEDGED')),
    old_value  VARCHAR(500),
    new_value  VARCHAR(500),
    reply_id   BIGINT      REFERENCES replies (id),
    created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_events_ticket ON ticket_events (ticket_id, created_at, id);
-- Dashboard: "resolved per week" scans status changes to RESOLVED by time.
CREATE INDEX ix_events_resolved ON ticket_events (created_at)
    WHERE type = 'STATUS_CHANGED' AND new_value = 'RESOLVED';

-- An acknowledgement silences the SLA alert for one clock cycle of one ticket.
CREATE TABLE sla_acknowledgements (
    ticket_id          BIGINT      NOT NULL REFERENCES tickets (id),
    sla_cycle          INTEGER     NOT NULL,
    acknowledged_by_id BIGINT      NOT NULL REFERENCES users (id),
    acknowledged_at    TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (ticket_id, sla_cycle)
);

-- History you cannot rewrite: reject UPDATE and DELETE on replies and timeline events for
-- every database user the application connects as, regardless of what the API allows.
CREATE FUNCTION forbid_history_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only: % is not allowed', TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_replies_append_only
    BEFORE UPDATE OR DELETE ON replies
    FOR EACH ROW EXECUTE FUNCTION forbid_history_mutation();

CREATE TRIGGER trg_ticket_events_append_only
    BEFORE UPDATE OR DELETE ON ticket_events
    FOR EACH ROW EXECUTE FUNCTION forbid_history_mutation();

-- TRUNCATE bypasses row triggers, so block it too.
CREATE TRIGGER trg_replies_no_truncate
    BEFORE TRUNCATE ON replies
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_history_mutation();

CREATE TRIGGER trg_ticket_events_no_truncate
    BEFORE TRUNCATE ON ticket_events
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_history_mutation();
