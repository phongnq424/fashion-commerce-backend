-- V35 is already applied (checksum 209406889). Keep it immutable; extend its schema here.
-- SePay order codes are FC + 20 hex characters, longer than the original adapter's 13-character code.
ALTER TABLE vietqr_payment_requests ALTER COLUMN provider_order_code TYPE VARCHAR(32);

-- Keep the legacy qr_payload column and existing rows intact; SePay renders QR from the bank snapshot.
ALTER TABLE payment_webhook_events ADD COLUMN payload_hash VARCHAR(64);
ALTER TABLE vietqr_payment_cases ADD COLUMN return_request_id UUID REFERENCES return_requests(id);
CREATE INDEX ix_vietqr_payment_cases_payment ON vietqr_payment_cases(payment_intent_id,created_at DESC)
    WHERE status='OPEN';

-- Reconcile prepaid payments without granting unrelated account/payout configuration permissions.
INSERT INTO permissions(feature_id,code,description,scope)
    SELECT id,'platform.payment.reconcile','Review prepaid bank payments and record completed buyer refunds','PLATFORM'
    FROM features WHERE code='PLATFORM_FINANCE' ON CONFLICT(code) DO NOTHING;
INSERT INTO role_permissions(role_id,permission_id,scope)
    SELECT r.id,p.id,r.scope FROM roles r JOIN permissions p ON p.scope=r.scope
    WHERE r.code IN ('PLATFORM_ADMIN','PLATFORM_FINANCE_OPERATOR') AND p.code='platform.payment.reconcile'
    ON CONFLICT DO NOTHING;
