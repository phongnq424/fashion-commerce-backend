-- A shop has one owner and one operational staff role. Keep the permission
-- catalog so authorization remains explicit at each endpoint.
INSERT INTO roles (code, name, description, scope)
VALUES ('SHOP_STAFF', 'Nhân viên shop', 'Vận hành sản phẩm, tồn kho, đơn hàng và hỗ trợ khách', 'SHOP');

INSERT INTO role_permissions (role_id, permission_id, scope)
SELECT r.id, p.id, 'SHOP'
FROM roles r
JOIN permissions p ON p.scope = 'SHOP'
WHERE r.code = 'SHOP_STAFF'
  AND p.code IN (
      'shop.profile.read',
      'shop.product.read', 'shop.product.create', 'shop.product.update',
      'shop.product.submit_review', 'shop.product.publish', 'shop.sku.manage',
      'shop.inventory.read', 'shop.inventory.adjust',
      'shop.orders.read', 'shop.orders.process', 'shop.shipping.update',
      'shop.cod.manage', 'shop.voucher.manage',
      'shop.returns.respond', 'shop.reviews.reply'
  );

-- Preserve existing memberships and pending invitations. An owner keeps only
-- SHOP_OWNER even if older data also gave that member a staff role.
INSERT INTO shop_member_roles (member_id, role_id, scope)
SELECT DISTINCT smr.member_id, staff.id, 'SHOP'
FROM shop_member_roles smr
JOIN roles old_role ON old_role.id = smr.role_id
CROSS JOIN roles staff
WHERE staff.code = 'SHOP_STAFF'
  AND old_role.code IN ('SHOP_MANAGER', 'SHOP_CATALOG', 'SHOP_ORDERS',
                        'SHOP_SUPPORT', 'SHOP_FINANCE')
  AND NOT EXISTS (
      SELECT 1 FROM shop_member_roles owner_assignment
      JOIN roles owner_role ON owner_role.id = owner_assignment.role_id
      WHERE owner_assignment.member_id = smr.member_id
        AND owner_role.code = 'SHOP_OWNER'
  )
ON CONFLICT (member_id, role_id) DO NOTHING;

DELETE FROM shop_member_roles
WHERE role_id IN (SELECT id FROM roles WHERE code IN
    ('SHOP_MANAGER', 'SHOP_CATALOG', 'SHOP_ORDERS', 'SHOP_SUPPORT', 'SHOP_FINANCE'));
DELETE FROM role_permissions
WHERE role_id IN (SELECT id FROM roles WHERE code IN
    ('SHOP_MANAGER', 'SHOP_CATALOG', 'SHOP_ORDERS', 'SHOP_SUPPORT', 'SHOP_FINANCE'));
DELETE FROM roles WHERE code IN
    ('SHOP_MANAGER', 'SHOP_CATALOG', 'SHOP_ORDERS', 'SHOP_SUPPORT', 'SHOP_FINANCE');

CREATE UNIQUE INDEX uq_shop_member_single_role ON shop_member_roles (member_id);
ALTER TABLE roles ADD CONSTRAINT ck_shop_role_codes
    CHECK (scope <> 'SHOP' OR code IN ('SHOP_OWNER', 'SHOP_STAFF'));

ALTER TABLE shop_ownership_transfers
    RENAME COLUMN keep_previous_owner_as_manager TO keep_previous_owner_as_staff;
