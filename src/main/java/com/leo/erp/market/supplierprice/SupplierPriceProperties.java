package com.leo.erp.market.supplierprice;

import com.leo.erp.common.config.ResourceVersionRequiredProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 供应商价格表与品牌基价加价规则配置（{@code leo.market.supplier-price.*}）。
 *
 * <p>{@code require-resource-version} 控制基价规则写接口的前置条件头（默认 true）；
 * {@code max-age-days} 控制最低报价取价的有效期天数（默认 1 天，超出即不参与报单比价；
 * 配置为 {@code <= 0} 表示不限时长）。</p>
 */
@ConfigurationProperties(prefix = "leo.market.supplier-price")
public class SupplierPriceProperties extends ResourceVersionRequiredProperties {

    /** 供应商报价参与最低价计算的最大有效天数（默认 1 天）。 */
    private int maxAgeDays = 1;

    public int getMaxAgeDays() {
        return maxAgeDays;
    }

    public void setMaxAgeDays(int maxAgeDays) {
        this.maxAgeDays = maxAgeDays;
    }
}
