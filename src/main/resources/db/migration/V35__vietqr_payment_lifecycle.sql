-- New payment method. Existing COD data and all previous migration checksums stay intact.
ALTER TABLE orders DROP CONSTRAINT ck_orders_payment_method;
ALTER TABLE orders ADD CONSTRAINT ck_orders_payment_method CHECK (payment_method IN ('COD','MOMO','ZALOPAY','VNPAY','VIETQR'));
ALTER TABLE payment_intents DROP CONSTRAINT ck_payment_intents_method;
ALTER TABLE payment_intents ADD CONSTRAINT ck_payment_intents_method CHECK (method IN ('COD','MOMO','ZALOPAY','VNPAY','VIETQR'));

CREATE TABLE vietqr_payment_requests (
    payment_intent_id UUID PRIMARY KEY REFERENCES payment_intents(id),
    provider_order_code VARCHAR(13) NOT NULL UNIQUE,
    bank_code VARCHAR(30) NOT NULL,
    bank_account VARCHAR(40) NOT NULL,
    account_name VARCHAR(180) NOT NULL,
    environment VARCHAR(16) NOT NULL CHECK (environment IN ('SANDBOX','PRODUCTION')),
    transfer_content VARCHAR(120) NOT NULL,
    qr_payload TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_payment_intents_vietqr_expiry ON payment_intents(expires_at)
    WHERE method='VIETQR' AND status='PENDING';

-- Authenticated incoming money that cannot safely fulfil an order remains visible
-- to finance. It must never reactivate a cancelled/expired order or be discarded.
CREATE TABLE vietqr_payment_cases (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id UUID REFERENCES payment_webhook_events(id),
    payment_intent_id UUID REFERENCES payment_intents(id),
    shop_order_id UUID REFERENCES shop_orders(id),
    case_key VARCHAR(200) NOT NULL UNIQUE,
    reason VARCHAR(50) NOT NULL,
    amount_minor BIGINT NOT NULL CHECK (amount_minor>0),
    bank_account VARCHAR(40),
    transfer_reference VARCHAR(160),
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','RESOLVED')),
    resolution_note VARCHAR(2000),
    resolved_by UUID REFERENCES users(id),
    resolved_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_vietqr_payment_cases_open ON vietqr_payment_cases(status,created_at);

-- Prepaid orders share settlement eligibility with COD, without fabricating a COD collection.
ALTER TABLE seller_settlement_releases ALTER COLUMN cod_collection_id DROP NOT NULL;
ALTER TABLE seller_settlement_releases ADD COLUMN payment_intent_id UUID REFERENCES payment_intents(id);
UPDATE seller_settlement_releases r SET payment_intent_id=c.payment_intent_id
    FROM cod_collections c WHERE c.id=r.cod_collection_id;
ALTER TABLE seller_settlement_releases ADD CONSTRAINT ck_release_payment_source
    CHECK (cod_collection_id IS NOT NULL OR payment_intent_id IS NOT NULL);
