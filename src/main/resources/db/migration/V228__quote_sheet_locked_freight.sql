-- V228: 报单比价表新增规格数量锁定时固化的运费快照列(mk_quote_sheet.locked_freight)。
--
-- 背景:
--   规格数量锁定(spec_quantity_locked = true)代表该批次报单的规格与数量已定稿;
--   锁定瞬间同步固化项目当前运费到 locked_freight(同时冻结 mk_quote_sheet_brand.freight),
--   避免后续项目调整运费追溯改写已锁定历史报单的差价与最优结果; 解锁时置 NULL 恢复实时运费。
--
-- 幂等: ADD COLUMN IF NOT EXISTS; Flyway 事务包裹, 失败整体回滚。

ALTER TABLE public.mk_quote_sheet
    ADD COLUMN IF NOT EXISTS locked_freight numeric(12,2);

COMMENT ON COLUMN public.mk_quote_sheet.locked_freight IS
    '规格数量锁定(spec_quantity_locked=true)时固化的项目运费快照(元/吨); 未锁定时为 NULL';
