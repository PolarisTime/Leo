package com.leo.erp.market.quotation.domain.entity;

import com.leo.erp.market.quotation.domain.enums.QuoteRowType;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Entity
@Table(name = "mk_quote_item")
public class QuoteSheetItem {

    @Id
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sheet_id", nullable = false)
    private QuoteSheet sheet;

    @Column(name = "line_no", nullable = false)
    private Integer lineNo;

    /** 行类型: PRODUCT(商品行)/SEPARATOR(隔断行); 隔断行无商品与价格。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "row_type", nullable = false, length = 16)
    private QuoteRowType rowType = QuoteRowType.PRODUCT;

    @Column(name = "category", length = 16)
    private String category;

    @Column(name = "material", length = 16)
    private String material;

    @Column(name = "spec")
    private Integer spec;

    @Column(name = "length", length = 16)
    private String length;

    @Column(name = "ton", precision = 18, scale = 8)
    private BigDecimal ton;

    /** 已开货吨位(表内轻量进度标记, 不绑定采购订单; 隔断行与未开均为空)。 */
    @Column(name = "opened_ton", precision = 18, scale = 8)
    private BigDecimal openedTon;

    /** 商品行备注(隔断行为空)。 */
    @Column(name = "remark", length = 255)
    private String remark;

    /**
     * 是否锁定: 仅作行级编辑保护标记, 不再作为任何外部单据(采购订单)关联的前置门禁。
     * <p>锁定不冻结本行字段的编辑(仅 UI/编辑锁语义), 解锁也不再触发任何关联清理;
     * 隔断行恒为 false。</p>
     */
    @Column(name = "locked", nullable = false)
    private boolean locked = false;

    /** LAZY 反向集合: 不参与 fetch join(避免与 items 双 bag), 按 50 一批懒加载避免 N+1。 */
    @OneToMany(mappedBy = "item", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @BatchSize(size = 50)
    @OrderBy("brandName ASC")
    private List<QuoteSheetItemPrice> prices = new ArrayList<>();
}
