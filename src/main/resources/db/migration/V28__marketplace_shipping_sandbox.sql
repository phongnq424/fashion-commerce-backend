-- Sandbox logistics are deliberately isolated from the payable shop ledger.
ALTER TABLE shipments DROP CONSTRAINT ck_shipments_status_allowed;
ALTER TABLE shipments ADD CONSTRAINT ck_shipments_status_allowed CHECK (status IN
    ('REQUESTED','CREATED','PICKED_UP','IN_TRANSIT','OUT_FOR_DELIVERY','DELIVERED',
     'DELIVERY_FAILED','RETURNING','RETURNED'));
ALTER TABLE shipments ADD COLUMN provider_mode VARCHAR(16) NOT NULL DEFAULT 'MANUAL';
ALTER TABLE shipments ADD COLUMN client_order_code VARCHAR(50);
ALTER TABLE shipments ADD COLUMN request_state VARCHAR(20) NOT NULL DEFAULT 'CONFIRMED';
ALTER TABLE shipments ADD COLUMN provider_fee_minor BIGINT;
ALTER TABLE shipments ADD COLUMN last_provider_status VARCHAR(80);
ALTER TABLE shipments ADD CONSTRAINT ck_shipments_provider_mode CHECK (provider_mode IN ('MOCK','MANUAL','GHN_STAGING'));
ALTER TABLE shipments ADD CONSTRAINT ck_shipments_request_state CHECK (request_state IN ('PENDING','CONFIRMED','UNCERTAIN','FAILED'));
CREATE UNIQUE INDEX uq_shipments_provider_client_order ON shipments(provider_mode,client_order_code)
    WHERE client_order_code IS NOT NULL;

CREATE TABLE shipping_event_inbox (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shipment_id UUID NOT NULL REFERENCES shipments(id),
    source VARCHAR(20) NOT NULL,
    external_key VARCHAR(200) NOT NULL,
    provider_status VARCHAR(80) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at TIMESTAMPTZ,
    outcome VARCHAR(20) NOT NULL DEFAULT 'RECEIVED',
    CONSTRAINT uq_shipping_event_inbox UNIQUE(source,external_key),
    CONSTRAINT ck_shipping_event_inbox_outcome CHECK (outcome IN ('RECEIVED','APPLIED','IGNORED'))
);

CREATE TABLE shipping_disputes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shipment_id UUID NOT NULL REFERENCES shipments(id),
    shop_id UUID NOT NULL REFERENCES shops(id),
    reported_by UUID NOT NULL REFERENCES users(id),
    reason VARCHAR(500) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at TIMESTAMPTZ,
    CONSTRAINT ck_shipping_disputes_status CHECK (status IN ('OPEN','RESOLVED'))
);
CREATE INDEX ix_shipping_disputes_open ON shipping_disputes(shipment_id) WHERE status='OPEN';

CREATE TABLE seller_settlement_simulations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shop_order_id UUID NOT NULL UNIQUE REFERENCES shop_orders(id),
    cod_collection_id UUID NOT NULL UNIQUE REFERENCES cod_collections(id),
    amount_minor BIGINT NOT NULL CHECK (amount_minor >= 0),
    eligible_at TIMESTAMPTZ NOT NULL,
    buyer_confirmed_at TIMESTAMPTZ,
    status VARCHAR(20) NOT NULL DEFAULT 'HELD',
    released_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_seller_settlement_simulations_status CHECK (status IN ('HELD','RELEASED_SIMULATED'))
);

INSERT INTO permissions(feature_id,code,description,scope)
SELECT id,'shop.shipping.request','Request a sandbox shipment','SHOP' FROM features WHERE code='SHOP_ORDERS'
ON CONFLICT(code) DO NOTHING;
INSERT INTO permissions(feature_id,code,description,scope)
SELECT id,'shop.shipping.dispute','Report a shipping discrepancy','SHOP' FROM features WHERE code='SHOP_ORDERS'
ON CONFLICT(code) DO NOTHING;
INSERT INTO permissions(feature_id,code,description,scope)
SELECT id,'shop.cod.read','Read shop COD collections','SHOP' FROM features WHERE code='SHOP_ORDERS'
ON CONFLICT(code) DO NOTHING;
INSERT INTO permissions(feature_id,code,description,scope)
SELECT id,'platform.shipping.operate','Operate sandbox shipping events','PLATFORM'
FROM features WHERE code='PLATFORM_SUPPORT' ON CONFLICT(code) DO NOTHING;
INSERT INTO permissions(feature_id,code,description,scope)
SELECT id,'platform.cod.collect','Record COD evidence','PLATFORM'
FROM features WHERE code='PLATFORM_SUPPORT' ON CONFLICT(code) DO NOTHING;
INSERT INTO permissions(feature_id,code,description,scope)
SELECT id,'platform.cod.reconcile','Reconcile sandbox COD','PLATFORM'
FROM features WHERE code='PLATFORM_FINANCE' ON CONFLICT(code) DO NOTHING;

INSERT INTO roles(code,name,scope) VALUES
 ('PLATFORM_OPERATIONS','Shipping operations','PLATFORM'),
 ('PLATFORM_FINANCE_OPERATOR','COD finance','PLATFORM')
ON CONFLICT(code) DO NOTHING;
INSERT INTO role_permissions(role_id,permission_id,scope)
SELECT r.id,p.id,r.scope FROM roles r JOIN permissions p ON p.scope=r.scope
WHERE (r.code IN ('SHOP_OWNER','SHOP_MANAGER','SHOP_ORDERS') AND p.code IN ('shop.shipping.request','shop.shipping.dispute'))
   OR (r.code IN ('SHOP_OWNER','SHOP_MANAGER','SHOP_ORDERS','SHOP_FINANCE') AND p.code='shop.cod.read')
   OR (r.code='PLATFORM_OPERATIONS' AND p.code IN ('platform.shipping.operate','platform.cod.collect'))
   OR (r.code='PLATFORM_FINANCE_OPERATOR' AND p.code='platform.cod.reconcile')
ON CONFLICT DO NOTHING;

DELETE FROM role_permissions rp USING permissions p
WHERE rp.permission_id=p.id AND p.code IN ('shop.shipping.update','shop.cod.manage');
