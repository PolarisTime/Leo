-- V227: 供应商品牌基价加价规则唯一键纳入商品类别(category)。
--
-- 背景:
--   V198 的未删除部分唯一索引 uk_supplier_base_price_rule_key 仅包含
--   (supplier_id, brand_name, material, spec, length), 缺少 category;
--   同一品牌下若两个品类存在相同的 (材质, 规格, 定尺), 保存规则会触发 422/唯一键冲突。
--
-- 变更:
--   1) 新增 category 列 (varchar(16) NOT NULL DEFAULT ''), 兼容既有行与未传 category 的旧客户端;
--   2) 重建部分唯一索引 uk_supplier_base_price_rule_key 为
--      (supplier_id, brand_name, category, material, spec, length) WHERE deleted_flag = false。
--
-- 幂等: ADD COLUMN IF NOT EXISTS + DROP INDEX IF EXISTS + CREATE UNIQUE INDEX;
-- Flyway 事务包裹, 失败整体回滚。

ALTER TABLE public.mk_supplier_base_price_rule
    ADD COLUMN IF NOT EXISTS category character varying(16) DEFAULT ''::character varying NOT NULL;

COMMENT ON COLUMN public.mk_supplier_base_price_rule.category IS
    '商品类别(如 直条/盘螺/线材; 历史数据或未传时为空串), 与 mk_supplier_price_item.category 对齐';

DROP INDEX IF EXISTS public.uk_supplier_base_price_rule_key;

CREATE UNIQUE INDEX uk_supplier_base_price_rule_key
    ON public.mk_supplier_base_price_rule USING btree (supplier_id, brand_name, category, material, spec, length)
    WHERE deleted_flag = false;
