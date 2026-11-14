-- Seller-side order fulfillment uses the existing order, shipment and tracking tables.
-- RESTOCKED is distinct from RELEASED: committed COD stock is physically added back
-- when either the buyer or seller cancels an order before dispatch.

ALTER TABLE inventory_reservations
    DROP CONSTRAINT ck_inventory_reservations_status_allowed;

ALTER TABLE inventory_reservations
    ADD CONSTRAINT ck_inventory_reservations_status_allowed
    CHECK (status IN ('RESERVED', 'COMMITTED', 'RELEASED', 'EXPIRED', 'RESTOCKED'));

CREATE INDEX ix_shop_orders_seller_queue
    ON shop_orders (shop_id, status, updated_at DESC, id);

CREATE INDEX ix_shipments_shop_status
    ON shipments (shop_order_id, status);
