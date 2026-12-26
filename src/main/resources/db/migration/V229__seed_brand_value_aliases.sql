-- V229: 补齐默认品牌值映射种子（系统内品牌简称 → Mysteel 网价钢厂名）。
--
-- 背景:
--   V171 仅种子写入了类别映射「直条 → 螺纹钢」，未将内置的 7 条品牌映射
--   （中杭 → 今胜中杭、铜陵富鑫 / 芜湖富鑫 → 安徽富鑫 等）落库到 md_value_alias；
--   导致用户在「基础数据 → 值映射」页面看不到内置品牌映射，也无法直观核对与调整。
--
-- 幂等:
--   仅当同维度同源写法不存在未删除记录时插入，并配合 ON CONFLICT DO NOTHING 兜底，
--   不覆盖用户已手工调整过的映射。

WITH max_id AS (
    SELECT COALESCE(MAX(id), 0) AS value FROM public.md_value_alias
),
seeds (source_value, target_value, remark) AS (
    VALUES
        ('万泰', '浙江万泰', '系统品牌简称 → Mysteel 网价钢厂名（内置默认规则）'),
        ('中新', '中新钢铁', '系统品牌简称 → Mysteel 网价钢厂名（内置默认规则）'),
        ('中杭', '今胜中杭', '系统品牌简称 → Mysteel 网价钢厂名（内置默认规则）'),
        ('圆钢', '今胜中杭', '系统品牌简称 → Mysteel 网价钢厂名（内置默认规则）'),
        ('新梅鹿', '隆鑫/新梅鹿', '系统品牌简称 → Mysteel 网价钢厂名（内置默认规则）'),
        ('芜湖富鑫', '安徽富鑫', '系统品牌简称 → Mysteel 网价钢厂名（内置默认规则）'),
        ('铜陵富鑫', '安徽富鑫', '系统品牌简称 → Mysteel 网价钢厂名（内置默认规则）')
)
INSERT INTO public.md_value_alias (
    id,
    dimension,
    source_value,
    target_value,
    remark,
    created_by,
    created_name
)
SELECT
    max_id.value + ROW_NUMBER() OVER (ORDER BY seeds.source_value),
    'BRAND',
    seeds.source_value,
    seeds.target_value,
    seeds.remark,
    0,
    'flyway'
FROM seeds
CROSS JOIN max_id
WHERE NOT EXISTS (
    SELECT 1
    FROM public.md_value_alias existing
    WHERE existing.dimension = 'BRAND'
      AND existing.source_value = seeds.source_value
      AND existing.deleted_flag = FALSE
)
ON CONFLICT DO NOTHING;
