package com.leo.erp.market.supplierprice.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 供应商价格表条目（{@code mk_supplier_price_item}）—— 界面上表现为「品牌表里交叉的那一格」。
 *
 * <p><b>稀疏矩阵</b>：{@link #price} 为 {@code null} 且非无货状态表示该供应商不报这个规格，
 * {@code price == null && priceStatus == OUT_OF_STOCK} 表示空格显式标记无货；
 * 最低报价取价与有价供应商统计仅计入 {@code price > 0} 且非 {@code OUT_OF_STOCK} 的有效报价。</p>
 *
 * <p>条目键由唯一索引 {@code uk_supplier_price_item_key (list_id, category, material, spec, length)}
 * 兜底：一张价格表内同一商品只有一条，改价即覆盖。</p>
 */
@Entity
@Table(name = "mk_supplier_price_item")
@Getter
@Setter
public class SupplierPriceItem {

    @Id
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "list_id", nullable = false)
    private SupplierPriceList list;

    /** 类别，与 {@code mk_quote_item.category} 对齐。 */
    @Column(name = "category", nullable = false, length = 16)
    private String category;

    /** 材质；定尺已拆到 {@link #length}，不得含「9米」。 */
    @Column(name = "material", nullable = false, length = 16)
    private String material;

    /** 规格 = 直径（mm），必须大于 0。 */
    @Column(name = "spec", nullable = false)
    private Integer spec;

    /** 定尺；盘螺无定尺统一存 {@code "-"}，与 {@code mk_quote_item.length} 对齐。 */
    @Column(name = "length", nullable = false, length = 16)
    private String length;

    /** 单价（元/吨，含税出厂价）；null 仅在 {@code OUT_OF_STOCK}（空格标无货）时落库。 */
    @Column(name = "price", precision = 12, scale = 2)
    private BigDecimal price;

    /** 报价状态：NORMAL 正常 / PENDING 在途待卸 / BUNDLED 搭配 / NEGOTIABLE 价格单议 / OUT_OF_STOCK 无货。 */
    @Column(name = "price_status", nullable = false, length = 16)
    private String priceStatus = "NORMAL";

    @Column(name = "remark", length = 255)
    private String remark;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder = 0;

    /**
     * 该条目最后一次改价/改状态/改备注的时间（V217）。
     *
     * <p>不再使用 {@code @UpdateTimestamp}：整列保存重排 {@code sortOrder} 会把未改动的旧行
     * 一并刷成最新时间，污染报单比价的「现货价修改时间」与 1 天过期判定。本字段由服务层
     * {@code SupplierPriceService.saveItems} 仅在新增或 {@code price}/{@code priceStatus}/
     * {@code remark} 实际变更时显式刷新（协作边车亦仅在格内容变化时更新）。</p>
     */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /** 该条目是否就是给定商品（条目键与商品四属性的比对在此收敛）。 */
    public boolean matches(String category, String material, Integer spec, String length) {
        return Objects.equals(this.category, category)
                && Objects.equals(this.material, material)
                && Objects.equals(this.spec, spec)
                && Objects.equals(this.length, length);
    }
}
