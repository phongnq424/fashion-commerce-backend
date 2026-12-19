-- COD với vận chuyển mô phỏng (MOCK, GHN_STAGING): không có hãng thật thu và chuyển tiền về sàn,
-- nên "đã thu" và "đã đối soát" đều do hệ thống ghi khi hãng mô phỏng báo giao thành công.
-- Đối soát của hệ thống không có người thực hiện -> reconciled_by được phép NULL
-- (giống collected_by khi hãng tự báo đã thu). Đối soát tay (hãng MANUAL) vẫn ghi người thực hiện.
ALTER TABLE cod_collections DROP CONSTRAINT ck_cod_collections_state;
ALTER TABLE cod_collections ADD CONSTRAINT ck_cod_collections_state CHECK (
    (status IN ('AWAITING_COLLECTION','COLLECTION_FAILED','CANCELLED')
        AND reconciled_at IS NULL AND reconciled_by IS NULL AND reconciliation_reference IS NULL)
    OR
    (status = 'COLLECTED' AND collected_amount_minor IS NOT NULL
        AND collected_at IS NOT NULL
        AND reconciled_at IS NULL AND reconciled_by IS NULL AND reconciliation_reference IS NULL)
    OR
    (status = 'RECONCILED' AND collected_amount_minor IS NOT NULL
        AND collected_at IS NOT NULL
        AND reconciled_at IS NOT NULL AND reconciliation_reference IS NOT NULL)
);

-- Đơn mô phỏng đã giao trước bản này còn kẹt ở COLLECTED (chờ admin đối soát tay) -> hệ thống đối soát luôn,
-- để đơn đủ điều kiện giải ngân cho shop như các đơn mới.
WITH simulated AS (
    SELECT c.id
    FROM cod_collections c
    WHERE c.status = 'COLLECTED'
      AND EXISTS (SELECT 1 FROM shipments sh
                  WHERE sh.shop_order_id = c.shop_order_id
                    AND sh.status = 'DELIVERED'
                    AND sh.provider_mode IN ('MOCK','GHN_STAGING'))
), reconciled AS (
    UPDATE cod_collections c
    SET status = 'RECONCILED',
        reconciled_at = c.collected_at,
        reconciled_by = NULL,
        reconciliation_reference = left('SIMULATED-REMITTANCE:' || coalesce(c.collection_reference, c.id::text), 160),
        reconciliation_note = 'Simulated carrier remittance',
        version = c.version + 1
    FROM simulated s
    WHERE c.id = s.id
    RETURNING c.id, c.collected_amount_minor, c.reconciliation_reference, c.reconciled_at
)
INSERT INTO cod_collection_events
    (id, cod_collection_id, from_status, to_status, actor_user_id, amount_minor, reference, reason, occurred_at)
SELECT gen_random_uuid(), id, 'COLLECTED', 'RECONCILED', NULL, collected_amount_minor,
       reconciliation_reference, 'Simulated carrier remittance', reconciled_at
FROM reconciled;
