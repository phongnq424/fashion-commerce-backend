-- Keep the purchased image even when the seller later replaces product images.
ALTER TABLE order_items ADD COLUMN image_key_snapshot VARCHAR(500);

UPDATE order_items oi SET image_key_snapshot = (
    SELECT i.storage_key FROM product_images i
    WHERE i.product_id = oi.product_id AND (i.variant_id IS NULL OR i.variant_id = oi.variant_id)
    ORDER BY (i.variant_id = oi.variant_id) DESC NULLS LAST, i.is_primary DESC, i.sort_order, i.created_at
    LIMIT 1
);
