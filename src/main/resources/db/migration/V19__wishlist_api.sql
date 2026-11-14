-- Buyer wishlist capability and list-query support.

INSERT INTO permissions (feature_id, code, description, scope)
SELECT id, 'wishlist.manage_own', 'wishlist.manage_own', 'PLATFORM'
FROM features WHERE code = 'BUYER_COMMERCE'
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id, scope)
SELECT r.id, p.id, r.scope
FROM roles r
JOIN permissions p ON p.code = 'wishlist.manage_own' AND p.scope = r.scope
WHERE r.code = 'CUSTOMER' AND r.scope = 'PLATFORM'
ON CONFLICT DO NOTHING;

CREATE INDEX ix_wishlist_items_list
    ON wishlist_items (wishlist_id, created_at DESC, product_id DESC);
