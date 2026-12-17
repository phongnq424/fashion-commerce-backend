-- Separates delivery, COD collection, order completion, COD reconciliation and seller settlement.
-- V28 is already applied in shared environments, so every correction to it lives here.

-- 1. Normalized shipment states now cover GHN cancel/exception/lost/damage/scrap outcomes.
ALTER TABLE shipments DROP CONSTRAINT ck_shipments_status_allowed;
ALTER TABLE shipments ADD CONSTRAINT ck_shipments_status_allowed CHECK (status IN
    ('REQUESTED','CREATED','PICKED_UP','IN_TRANSIT','OUT_FOR_DELIVERY','DELIVERED',
     'DELIVERY_FAILED','RETURNING','RETURNED','CANCELLED','EXCEPTION'));

-- A cancelled carrier booking may be re-requested. GHN keeps client_order_code unique per shop,
-- so each new attempt gets a new code; retries inside one attempt reuse the same code.
ALTER TABLE shipments ADD COLUMN booking_attempt INTEGER NOT NULL DEFAULT 1;
ALTER TABLE shipments ADD COLUMN last_provider_error VARCHAR(80);
ALTER TABLE shipments ADD CONSTRAINT ck_shipments_booking_attempt CHECK (booking_attempt BETWEEN 1 AND 20);
COMMENT ON COLUMN shipments.provider_mode IS
    'MOCK and GHN_STAGING are sandbox modes: they never credit the payable seller ledger.';

ALTER TABLE shipping_event_inbox ADD COLUMN occurred_at TIMESTAMPTZ;
CREATE INDEX ix_shipping_event_inbox_shipment ON shipping_event_inbox(shipment_id, received_at DESC);

-- 2. Shop discrepancy reports are resolved by platform operations, never by the shop.
ALTER TABLE shipping_disputes ADD COLUMN resolved_by UUID REFERENCES users(id);
ALTER TABLE shipping_disputes ADD COLUMN resolution_note VARCHAR(500);
ALTER TABLE shipping_disputes ADD CONSTRAINT ck_shipping_disputes_resolution CHECK (
    (status = 'OPEN' AND resolved_at IS NULL AND resolved_by IS NULL)
    OR (status = 'RESOLVED' AND resolved_at IS NOT NULL AND resolved_by IS NOT NULL));
CREATE INDEX ix_shipping_disputes_shop ON shipping_disputes(shop_id, created_at DESC);

-- 3. Order completion is separate from delivery: buyer confirmation closes the claim window early.
ALTER TABLE shop_orders ADD COLUMN buyer_received_confirmed_at TIMESTAMPTZ;

-- 4. One settlement release per shop order and per COD collection, decided only by the system.
-- The V28 simulation table was never written by application code and is replaced here.
DROP TABLE IF EXISTS seller_settlement_simulations;
CREATE TABLE seller_settlement_releases (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shop_id UUID NOT NULL REFERENCES shops(id),
    shop_order_id UUID NOT NULL REFERENCES shop_orders(id),
    cod_collection_id UUID NOT NULL REFERENCES cod_collections(id),
    provider_mode VARCHAR(16) NOT NULL,
    ledger_mode VARCHAR(24) NOT NULL,
    collected_minor BIGINT NOT NULL,
    refunded_minor BIGINT NOT NULL,
    release_reason VARCHAR(32) NOT NULL,
    released_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_seller_settlement_releases_order UNIQUE (shop_order_id),
    CONSTRAINT uq_seller_settlement_releases_cod UNIQUE (cod_collection_id),
    CONSTRAINT ck_seller_settlement_releases_amounts CHECK (
        collected_minor >= 0 AND refunded_minor >= 0 AND refunded_minor <= collected_minor),
    CONSTRAINT ck_seller_settlement_releases_mode CHECK (
        (provider_mode IN ('MOCK','GHN_STAGING') AND ledger_mode = 'SANDBOX_SIMULATED')
        OR (provider_mode = 'MANUAL' AND ledger_mode = 'LEDGER')),
    CONSTRAINT ck_seller_settlement_releases_reason CHECK (
        release_reason IN ('BUYER_CONFIRMED','CLAIM_WINDOW_EXPIRED'))
);
CREATE INDEX ix_seller_settlement_releases_shop ON seller_settlement_releases(shop_id, released_at DESC);

-- 5. RBAC. V26 merged shop staff roles into SHOP_STAFF after V28 targeted the old role codes.
INSERT INTO permissions(feature_id,code,description,scope)
SELECT feature_id,'order.confirm_received_own','Confirm receipt of own delivered order','PLATFORM'
FROM permissions WHERE code='order.read_own' ON CONFLICT(code) DO NOTHING;
INSERT INTO permissions(feature_id,code,description,scope)
SELECT id,'platform.settlement.read','Read COD reconciliation and settlement releases','PLATFORM'
FROM features WHERE code='PLATFORM_FINANCE' ON CONFLICT(code) DO NOTHING;

INSERT INTO role_permissions(role_id,permission_id,scope)
SELECT r.id,p.id,r.scope FROM roles r JOIN permissions p ON p.scope=r.scope
WHERE (r.code IN ('SHOP_OWNER','SHOP_STAFF')
        AND p.code IN ('shop.shipping.request','shop.shipping.dispute','shop.cod.read'))
   OR (r.code='CUSTOMER' AND p.code='order.confirm_received_own')
   OR (r.code='PLATFORM_OPERATIONS' AND p.code IN ('platform.shipping.operate','platform.cod.collect'))
   OR (r.code='PLATFORM_FINANCE_OPERATOR' AND p.code IN ('platform.cod.reconcile','platform.settlement.read'))
ON CONFLICT DO NOTHING;

-- Shops can no longer mark delivery, COD collection or reconciliation themselves.
DELETE FROM role_permissions rp USING permissions p, roles r
WHERE rp.permission_id=p.id AND rp.role_id=r.id AND r.scope='SHOP'
  AND p.code IN ('shop.shipping.update','shop.cod.manage');
