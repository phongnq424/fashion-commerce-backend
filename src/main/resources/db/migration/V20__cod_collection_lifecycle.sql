-- Per-shop COD collection lifecycle. One checkout can contain multiple shops, so
-- collection and reconciliation cannot safely live only on the parent payment intent.

CREATE TABLE cod_collections (
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    payment_intent_id UUID NOT NULL,
    order_id UUID NOT NULL,
    shop_order_id UUID NOT NULL,
    shop_id UUID NOT NULL,
    expected_amount_minor BIGINT NOT NULL,
    collected_amount_minor BIGINT,
    status VARCHAR(32) NOT NULL DEFAULT 'AWAITING_COLLECTION',
    collection_reference VARCHAR(160),
    failure_reason VARCHAR(500),
    collected_at TIMESTAMPTZ,
    collected_by UUID,
    reconciled_at TIMESTAMPTZ,
    reconciled_by UUID,
    reconciliation_reference VARCHAR(160),
    reconciliation_note VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_cod_collections PRIMARY KEY (id),
    CONSTRAINT uq_cod_collections_shop_order UNIQUE (shop_order_id),
    CONSTRAINT uq_cod_collections_id_shop UNIQUE (id, shop_id),
    CONSTRAINT fk_cod_collections_payment_order FOREIGN KEY (payment_intent_id, order_id)
        REFERENCES payment_intents (id, order_id) ON DELETE RESTRICT,
    CONSTRAINT fk_cod_collections_shop_order FOREIGN KEY (shop_order_id, order_id, shop_id)
        REFERENCES shop_orders (id, order_id, shop_id) ON DELETE RESTRICT,
    CONSTRAINT fk_cod_collections_collected_by FOREIGN KEY (collected_by)
        REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_cod_collections_reconciled_by FOREIGN KEY (reconciled_by)
        REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_cod_collections_status CHECK (status IN (
        'AWAITING_COLLECTION','COLLECTION_FAILED','COLLECTED','RECONCILED','CANCELLED')),
    CONSTRAINT ck_cod_collections_expected_amount CHECK (expected_amount_minor >= 0),
    CONSTRAINT ck_cod_collections_collected_amount CHECK (
        collected_amount_minor IS NULL OR collected_amount_minor >= 0),
    CONSTRAINT ck_cod_collections_version CHECK (version >= 0),
    CONSTRAINT ck_cod_collections_state CHECK (
        (status IN ('AWAITING_COLLECTION','COLLECTION_FAILED','CANCELLED')
            AND reconciled_at IS NULL AND reconciled_by IS NULL AND reconciliation_reference IS NULL)
        OR
        (status = 'COLLECTED' AND collected_amount_minor IS NOT NULL
            AND collected_at IS NOT NULL
            AND reconciled_at IS NULL AND reconciled_by IS NULL AND reconciliation_reference IS NULL)
        OR
        (status = 'RECONCILED' AND collected_amount_minor IS NOT NULL
            AND collected_at IS NOT NULL
            AND reconciled_at IS NOT NULL AND reconciled_by IS NOT NULL
            AND reconciliation_reference IS NOT NULL))
);

CREATE INDEX ix_cod_collections_shop_queue
    ON cod_collections (shop_id, status, updated_at DESC, id);
CREATE INDEX ix_cod_collections_payment
    ON cod_collections (payment_intent_id, status);
CREATE UNIQUE INDEX uq_cod_collections_collection_reference
    ON cod_collections (shop_id, collection_reference) WHERE collection_reference IS NOT NULL;

CREATE TRIGGER trg_cod_collections_updated_at
    BEFORE UPDATE ON cod_collections FOR EACH ROW EXECUTE FUNCTION fc_set_updated_at();

CREATE TABLE cod_collection_events (
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    cod_collection_id UUID NOT NULL,
    from_status VARCHAR(32),
    to_status VARCHAR(32) NOT NULL,
    actor_user_id UUID,
    amount_minor BIGINT,
    reference VARCHAR(160),
    reason VARCHAR(500),
    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_cod_collection_events PRIMARY KEY (id),
    CONSTRAINT fk_cod_collection_events_collection FOREIGN KEY (cod_collection_id)
        REFERENCES cod_collections (id) ON DELETE RESTRICT,
    CONSTRAINT fk_cod_collection_events_actor FOREIGN KEY (actor_user_id)
        REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_cod_collection_events_amount CHECK (amount_minor IS NULL OR amount_minor >= 0),
    CONSTRAINT ck_cod_collection_events_status CHECK (to_status IN (
        'AWAITING_COLLECTION','COLLECTION_FAILED','COLLECTED','RECONCILED','CANCELLED'))
);

CREATE INDEX ix_cod_collection_events_timeline
    ON cod_collection_events (cod_collection_id, occurred_at, created_at, id);

-- Backfill COD orders created before this migration.
INSERT INTO cod_collections (
    id,payment_intent_id,order_id,shop_order_id,shop_id,expected_amount_minor,
    collected_amount_minor,status,collected_at,created_at,updated_at)
SELECT gen_random_uuid(),pi.id,o.id,so.id,so.shop_id,so.total_minor,
       CASE WHEN pi.status='PAID' THEN so.total_minor ELSE NULL END,
       CASE
           WHEN so.status='CANCELLED' OR pi.status='CANCELLED' THEN 'CANCELLED'
           WHEN pi.status='PAID' THEN 'COLLECTED'
           WHEN pi.status='FAILED' THEN 'COLLECTION_FAILED'
           ELSE 'AWAITING_COLLECTION'
       END,
       CASE WHEN pi.status='PAID' THEN coalesce(pi.paid_at,now()) ELSE NULL END,
       greatest(so.created_at,pi.created_at),now()
FROM orders o
JOIN shop_orders so ON so.order_id=o.id
JOIN LATERAL (
    SELECT value.* FROM payment_intents value
    WHERE value.order_id=o.id AND value.method='COD'
    ORDER BY value.created_at DESC LIMIT 1
) pi ON true
ON CONFLICT (shop_order_id) DO NOTHING;

INSERT INTO cod_collection_events (
    id,cod_collection_id,from_status,to_status,amount_minor,reason,occurred_at)
SELECT gen_random_uuid(),id,NULL,status,collected_amount_minor,'Backfilled by V20',created_at
FROM cod_collections;

INSERT INTO permissions (feature_id, code, description, scope)
SELECT id, 'shop.cod.manage', 'shop.cod.manage', 'SHOP'
FROM features WHERE code='SHOP_ORDERS'
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id, scope)
SELECT r.id,p.id,r.scope
FROM roles r
JOIN permissions p ON p.code='shop.cod.manage' AND p.scope=r.scope
WHERE r.code IN ('SHOP_OWNER','SHOP_MANAGER','SHOP_ORDERS','SHOP_FINANCE') AND r.scope='SHOP'
ON CONFLICT DO NOTHING;
