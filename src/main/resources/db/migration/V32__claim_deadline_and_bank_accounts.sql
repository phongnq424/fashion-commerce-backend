-- 1) Hạn trả hàng chốt theo từng shop order.
--    Ghi một lần khi hãng vận chuyển xác nhận đã giao: delivered_at + return_window_days của shop LÚC ĐÓ.
--    Shop đổi số ngày trả hàng về sau chỉ áp dụng cho đơn giao sau, không mở lại đơn đã chốt / đã giải ngân.
ALTER TABLE shop_orders ADD COLUMN claim_deadline_at TIMESTAMPTZ;

UPDATE shop_orders so
SET claim_deadline_at = coalesce(sh.delivered_at, so.completed_at)
        + make_interval(days => coalesce(ss.return_window_days, 7))
FROM shop_orders base
LEFT JOIN shipments sh ON sh.shop_order_id = base.id AND sh.delivered_at IS NOT NULL
LEFT JOIN shop_settings ss ON ss.shop_id = base.shop_id
WHERE so.id = base.id
  AND so.status IN ('DELIVERED', 'COMPLETED', 'RETURNED')
  AND coalesce(sh.delivered_at, so.completed_at) IS NOT NULL;

CREATE INDEX ix_shop_orders_claim_deadline ON shop_orders (claim_deadline_at) WHERE status = 'DELIVERED';

-- 2) Tài khoản ngân hàng nhận tiền: shop (rút doanh thu) và người mua (nhận hoàn tiền đơn COD).
--    Mỗi chủ sở hữu có đúng 1 tài khoản; sửa thông tin -> quay lại PENDING, chờ tài chính nền tảng xác minh.
CREATE TABLE bank_accounts (
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    owner_type VARCHAR(8) NOT NULL,
    shop_id UUID,
    user_id UUID,
    bank_code VARCHAR(16) NOT NULL,
    account_number VARCHAR(19) NOT NULL,
    account_holder VARCHAR(100) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    review_note VARCHAR(500),
    reviewed_by UUID,
    reviewed_at TIMESTAMPTZ,
    updated_by UUID NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_bank_accounts PRIMARY KEY (id),
    CONSTRAINT fk_bank_accounts_shop FOREIGN KEY (shop_id) REFERENCES shops (id) ON DELETE RESTRICT,
    CONSTRAINT fk_bank_accounts_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_bank_accounts_reviewer FOREIGN KEY (reviewed_by) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_bank_accounts_updater FOREIGN KEY (updated_by) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_bank_accounts_owner CHECK (
        (owner_type = 'SHOP' AND shop_id IS NOT NULL AND user_id IS NULL)
        OR (owner_type = 'USER' AND user_id IS NOT NULL AND shop_id IS NULL)),
    CONSTRAINT ck_bank_accounts_bank_code CHECK (bank_code ~ '^[A-Z0-9]{2,16}$'),
    CONSTRAINT ck_bank_accounts_number CHECK (account_number ~ '^[0-9]{6,19}$'),
    CONSTRAINT ck_bank_accounts_holder CHECK (account_holder ~ '^[A-Z]+( [A-Z]+)*$' AND length(account_holder) BETWEEN 2 AND 100),
    CONSTRAINT ck_bank_accounts_status CHECK (status IN ('PENDING', 'VERIFIED', 'REJECTED')),
    CONSTRAINT ck_bank_accounts_review CHECK (
        (status = 'PENDING' AND reviewed_by IS NULL AND reviewed_at IS NULL)
        OR (status IN ('VERIFIED', 'REJECTED') AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL)),
    CONSTRAINT ck_bank_accounts_version CHECK (version >= 0)
);
CREATE UNIQUE INDEX uq_bank_accounts_shop ON bank_accounts (shop_id) WHERE owner_type = 'SHOP';
CREATE UNIQUE INDEX uq_bank_accounts_user ON bank_accounts (user_id) WHERE owner_type = 'USER';
CREATE INDEX ix_bank_accounts_status ON bank_accounts (status, updated_at);
CREATE TRIGGER trg_bank_accounts_updated_at
    BEFORE UPDATE ON bank_accounts FOR EACH ROW EXECUTE FUNCTION fc_set_updated_at();

-- 3) Ảnh chụp tài khoản nhận tiền tại thời điểm tạo lệnh, để đổi tài khoản về sau không đổi lệnh đang xử lý.
ALTER TABLE shop_payout_requests
    ADD COLUMN bank_code VARCHAR(16),
    ADD COLUMN account_number VARCHAR(19),
    ADD COLUMN account_holder VARCHAR(100);

ALTER TABLE refunds
    ADD COLUMN bank_code VARCHAR(16),
    ADD COLUMN account_number VARCHAR(19),
    ADD COLUMN account_holder VARCHAR(100);
