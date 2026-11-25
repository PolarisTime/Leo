package com.leo.erp.statement.customer.mapper;

import com.leo.erp.statement.customer.domain.entity.CustomerStatement;
import com.leo.erp.statement.customer.web.dto.CustomerStatementResponse;
import com.leo.erp.common.mapper.StrictMapperConfig;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = StrictMapperConfig.class)
public interface CustomerStatementMapper {

    @Mapping(target = "items", ignore = true)
    // projectNameAbbr 与项目期初/累计欠款由查询侧批量回填, 映射层不参与。
    @Mapping(target = "projectNameAbbr", ignore = true)
    @Mapping(target = "projectOpeningRemainingAmount", ignore = true)
    @Mapping(target = "projectOpeningAdvanceAmount", ignore = true)
    @Mapping(target = "projectOpeningNetBalance", ignore = true)
    @Mapping(target = "projectCumulativeDebtAmount", ignore = true)
    CustomerStatementResponse toResponse(CustomerStatement statement);
}
