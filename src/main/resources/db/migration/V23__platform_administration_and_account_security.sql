-- Production administration and account security lifecycle.
-- Users, roles and sessions are retained for referential integrity and auditability.

ALTER TABLE users
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN status_reason VARCHAR(500),
    ADD COLUMN status_changed_by UUID,
    ADD COLUMN status_changed_at TIMESTAMPTZ,
    ADD CONSTRAINT fk_users_status_changed_by
        FOREIGN KEY (status_changed_by) REFERENCES users (id) ON DELETE RESTRICT,
    ADD CONSTRAINT ck_users_version CHECK (version >= 0);

-- Preserve deployability when legacy rows were suspended before reasons were recorded.
UPDATE users
SET status_reason = 'Migrated legacy account status', status_changed_at = updated_at
WHERE status IN ('SUSPENDED', 'DEACTIVATED');

ALTER TABLE users
    ADD CONSTRAINT ck_users_status_metadata CHECK (
        (status = 'ACTIVE' AND status_reason IS NULL)
        OR (status IN ('SUSPENDED', 'DEACTIVATED') AND status_reason IS NOT NULL AND status_changed_at IS NOT NULL)
    );

ALTER TABLE roles
    ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT true,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_roles_version CHECK (version >= 0);

ALTER TABLE user_sessions
    ADD COLUMN revoked_by UUID,
    ADD COLUMN revoked_reason VARCHAR(255),
    ADD CONSTRAINT fk_user_sessions_revoked_by
        FOREIGN KEY (revoked_by) REFERENCES users (id) ON DELETE RESTRICT,
    ADD CONSTRAINT ck_user_sessions_revocation CHECK (
        (revoked_at IS NULL AND revoked_by IS NULL AND revoked_reason IS NULL)
        OR revoked_at IS NOT NULL
    );

CREATE INDEX ix_users_admin_search
    ON users (status, created_at DESC, id);
CREATE INDEX ix_roles_platform_active
    ON roles (scope, is_active, code);
CREATE INDEX ix_user_sessions_active
    ON user_sessions (user_id, created_at DESC)
    WHERE revoked_at IS NULL;
CREATE INDEX ix_product_reviews_admin
    ON product_reviews (status, created_at DESC, id);
CREATE INDEX ix_moderation_actions_review
    ON moderation_actions (target_review_id, created_at DESC)
    WHERE target_review_id IS NOT NULL;
CREATE INDEX ix_orders_admin_lookup
    ON orders (placed_at DESC, id);

INSERT INTO permissions (feature_id, code, description, scope)
SELECT id, 'account.password.change_own', 'Change own password', 'PLATFORM'
FROM features WHERE code = 'ACCOUNT' ON CONFLICT (code) DO NOTHING;
INSERT INTO permissions (feature_id, code, description, scope)
SELECT id, 'account.sessions.manage_own', 'Read and revoke own login sessions', 'PLATFORM'
FROM features WHERE code = 'ACCOUNT' ON CONFLICT (code) DO NOTHING;
INSERT INTO permissions (feature_id, code, description, scope)
SELECT id, 'platform.users.read', 'Read platform users', 'PLATFORM'
FROM features WHERE code = 'PLATFORM_USERS' ON CONFLICT (code) DO NOTHING;
INSERT INTO permissions (feature_id, code, description, scope)
SELECT id, 'platform.users.manage', 'Suspend and restore platform users', 'PLATFORM'
FROM features WHERE code = 'PLATFORM_USERS' ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id, scope)
SELECT r.id, p.id, 'PLATFORM'
FROM roles r JOIN permissions p ON p.scope = r.scope
WHERE r.code = 'CUSTOMER'
  AND p.code IN ('account.password.change_own', 'account.sessions.manage_own')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id, scope)
SELECT r.id, p.id, 'PLATFORM'
FROM roles r JOIN permissions p ON p.scope = r.scope
WHERE r.code = 'PLATFORM_SUPPORT' AND p.code = 'platform.users.read'
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id, scope)
SELECT r.id, p.id, 'PLATFORM'
FROM roles r JOIN permissions p ON p.scope = r.scope
WHERE r.code = 'PLATFORM_ADMIN'
  AND p.code IN ('account.password.change_own', 'account.sessions.manage_own',
                 'platform.users.read', 'platform.users.manage')
ON CONFLICT DO NOTHING;
