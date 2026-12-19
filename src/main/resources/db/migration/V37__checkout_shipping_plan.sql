-- Keep the checkout quote immutable even if the seller later edits SKU packaging or shop settings.
-- Existing orders deliberately have no plan: their agreed totals and settlements are left intact.
ALTER TABLE shop_orders ADD COLUMN shipping_plan JSONB;
ALTER TABLE shop_orders ADD CONSTRAINT ck_shop_orders_shipping_plan CHECK (
    shipping_plan IS NULL OR jsonb_typeof(shipping_plan) = 'object'
);

ALTER TABLE shop_finance_settlements
    ADD COLUMN carrier_fee_minor BIGINT NOT NULL DEFAULT 0 CHECK (carrier_fee_minor >= 0);
ALTER TABLE shop_finance_entries DROP CONSTRAINT ck_shop_finance_entries_type;
ALTER TABLE shop_finance_entries ADD CONSTRAINT ck_shop_finance_entries_type CHECK (entry_type IN (
    'SALE_CREDIT','PLATFORM_FEE','SHIPPING_FEE','REFUND_DEBIT','FEE_REVERSAL',
    'PAYOUT_RESERVED','PAYOUT_RELEASED','PAYOUT_PAID'
));
