-- V224: V219 将 37 张表的 status 从中文 label 迁移为稳定英文 code 后，
-- V96 为财务概览建立的 5 个 partial index 仍带中文 WHERE 谓词（'已审核' / '完成入库'），
-- 导致 PostgreSQL 查询规划器完全无法命中这些索引（财务概览查询退化为顺序扫描）。
-- 本迁移幂等删除旧索引，并以 V219 后的英文状态码重建对应 partial index。

DROP INDEX IF EXISTS public.idx_so_sales_outbound_finance_overview_v96;
CREATE INDEX IF NOT EXISTS idx_so_sales_outbound_finance_overview_v224
    ON public.so_sales_outbound (settlement_company_id, outbound_date, customer_id)
    WHERE deleted_flag = FALSE AND status = 'AUDITED';

DROP INDEX IF EXISTS public.idx_po_purchase_inbound_finance_overview_v96;
CREATE INDEX IF NOT EXISTS idx_po_purchase_inbound_finance_overview_v224
    ON public.po_purchase_inbound (settlement_company_id, inbound_date, supplier_id)
    WHERE deleted_flag = FALSE AND status IN ('AUDITED', 'INBOUND_COMPLETED');

DROP INDEX IF EXISTS public.idx_lg_freight_bill_finance_overview_v96;
CREATE INDEX IF NOT EXISTS idx_lg_freight_bill_finance_overview_v224
    ON public.lg_freight_bill (settlement_company_id, bill_time, carrier_id)
    WHERE deleted_flag = FALSE AND status = 'AUDITED';

DROP INDEX IF EXISTS public.idx_fm_receipt_finance_overview_v96;
CREATE INDEX IF NOT EXISTS idx_fm_receipt_finance_overview_v224
    ON public.fm_receipt (settlement_company_id, receipt_date, counterparty_type, counterparty_id)
    WHERE deleted_flag = FALSE AND status = 'AUDITED';

DROP INDEX IF EXISTS public.idx_fm_payment_finance_overview_v96;
CREATE INDEX IF NOT EXISTS idx_fm_payment_finance_overview_v224
    ON public.fm_payment (settlement_company_id, payment_date, counterparty_type, counterparty_id)
    WHERE deleted_flag = FALSE AND status = 'AUDITED';
