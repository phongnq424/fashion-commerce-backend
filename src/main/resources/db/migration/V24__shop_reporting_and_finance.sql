-- Auditable shop finance ledger, settlement and manual payout workflow.

ALTER TABLE shop_orders ADD CONSTRAINT uq_shop_orders_id_shop_id UNIQUE(id,shop_id);
CREATE INDEX ix_shop_orders_reporting ON shop_orders(shop_id,created_at,status);
CREATE INDEX ix_refunds_succeeded_processed ON refunds(processed_at,shop_order_id)
    WHERE status='SUCCEEDED';

CREATE TABLE shop_finance_settings (
    shop_id UUID NOT NULL,
    platform_fee_rate_bp INTEGER NOT NULL DEFAULT 500,
    minimum_payout_minor BIGINT NOT NULL DEFAULT 100000,
    version BIGINT NOT NULL DEFAULT 0,
    updated_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_shop_finance_settings PRIMARY KEY (shop_id),
    CONSTRAINT fk_shop_finance_settings_shop FOREIGN KEY (shop_id) REFERENCES shops(id) ON DELETE RESTRICT,
    CONSTRAINT fk_shop_finance_settings_actor FOREIGN KEY (updated_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT ck_shop_finance_settings_fee CHECK (platform_fee_rate_bp BETWEEN 0 AND 5000),
    CONSTRAINT ck_shop_finance_settings_minimum CHECK (minimum_payout_minor > 0),
    CONSTRAINT ck_shop_finance_settings_version CHECK (version >= 0)
);
CREATE TRIGGER trg_shop_finance_settings_updated_at BEFORE UPDATE ON shop_finance_settings
    FOR EACH ROW EXECUTE FUNCTION fc_set_updated_at();

CREATE TABLE shop_finance_accounts (
    shop_id UUID NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'VND',
    available_balance_minor BIGINT NOT NULL DEFAULT 0,
    pending_payout_minor BIGINT NOT NULL DEFAULT 0,
    paid_out_minor BIGINT NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_shop_finance_accounts PRIMARY KEY (shop_id),
    CONSTRAINT fk_shop_finance_accounts_shop FOREIGN KEY (shop_id) REFERENCES shops(id) ON DELETE RESTRICT,
    CONSTRAINT ck_shop_finance_accounts_currency CHECK (currency = 'VND'),
    CONSTRAINT ck_shop_finance_accounts_pending CHECK (pending_payout_minor >= 0),
    CONSTRAINT ck_shop_finance_accounts_paid CHECK (paid_out_minor >= 0),
    CONSTRAINT ck_shop_finance_accounts_version CHECK (version >= 0)
);
CREATE TRIGGER trg_shop_finance_accounts_updated_at BEFORE UPDATE ON shop_finance_accounts
    FOR EACH ROW EXECUTE FUNCTION fc_set_updated_at();

CREATE TABLE shop_finance_settlements (
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    shop_id UUID NOT NULL,
    shop_order_id UUID NOT NULL,
    cod_collection_id UUID,
    currency CHAR(3) NOT NULL DEFAULT 'VND',
    gross_sales_minor BIGINT NOT NULL,
    fee_base_minor BIGINT NOT NULL,
    platform_fee_rate_bp INTEGER NOT NULL,
    platform_fee_minor BIGINT NOT NULL,
    refunded_minor BIGINT NOT NULL DEFAULT 0,
    fee_reversed_minor BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING_RECONCILIATION',
    settled_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_shop_finance_settlements PRIMARY KEY (id),
    CONSTRAINT uq_shop_finance_settlements_order UNIQUE (shop_order_id),
    CONSTRAINT uq_shop_finance_settlements_cod UNIQUE (cod_collection_id),
    CONSTRAINT fk_shop_finance_settlements_shop FOREIGN KEY (shop_id) REFERENCES shops(id) ON DELETE RESTRICT,
    CONSTRAINT fk_shop_finance_settlements_order FOREIGN KEY (shop_order_id,shop_id)
        REFERENCES shop_orders(id,shop_id) ON DELETE RESTRICT,
    CONSTRAINT fk_shop_finance_settlements_cod FOREIGN KEY (cod_collection_id)
        REFERENCES cod_collections(id) ON DELETE RESTRICT,
    CONSTRAINT ck_shop_finance_settlements_amounts CHECK (
        gross_sales_minor >= 0 AND fee_base_minor >= 0 AND platform_fee_minor >= 0
        AND refunded_minor >= 0 AND fee_reversed_minor >= 0
        AND platform_fee_minor <= fee_base_minor AND fee_reversed_minor <= platform_fee_minor),
    CONSTRAINT ck_shop_finance_settlements_fee CHECK (platform_fee_rate_bp BETWEEN 0 AND 5000),
    CONSTRAINT ck_shop_finance_settlements_status CHECK (status IN (
        'PENDING_RECONCILIATION','SETTLED','PARTIALLY_REFUNDED','FULLY_REFUNDED')),
    CONSTRAINT ck_shop_finance_settlements_state CHECK (
        (status='PENDING_RECONCILIATION' AND settled_at IS NULL)
        OR (status<>'PENDING_RECONCILIATION' AND settled_at IS NOT NULL))
);
CREATE INDEX ix_shop_finance_settlements_shop ON shop_finance_settlements(shop_id,settled_at DESC,id);
CREATE TRIGGER trg_shop_finance_settlements_updated_at BEFORE UPDATE ON shop_finance_settlements
    FOR EACH ROW EXECUTE FUNCTION fc_set_updated_at();

CREATE TABLE shop_finance_entries (
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    shop_id UUID NOT NULL,
    entry_type VARCHAR(40) NOT NULL,
    amount_minor BIGINT NOT NULL,
    balance_after_minor BIGINT NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'VND',
    reference_type VARCHAR(40) NOT NULL,
    reference_id UUID NOT NULL,
    description VARCHAR(500),
    actor_user_id UUID,
    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_shop_finance_entries PRIMARY KEY (id),
    CONSTRAINT uq_shop_finance_entries_event UNIQUE(entry_type,reference_type,reference_id),
    CONSTRAINT fk_shop_finance_entries_shop FOREIGN KEY (shop_id) REFERENCES shops(id) ON DELETE RESTRICT,
    CONSTRAINT fk_shop_finance_entries_actor FOREIGN KEY (actor_user_id) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT ck_shop_finance_entries_type CHECK (entry_type IN (
        'SALE_CREDIT','PLATFORM_FEE','REFUND_DEBIT','FEE_REVERSAL',
        'PAYOUT_RESERVED','PAYOUT_RELEASED','PAYOUT_PAID')),
    CONSTRAINT ck_shop_finance_entries_currency CHECK (currency='VND')
);
CREATE INDEX ix_shop_finance_entries_shop ON shop_finance_entries(shop_id,occurred_at DESC,id DESC);

CREATE TABLE shop_payout_requests (
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    payout_number VARCHAR(32) NOT NULL,
    shop_id UUID NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'VND',
    status VARCHAR(24) NOT NULL DEFAULT 'REQUESTED',
    seller_note VARCHAR(500),
    decision_note VARCHAR(500),
    requested_by UUID NOT NULL,
    reviewed_by UUID,
    reviewed_at TIMESTAMPTZ,
    paid_by UUID,
    paid_at TIMESTAMPTZ,
    payment_reference VARCHAR(160),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_shop_payout_requests PRIMARY KEY(id),
    CONSTRAINT uq_shop_payout_requests_number UNIQUE(payout_number),
    CONSTRAINT uq_shop_payout_requests_idempotency UNIQUE(shop_id,idempotency_key),
    CONSTRAINT uq_shop_payout_requests_reference UNIQUE(payment_reference),
    CONSTRAINT fk_shop_payout_requests_shop FOREIGN KEY(shop_id) REFERENCES shops(id) ON DELETE RESTRICT,
    CONSTRAINT fk_shop_payout_requests_requester FOREIGN KEY(requested_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_shop_payout_requests_reviewer FOREIGN KEY(reviewed_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_shop_payout_requests_payer FOREIGN KEY(paid_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT ck_shop_payout_requests_amount CHECK(amount_minor>0),
    CONSTRAINT ck_shop_payout_requests_idempotency CHECK(length(idempotency_key) BETWEEN 8 AND 128),
    CONSTRAINT ck_shop_payout_requests_currency CHECK(currency='VND'),
    CONSTRAINT ck_shop_payout_requests_status CHECK(status IN ('REQUESTED','APPROVED','REJECTED','PAID','CANCELLED')),
    CONSTRAINT ck_shop_payout_requests_state CHECK(
        (status='REQUESTED' AND reviewed_by IS NULL AND reviewed_at IS NULL
            AND paid_by IS NULL AND paid_at IS NULL AND payment_reference IS NULL)
        OR (status IN ('APPROVED','REJECTED','CANCELLED') AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL
            AND paid_by IS NULL AND paid_at IS NULL AND payment_reference IS NULL)
        OR (status='PAID' AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL
            AND paid_by IS NOT NULL AND paid_at IS NOT NULL AND payment_reference IS NOT NULL)),
    CONSTRAINT ck_shop_payout_requests_version CHECK(version>=0)
);
CREATE INDEX ix_shop_payout_requests_shop ON shop_payout_requests(shop_id,created_at DESC,id);
CREATE INDEX ix_shop_payout_requests_admin ON shop_payout_requests(status,created_at,id);
CREATE TRIGGER trg_shop_payout_requests_updated_at BEFORE UPDATE ON shop_payout_requests
    FOR EACH ROW EXECUTE FUNCTION fc_set_updated_at();

CREATE TABLE shop_payout_events (
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    payout_id UUID NOT NULL,
    from_status VARCHAR(24),
    to_status VARCHAR(24) NOT NULL,
    actor_user_id UUID NOT NULL,
    note VARCHAR(500),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_shop_payout_events PRIMARY KEY(id),
    CONSTRAINT fk_shop_payout_events_payout FOREIGN KEY(payout_id) REFERENCES shop_payout_requests(id) ON DELETE RESTRICT,
    CONSTRAINT fk_shop_payout_events_actor FOREIGN KEY(actor_user_id) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT ck_shop_payout_events_status CHECK(to_status IN ('REQUESTED','APPROVED','REJECTED','PAID','CANCELLED'))
);
CREATE INDEX ix_shop_payout_events_timeline ON shop_payout_events(payout_id,occurred_at,id);

INSERT INTO shop_finance_settings(shop_id) SELECT id FROM shops ON CONFLICT DO NOTHING;
INSERT INTO shop_finance_accounts(shop_id) SELECT id FROM shops ON CONFLICT DO NOTHING;

-- Backfill existing COD facts. Fee rates are snapshotted now and never recalculated later.
INSERT INTO shop_finance_settlements
  (shop_id,shop_order_id,cod_collection_id,currency,gross_sales_minor,fee_base_minor,
   platform_fee_rate_bp,platform_fee_minor,refunded_minor,fee_reversed_minor,status,settled_at)
SELECT so.shop_id,so.id,c.id,o.currency,so.total_minor,coalesce(items.fee_base,0),
       cfg.platform_fee_rate_bp,
       coalesce(items.fee_base,0)*cfg.platform_fee_rate_bp/10000,
       coalesce(refunds.refunded,0),coalesce(refunds.refunded,0)*cfg.platform_fee_rate_bp/10000,
       CASE WHEN c.status='COLLECTED' THEN 'PENDING_RECONCILIATION'
            WHEN coalesce(refunds.refunded,0)=0 THEN 'SETTLED'
            WHEN coalesce(refunds.refunded,0)>=coalesce(items.fee_base,0) THEN 'FULLY_REFUNDED'
            ELSE 'PARTIALLY_REFUNDED' END,
       CASE WHEN c.status='RECONCILED' THEN c.reconciled_at ELSE NULL END
FROM cod_collections c JOIN shop_orders so ON so.id=c.shop_order_id
JOIN orders o ON o.id=so.order_id JOIN shop_finance_settings cfg ON cfg.shop_id=so.shop_id
LEFT JOIN LATERAL (SELECT sum(line_total_minor) fee_base FROM order_items WHERE shop_order_id=so.id) items ON true
LEFT JOIN LATERAL (SELECT sum(amount_minor) refunded FROM refunds
                   WHERE shop_order_id=so.id AND status='SUCCEEDED') refunds ON true
WHERE c.status IN ('COLLECTED','RECONCILED')
ON CONFLICT(shop_order_id) DO NOTHING;

WITH refund_events AS (
  SELECT s.shop_id,s.id settlement_id,s.platform_fee_rate_bp,rf.id refund_id,
         rf.amount_minor,rf.processed_by,
         coalesce(rf.processed_at,rf.updated_at,rf.created_at) occurred_at,
         sum(rf.amount_minor) OVER(
           PARTITION BY s.id
           ORDER BY coalesce(rf.processed_at,rf.updated_at,rf.created_at),rf.id
           ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) cumulative_refunded
  FROM shop_finance_settlements s JOIN refunds rf ON rf.shop_order_id=s.shop_order_id
  WHERE rf.status='SUCCEEDED'
), events AS (
  SELECT s.shop_id,'SALE_CREDIT'::varchar entry_type,s.gross_sales_minor amount,
         'SETTLEMENT'::varchar reference_type,s.id reference_id,
         'Backfilled reconciled COD sale'::varchar description,c.reconciled_by actor,c.reconciled_at occurred_at,1 event_order
  FROM shop_finance_settlements s JOIN cod_collections c ON c.id=s.cod_collection_id
  WHERE c.status='RECONCILED'
  UNION ALL
  SELECT s.shop_id,'PLATFORM_FEE',-s.platform_fee_minor,'SETTLEMENT',s.id,
         'Backfilled platform fee',c.reconciled_by,c.reconciled_at,2
  FROM shop_finance_settlements s JOIN cod_collections c ON c.id=s.cod_collection_id
  WHERE c.status='RECONCILED'
  UNION ALL
  SELECT r.shop_id,'REFUND_DEBIT',-r.amount_minor,'REFUND',r.refund_id,
         'Backfilled buyer refund',r.processed_by,r.occurred_at,3
  FROM refund_events r
  UNION ALL
  SELECT r.shop_id,'FEE_REVERSAL',
         r.cumulative_refunded*r.platform_fee_rate_bp/10000
           -(r.cumulative_refunded-r.amount_minor)*r.platform_fee_rate_bp/10000,
         'REFUND',r.refund_id,'Backfilled refund fee reversal',r.processed_by,r.occurred_at,4
  FROM refund_events r
), balances AS (
  SELECT e.*,sum(amount) OVER(PARTITION BY shop_id ORDER BY occurred_at,event_order,reference_id) balance_after
  FROM events e
)
INSERT INTO shop_finance_entries
  (shop_id,entry_type,amount_minor,balance_after_minor,reference_type,reference_id,
   description,actor_user_id,occurred_at)
SELECT shop_id,entry_type,amount,balance_after,reference_type,reference_id,description,actor,occurred_at
FROM balances ORDER BY shop_id,occurred_at,event_order,reference_id
ON CONFLICT(entry_type,reference_type,reference_id) DO NOTHING;

UPDATE shop_finance_accounts a
SET available_balance_minor=coalesce(x.balance,0),version=version+1
FROM (SELECT shop_id,sum(amount_minor) balance FROM shop_finance_entries GROUP BY shop_id) x
WHERE a.shop_id=x.shop_id;

INSERT INTO features(code,name,description,scope,display_order)
VALUES ('PLATFORM_FINANCE','Tài chính nền tảng','Quản lý phí và payout seller','PLATFORM',90)
ON CONFLICT(code) DO NOTHING;
INSERT INTO permissions(feature_id,code,description,scope)
SELECT id,'platform.finance.manage','Approve payouts and configure shop finance','PLATFORM'
FROM features WHERE code='PLATFORM_FINANCE' ON CONFLICT(code) DO NOTHING;
INSERT INTO permissions(feature_id,code,description,scope)
SELECT id,'shop.payout.request','Request and cancel own shop payouts','SHOP'
FROM features WHERE code='SHOP_REPORTING' ON CONFLICT(code) DO NOTHING;

INSERT INTO role_permissions(role_id,permission_id,scope)
SELECT r.id,p.id,r.scope FROM roles r JOIN permissions p ON p.scope=r.scope
WHERE r.code='PLATFORM_ADMIN' AND p.code='platform.finance.manage' ON CONFLICT DO NOTHING;
INSERT INTO role_permissions(role_id,permission_id,scope)
SELECT r.id,p.id,r.scope FROM roles r JOIN permissions p ON p.scope=r.scope
WHERE r.code IN ('SHOP_OWNER','SHOP_MANAGER','SHOP_FINANCE')
  AND p.code='shop.payout.request' ON CONFLICT DO NOTHING;
