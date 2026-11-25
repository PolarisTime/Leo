package com.leo.erp.finance.openingbalance.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalance;
import com.leo.erp.finance.openingbalance.repository.ProjectOpeningBalanceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ProjectOpeningBalanceLookupService {

    private final ProjectOpeningBalanceRepository repository;

    public ProjectOpeningBalanceLookupService(ProjectOpeningBalanceRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public ProjectOpeningBalanceSnapshot requireActiveById(Long id) {
        if (id == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "核销项目期初往来ID不能为空");
        }
        return repository.findByIdAndDeletedFlagFalse(id)
                .map(this::toSnapshot)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "项目期初往来记录不存在"));
    }

    @Transactional(readOnly = true)
    public Optional<ProjectOpeningBalanceSnapshot> findActiveById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return repository.findByIdAndDeletedFlagFalse(id).map(this::toSnapshot);
    }

    @Transactional(readOnly = true)
    public Map<Long, ProjectOpeningBalanceSnapshot> findActiveByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Set<Long> normalized = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (normalized.isEmpty()) {
            return Map.of();
        }
        Map<Long, ProjectOpeningBalanceSnapshot> map = new LinkedHashMap<>();
        for (ProjectOpeningBalance entity : repository.findByIdInAndDeletedFlagFalse(normalized)) {
            map.put(entity.getId(), toSnapshot(entity));
        }
        return map;
    }

    private ProjectOpeningBalanceSnapshot toSnapshot(ProjectOpeningBalance entity) {
        return new ProjectOpeningBalanceSnapshot(
                entity.getId(),
                entity.getBalanceNo(),
                entity.getProjectId(),
                entity.getProjectName(),
                entity.getCustomerId(),
                entity.getCustomerCode(),
                entity.getCustomerName(),
                entity.getSettlementCompanyId(),
                entity.getSettlementCompanyName(),
                entity.getBalanceType(),
                entity.getCutoffDate(),
                entity.getOpeningAmount(),
                entity.getSettledAmount(),
                entity.getRemainingAmount(),
                entity.getStatus(),
                entity.getLegacyDocNo()
        );
    }
}
