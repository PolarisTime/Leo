-- V223: 项目级期初往来（系统启用前欠款 / 预收）与收款单核销期初欠款支持
-- 1. 新增 fm_project_opening_balance 表：按项目登记系统启用前的历史欠款（RECEIVABLE）或预收（ADVANCE），
--    一项目允许多笔登记（按历史年份/对账函/旧单据拆分），支持草稿↔已确认锁定，并在已审核收款单核销时
--    同步已核销金额与剩余欠款金额。
-- 2. 扩展 fm_receipt_allocation 表：放开 source_customer_statement_id 的 NOT NULL 约束，
--    新增 source_opening_balance_id 列，并通过 XOR CHECK 约束保证每条分配行指向且仅指向
--    客户对账单或项目期初欠款之一。

CREATE TABLE IF NOT EXISTS public.fm_project_opening_balance (
    id BIGINT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    balance_no VARCHAR(64) NOT NULL,
    project_id BIGINT NOT NULL,
    project_name VARCHAR(200) NOT NULL,
    customer_id BIGINT NOT NULL,
    customer_code VARCHAR(64),
    customer_name VARCHAR(128) NOT NULL,
    settlement_company_id BIGINT NOT NULL,
    settlement_company_name VARCHAR(128) NOT NULL,
    balance_type VARCHAR(16) NOT NULL,
    cutoff_date DATE NOT NULL,
    opening_amount NUMERIC(14, 2) NOT NULL,
    settled_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    remaining_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    confirmed_at TIMESTAMP WITHOUT TIME ZONE,
    confirmed_by BIGINT,
    confirmed_by_name VARCHAR(64),
    legacy_doc_no VARCHAR(64),
    remark VARCHAR(255),
    created_by BIGINT NOT NULL DEFAULT 0,
    created_name VARCHAR(64) NOT NULL DEFAULT 'system',
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by BIGINT,
    updated_name VARCHAR(64),
    updated_at TIMESTAMP WITHOUT TIME ZONE,
    deleted_flag BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT fm_project_opening_balance_pkey PRIMARY KEY (id),
    CONSTRAINT ck_fm_project_opening_balance_type CHECK (balance_type IN ('RECEIVABLE', 'ADVANCE')),
    CONSTRAINT ck_fm_project_opening_balance_status CHECK (status IN ('DRAFT', 'CONFIRMED')),
    CONSTRAINT ck_fm_project_opening_balance_amount CHECK (opening_amount > 0),
    CONSTRAINT ck_fm_project_opening_balance_settled CHECK (settled_amount >= 0),
    CONSTRAINT ck_fm_project_opening_balance_remaining CHECK (remaining_amount >= 0),
    CONSTRAINT fk_fm_project_opening_balance_customer
        FOREIGN KEY (customer_id) REFERENCES public.md_customer (id) ON DELETE RESTRICT,
    CONSTRAINT fk_fm_project_opening_balance_project_customer
        FOREIGN KEY (project_id, customer_id) REFERENCES public.md_project (id, customer_id) ON DELETE RESTRICT,
    CONSTRAINT fk_fm_project_opening_balance_settlement_company
        FOREIGN KEY (settlement_company_id) REFERENCES public.sys_company_setting (id) ON DELETE RESTRICT
);

COMMENT ON TABLE public.fm_project_opening_balance IS '项目期初往来台账（系统启用前项目欠款/预收）';
COMMENT ON COLUMN public.fm_project_opening_balance.balance_type IS '期初方向：RECEIVABLE=期初欠款（客户欠我方），ADVANCE=期初预收（我方欠客户）';
COMMENT ON COLUMN public.fm_project_opening_balance.cutoff_date IS '期初截止日期（系统启用前余额截止日）';
COMMENT ON COLUMN public.fm_project_opening_balance.opening_amount IS '期初金额（正数，2位小数，元）';
COMMENT ON COLUMN public.fm_project_opening_balance.settled_amount IS '系统内已审核收款单累计核销金额（仅 RECEIVABLE 方向有效）';
COMMENT ON COLUMN public.fm_project_opening_balance.remaining_amount IS '剩余待核销欠款（RECEIVABLE 为 opening_amount - settled_amount；ADVANCE 恒为 0）';
COMMENT ON COLUMN public.fm_project_opening_balance.legacy_doc_no IS '历史对账函号或旧系统单据号';

CREATE UNIQUE INDEX IF NOT EXISTS uk_fm_project_opening_balance_no_active
    ON public.fm_project_opening_balance (balance_no)
    WHERE deleted_flag = FALSE;

CREATE INDEX IF NOT EXISTS idx_fm_project_opening_balance_project_status
    ON public.fm_project_opening_balance (project_id, status)
    WHERE deleted_flag = FALSE;

CREATE INDEX IF NOT EXISTS idx_fm_project_opening_balance_company_status_cutoff
    ON public.fm_project_opening_balance (settlement_company_id, status, cutoff_date)
    WHERE deleted_flag = FALSE;

CREATE INDEX IF NOT EXISTS idx_fm_project_opening_balance_customer
    ON public.fm_project_opening_balance (customer_id)
    WHERE deleted_flag = FALSE;

-- 扩展收款核销明细表：支持核销客户对账单或项目期初欠款（二选一互斥）
ALTER TABLE public.fm_receipt_allocation
    ALTER COLUMN source_customer_statement_id DROP NOT NULL;

ALTER TABLE public.fm_receipt_allocation
    ADD COLUMN IF NOT EXISTS source_opening_balance_id BIGINT;

COMMENT ON COLUMN public.fm_receipt_allocation.source_opening_balance_id IS '核销来源：项目期初欠款记录 ID（与 source_customer_statement_id 二选一互斥）';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'fk_fm_receipt_allocation_opening_balance'
    ) THEN
        ALTER TABLE public.fm_receipt_allocation
            ADD CONSTRAINT fk_fm_receipt_allocation_opening_balance
            FOREIGN KEY (source_opening_balance_id)
            REFERENCES public.fm_project_opening_balance (id)
            ON DELETE RESTRICT;
    END IF;
END $$;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'ck_fm_receipt_allocation_single_source'
    ) THEN
        ALTER TABLE public.fm_receipt_allocation
            ADD CONSTRAINT ck_fm_receipt_allocation_single_source
            CHECK ((source_customer_statement_id IS NOT NULL) <> (source_opening_balance_id IS NOT NULL));
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_fm_receipt_allocation_opening_balance
    ON public.fm_receipt_allocation (source_opening_balance_id)
    WHERE source_opening_balance_id IS NOT NULL;
