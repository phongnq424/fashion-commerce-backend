-- Auditable return workflow, return shipment metadata and manual COD refunds.

ALTER TABLE return_requests ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE return_requests ADD COLUMN dispatched_at TIMESTAMPTZ;
ALTER TABLE return_requests ADD COLUMN received_at TIMESTAMPTZ;
ALTER TABLE return_requests ADD COLUMN received_by UUID;
ALTER TABLE return_requests ADD COLUMN cancelled_at TIMESTAMPTZ;
ALTER TABLE return_requests ADD CONSTRAINT fk_return_requests_received_by
    FOREIGN KEY (received_by) REFERENCES users (id) ON DELETE RESTRICT;
ALTER TABLE return_requests ADD CONSTRAINT ck_return_requests_version CHECK (version >= 0);

CREATE TABLE return_shipments (
    return_request_id UUID NOT NULL,
    carrier_code VARCHAR(60) NOT NULL,
    tracking_number VARCHAR(120) NOT NULL,
    shipped_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_return_shipments PRIMARY KEY (return_request_id),
    CONSTRAINT fk_return_shipments_request FOREIGN KEY (return_request_id)
        REFERENCES return_requests (id) ON DELETE RESTRICT,
    CONSTRAINT uq_return_shipments_tracking UNIQUE (carrier_code, tracking_number)
);
CREATE TRIGGER trg_return_shipments_updated_at
    BEFORE UPDATE ON return_shipments FOR EACH ROW EXECUTE FUNCTION fc_set_updated_at();

CREATE TABLE return_request_events (
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    return_request_id UUID NOT NULL,
    from_status VARCHAR(32),
    to_status VARCHAR(32) NOT NULL,
    actor_user_id UUID,
    note VARCHAR(500),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_return_request_events PRIMARY KEY (id),
    CONSTRAINT fk_return_request_events_request FOREIGN KEY (return_request_id)
        REFERENCES return_requests (id) ON DELETE RESTRICT,
    CONSTRAINT fk_return_request_events_actor FOREIGN KEY (actor_user_id)
        REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_return_request_events_status CHECK (to_status IN (
        'REQUESTED','APPROVED','REJECTED','RETURNING','RECEIVED','REFUNDED','CANCELLED'))
);
CREATE INDEX ix_return_request_events_timeline
    ON return_request_events (return_request_id, occurred_at, created_at, id);

CREATE TABLE refund_events (
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    refund_id UUID NOT NULL,
    from_status VARCHAR(32),
    to_status VARCHAR(32) NOT NULL,
    actor_user_id UUID,
    reference VARCHAR(160),
    note VARCHAR(500),
    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_refund_events PRIMARY KEY (id),
    CONSTRAINT fk_refund_events_refund FOREIGN KEY (refund_id) REFERENCES refunds (id) ON DELETE RESTRICT,
    CONSTRAINT fk_refund_events_actor FOREIGN KEY (actor_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_refund_events_status CHECK (to_status IN (
        'REQUESTED','APPROVED','PROCESSING','SUCCEEDED','FAILED','REJECTED'))
);
CREATE INDEX ix_refund_events_timeline ON refund_events (refund_id, occurred_at, created_at, id);

CREATE UNIQUE INDEX uq_refunds_return_request
    ON refunds (return_request_id) WHERE return_request_id IS NOT NULL;

INSERT INTO return_request_events (id,return_request_id,from_status,to_status,note,occurred_at)
SELECT gen_random_uuid(),id,NULL,status,'Backfilled by V21',created_at FROM return_requests;

INSERT INTO permissions (feature_id,code,description,scope)
SELECT id,'shop.refunds.manage','shop.refunds.manage','SHOP'
FROM features WHERE code='SHOP_SUPPORT' ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id,permission_id,scope)
SELECT r.id,p.id,r.scope FROM roles r
JOIN permissions p ON p.code='shop.refunds.manage' AND p.scope=r.scope
WHERE r.code IN ('SHOP_OWNER','SHOP_MANAGER','SHOP_FINANCE') AND r.scope='SHOP'
ON CONFLICT DO NOTHING;
