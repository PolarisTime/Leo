-- V225: 报单商品行新增轻量「已开货吨位」列（mk_quote_item.opened_ton）。
--
-- 背景：报单比价仍与采购订单保持彻底解耦（不回引任何采购单号/明细 ID）；
-- 业务员可在比价表内直接记录每条商品行已开出多少吨（NULL = 未开，>0 且 < ton = 部分已开，
-- >= ton = 全部已开），且受规格数量锁保护的报单仍可继续标记与更新已开吨位。
--
-- 幂等：ADD COLUMN IF NOT EXISTS + 约束存在性检查；Flyway 事务包裹，失败整体回滚。

ALTER TABLE public.mk_quote_item
    ADD COLUMN IF NOT EXISTS opened_ton numeric(18, 8);

COMMENT ON COLUMN public.mk_quote_item.opened_ton IS '报单商品行已开货吨位（NULL 表示未开；不绑定采购订单）';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM pg_constraint
         WHERE conname = 'chk_quote_item_opened_ton_non_negative'
           AND conrelid = 'public.mk_quote_item'::regclass
    ) THEN
        ALTER TABLE public.mk_quote_item
            ADD CONSTRAINT chk_quote_item_opened_ton_non_negative
            CHECK (opened_ton IS NULL OR opened_ton >= 0);
    END IF;
END $$;
