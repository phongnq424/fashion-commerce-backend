-- Seller-side order fulfillment uses the existing order, shipment and tracking tables.
-- RESTOCKED is distinct from RELEASED: committed COD stock is physically added back
-- when either the buyer or seller cancels an order before dispatch.

-- V17 already added RESTOCKED and renamed this constraint. Keep the descriptive
-- name used by the original table without attempting to drop a name that no
-- longer exists.
ALTER TABLE inventory_reservations
    RENAME CONSTRAINT ck_inventory_reservations_status
    TO ck_inventory_reservations_status_allowed;

CREATE INDEX ix_shop_orders_seller_queue
    ON shop_orders (shop_id, status, updated_at DESC, id);

CREATE INDEX ix_shipments_shop_status
    ON shipments (shop_order_id, status);
