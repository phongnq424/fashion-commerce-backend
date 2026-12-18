-- This demo only ships through sandbox carriers. Treating every sandbox release as a simulation meant no shop
-- could ever receive a balance or a payout, so releases now credit the seller ledger. Releases recorded as
-- SANDBOX_SIMULATED are credited by the settlement job and flipped to LEDGER exactly once.
ALTER TABLE seller_settlement_releases DROP CONSTRAINT ck_seller_settlement_releases_mode;
ALTER TABLE seller_settlement_releases ADD CONSTRAINT ck_seller_settlement_releases_mode CHECK (
    provider_mode IN ('MOCK','GHN_STAGING','MANUAL') AND ledger_mode IN ('SANDBOX_SIMULATED','LEDGER')
) NOT VALID;
COMMENT ON TABLE seller_settlement_releases IS
    'One release per shop order. LEDGER: credited to the shop balance. SANDBOX_SIMULATED: legacy, awaiting credit.';
CREATE INDEX ix_seller_settlement_releases_simulated ON seller_settlement_releases(released_at)
    WHERE ledger_mode='SANDBOX_SIMULATED';
