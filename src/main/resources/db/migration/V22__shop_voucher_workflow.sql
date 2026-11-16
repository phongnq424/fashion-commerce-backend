-- Shop voucher management and immutable checkout voucher quotes.

ALTER TABLE vouchers ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE vouchers ADD CONSTRAINT ck_vouchers_version CHECK (version >= 0);

ALTER TABLE checkout_snapshots
    ADD COLUMN voucher_snapshot JSONB NOT NULL DEFAULT '[]'::jsonb;
ALTER TABLE checkout_snapshots
    ADD CONSTRAINT ck_checkout_snapshots_vouchers
        CHECK (jsonb_typeof(voucher_snapshot) = 'array');

CREATE INDEX ix_vouchers_shop_window
    ON vouchers (shop_id, is_active, starts_at, ends_at);

CREATE TABLE voucher_events (
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    voucher_id UUID NOT NULL,
    actor_user_id UUID NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    note VARCHAR(500),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_voucher_events PRIMARY KEY (id),
    CONSTRAINT fk_voucher_events_voucher FOREIGN KEY (voucher_id)
        REFERENCES vouchers (id) ON DELETE RESTRICT,
    CONSTRAINT fk_voucher_events_actor FOREIGN KEY (actor_user_id)
        REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_voucher_events_type CHECK (event_type IN ('CREATED','UPDATED','ACTIVATED','DEACTIVATED'))
);

CREATE INDEX ix_voucher_events_timeline
    ON voucher_events (voucher_id, occurred_at, id);
