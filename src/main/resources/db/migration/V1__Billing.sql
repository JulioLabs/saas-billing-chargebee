-- Our cached copy of each account's billing state. Chargebee stays the source of truth for money.
CREATE TABLE account_billing (
    account_id                VARCHAR(64) PRIMARY KEY,
    plan_kind                 VARCHAR(20) NOT NULL DEFAULT 'STANDARD',
    status                    VARCHAR(20) NOT NULL,
    trial_ends_at             TIMESTAMPTZ,
    chargebee_customer_id     VARCHAR(100) UNIQUE,
    chargebee_subscription_id VARCHAR(100),
    plan_price_id             VARCHAR(100),
    plan_name                 VARCHAR(200),
    billing_period            VARCHAR(10),
    plan_slots                INTEGER,
    extra_slots               INTEGER,
    extra_slots_at_renewal    INTEGER,
    current_term_start        TIMESTAMPTZ,
    current_term_end          TIMESTAMPTZ,
    ended_at                  TIMESTAMPTZ,
    has_payment_method        BOOLEAN NOT NULL DEFAULT FALSE,
    last_synced_at            TIMESTAMPTZ,
    CONSTRAINT account_billing_plan_kind CHECK (plan_kind IN ('STANDARD', 'MANAGED', 'INTERNAL', 'GRANDFATHERED')),
    CONSTRAINT account_billing_status CHECK (status IN ('TRIAL', 'TRIAL_EXPIRED', 'ACTIVE', 'PAST_DUE', 'NON_RENEWING', 'CANCELLED', 'COMPLIMENTARY'))
);

CREATE INDEX account_billing_trial ON account_billing (status, trial_ends_at);

-- One row per received webhook event. The event id makes redeliveries no-ops. No payload: it holds personal data and the sync re-reads Chargebee.
CREATE TABLE billing_event (
    chargebee_event_id VARCHAR(100) PRIMARY KEY,
    event_type         VARCHAR(100) NOT NULL,
    account_id         VARCHAR(64),
    received_at        TIMESTAMPTZ NOT NULL,
    processed_at       TIMESTAMPTZ,
    error              TEXT
);

CREATE INDEX billing_event_errors ON billing_event (received_at) WHERE error IS NOT NULL;
