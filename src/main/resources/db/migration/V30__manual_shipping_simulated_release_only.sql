-- This deployment is exclusively free sandbox, including manually simulated carrier events.
ALTER TABLE seller_settlement_releases DROP CONSTRAINT ck_seller_settlement_releases_mode;
ALTER TABLE seller_settlement_releases ADD CONSTRAINT ck_seller_settlement_releases_mode CHECK (
    provider_mode IN ('MOCK','GHN_STAGING','MANUAL') AND ledger_mode='SANDBOX_SIMULATED'
) NOT VALID;
COMMENT ON TABLE seller_settlement_releases IS
    'New releases are sandbox simulations only. No configured provider credits a payable balance.';
