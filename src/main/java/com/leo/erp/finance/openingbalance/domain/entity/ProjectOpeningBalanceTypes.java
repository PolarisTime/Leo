package com.leo.erp.finance.openingbalance.domain.entity;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;

import java.util.Locale;
import java.util.Set;

/**
 * 项目期初往来方向常量（唯一口径）。
 *
 * <ul>
 *   <li>{@link #RECEIVABLE}：期初欠款（系统启用前客户欠我方），可被系统内客户收款单核销；</li>
 *   <li>{@link #ADVANCE}：期初预收（系统启用前我方欠客户/客户预付款余额），直接抵减应收或计入预收，不可作为收款核销标的。</li>
 * </ul>
 */
public final class ProjectOpeningBalanceTypes {

    public static final String RECEIVABLE = "RECEIVABLE";
    public static final String ADVANCE = "ADVANCE";
    public static final Set<String> ALLOWED = Set.of(RECEIVABLE, ADVANCE);

    private ProjectOpeningBalanceTypes() {
    }

    public static String normalizeRequired(String value) {
        String normalized = normalizeOptional(value);
        if (normalized == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "期初方向不能为空");
        }
        return normalized;
    }

    public static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED.contains(normalized)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "期初方向不合法，仅支持 RECEIVABLE（期初欠款）或 ADVANCE（期初预收）"
            );
        }
        return normalized;
    }

    public static boolean isReceivable(String balanceType) {
        return RECEIVABLE.equals(balanceType);
    }

    public static boolean isAdvance(String balanceType) {
        return ADVANCE.equals(balanceType);
    }
}
