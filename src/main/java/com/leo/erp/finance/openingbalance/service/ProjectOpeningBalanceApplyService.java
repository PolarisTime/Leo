package com.leo.erp.finance.openingbalance.service;

import com.leo.erp.common.architecture.SanctionedStatusWriter;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.BusinessDocumentValidator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.common.support.ValidationMessages;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalance;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalanceTypes;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceRequest;
import com.leo.erp.master.api.CustomerQuery;
import com.leo.erp.master.api.ProjectQuery;
import com.leo.erp.system.company.api.CompanySettingQuery;
import com.leo.erp.system.company.api.SettlementCompanySnapshot;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
@SanctionedStatusWriter("新建与编辑草稿态项目期初往来记录的受控写入入口")
public class ProjectOpeningBalanceApplyService {

    private final ProjectQuery projectQuery;
    private final CustomerQuery customerQuery;
    private final CompanySettingQuery companySettingQuery;

    public ProjectOpeningBalanceApplyService(ProjectQuery projectQuery,
                                             CustomerQuery customerQuery,
                                             CompanySettingQuery companySettingQuery) {
        this.projectQuery = projectQuery;
        this.customerQuery = customerQuery;
        this.companySettingQuery = companySettingQuery;
    }

    void apply(ProjectOpeningBalance entity, ProjectOpeningBalanceRequest request, String resolvedBalanceNo) {
        if (request.projectId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "项目不能为空");
        }
        String balanceType = ProjectOpeningBalanceTypes.normalizeRequired(request.balanceType());
        if (request.cutoffDate() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "截止日期不能为空");
        }
        BigDecimal openingAmount = TradeItemCalculator.scaleAmount(request.openingAmount());
        if (openingAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, ValidationMessages.AMOUNT_POSITIVE);
        }

        ProjectQuery.ProjectSnapshot project = projectQuery.findActiveById(request.projectId())
                .orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_ERROR, ValidationMessages.PROJECT_NOT_FOUND));
        if (project.customerId() == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "所选项目缺少关联客户，请先在项目资料中维护客户");
        }
        CustomerQuery.CustomerSnapshot customer = customerQuery.findActiveById(project.customerId())
                .orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_ERROR, ValidationMessages.CUSTOMER_NOT_FOUND));
        if (project.settlementCompanyId() == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "所选项目缺少结算主体，请先在项目资料中维护结算主体");
        }
        SettlementCompanySnapshot settlementCompany = companySettingQuery
                .findSettlementCompanySnapshot(project.settlementCompanyId())
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.BUSINESS_ERROR, ValidationMessages.SETTLEMENT_COMPANY_NOT_FOUND));

        entity.setBalanceNo(resolvedBalanceNo);
        entity.setProjectId(project.id());
        entity.setProjectName(BusinessDocumentValidator.trimToNull(project.name()));
        entity.setCustomerId(customer.id());
        entity.setCustomerCode(BusinessDocumentValidator.trimToNull(customer.code()));
        entity.setCustomerName(BusinessDocumentValidator.trimToNull(customer.name()));
        entity.setSettlementCompanyId(settlementCompany.id());
        entity.setSettlementCompanyName(BusinessDocumentValidator.trimToNull(settlementCompany.name()));
        entity.setBalanceType(balanceType);
        entity.setCutoffDate(request.cutoffDate());
        entity.setOpeningAmount(openingAmount);
        // 草稿态未进入核销链路，已核销恒为 0；RECEIVABLE 的剩余欠款等于期初金额，ADVANCE 不可被收款核销恒为 0。
        entity.setSettledAmount(BigDecimal.ZERO.setScale(2));
        entity.setRemainingAmount(ProjectOpeningBalanceTypes.isReceivable(balanceType)
                ? openingAmount
                : BigDecimal.ZERO.setScale(2));
        entity.setLegacyDocNo(BusinessDocumentValidator.trimToNull(request.legacyDocNo()));
        entity.setRemark(BusinessDocumentValidator.trimToNull(request.remark()));
        if (entity.getStatus() == null) {
            entity.setStatus(StatusConstants.DRAFT);
        }
    }
}
