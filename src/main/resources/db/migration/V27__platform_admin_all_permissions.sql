-- Keep the system administrator role complete, including permissions added
-- after the original role seed.
INSERT INTO role_permissions (role_id, permission_id, scope)
SELECT r.id, p.id, 'PLATFORM'
FROM roles r
JOIN permissions p ON p.scope = 'PLATFORM'
WHERE r.code = 'PLATFORM_ADMIN' AND r.scope = 'PLATFORM'
ON CONFLICT (role_id, permission_id) DO NOTHING;

CREATE OR REPLACE FUNCTION fc_grant_platform_admin_permission()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO role_permissions (role_id, permission_id, scope)
    SELECT r.id, NEW.id, 'PLATFORM'
    FROM roles r
    WHERE r.code = 'PLATFORM_ADMIN' AND r.scope = 'PLATFORM'
    ON CONFLICT (role_id, permission_id) DO NOTHING;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_permissions_grant_platform_admin ON permissions;
CREATE TRIGGER trg_permissions_grant_platform_admin
AFTER INSERT ON permissions
FOR EACH ROW WHEN (NEW.scope = 'PLATFORM')
EXECUTE FUNCTION fc_grant_platform_admin_permission();
