package com.leo.erp.search.service;

import com.leo.erp.common.support.ModuleKeys;
import com.leo.erp.common.support.ModuleCatalog;
import com.leo.erp.search.repository.GlobalSearchDocument;
import com.leo.erp.search.repository.GlobalSearchDocumentRepository;
import com.leo.erp.search.web.GlobalSearchResponse;
import com.leo.erp.security.permission.PermissionChecker;
import com.leo.erp.security.permission.PermissionCodes;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GlobalSearchService {
    private static final int MAX_TOTAL_LIMIT = 50;
    private static final List<String> DEFAULT_MODULE_KEYS = List.of(
            ModuleKeys.PURCHASE_ORDER,
            ModuleKeys.PURCHASE_INBOUND,
            ModuleKeys.SALES_ORDER,
            ModuleKeys.SALES_OUTBOUND,
            ModuleKeys.FREIGHT_BILL,
            ModuleKeys.CUSTOMER_STATEMENT,
            ModuleKeys.FREIGHT_STATEMENT,
            ModuleKeys.RECEIPT,
            ModuleKeys.PAYMENT
    );

    /** 模块键到对应只读权限码的映射：全局搜索结果只能包含当前主体有权读取的模块。 */
    private static final Map<String, String> MODULE_READ_PERMISSIONS = Map.ofEntries(
            Map.entry(ModuleKeys.PURCHASE_ORDER, PermissionCodes.PURCHASE_ORDERS_READ),
            Map.entry(ModuleKeys.PURCHASE_INBOUND, PermissionCodes.PURCHASE_INBOUNDS_READ),
            Map.entry(ModuleKeys.SALES_ORDER, PermissionCodes.SALES_ORDERS_READ),
            Map.entry(ModuleKeys.SALES_OUTBOUND, PermissionCodes.SALES_OUTBOUNDS_READ),
            Map.entry(ModuleKeys.FREIGHT_BILL, PermissionCodes.FREIGHT_BILLS_READ),
            Map.entry(ModuleKeys.CUSTOMER_STATEMENT, PermissionCodes.CUSTOMER_STATEMENTS_READ),
            Map.entry(ModuleKeys.FREIGHT_STATEMENT, PermissionCodes.FREIGHT_STATEMENTS_READ),
            Map.entry(ModuleKeys.RECEIPT, PermissionCodes.RECEIPTS_READ),
            Map.entry(ModuleKeys.PAYMENT, PermissionCodes.PAYMENTS_READ)
    );

    private final GlobalSearchDocumentRepository documentRepository;
    private final ModuleCatalog moduleCatalog;

    public GlobalSearchService(GlobalSearchDocumentRepository documentRepository,
                               ModuleCatalog moduleCatalog) {
        this.documentRepository = documentRepository;
        this.moduleCatalog = moduleCatalog;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<GlobalSearchResponse> search(String keyword, int limit) {
        return search(keyword, limit, null);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<GlobalSearchResponse> search(String keyword, int limit, List<String> moduleKeys) {
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        if (normalizedKeyword.isBlank()) {
            return List.of();
        }

        Optional<Long> trackId = isLikelyTrackId(normalizedKeyword)
                ? parseTrackId(normalizedKeyword)
                : Optional.empty();
        if (isLikelyTrackId(normalizedKeyword) && trackId.isEmpty()) {
            return List.of();
        }

        List<String> allowedModuleKeys = resolveModuleKeys(normalizeModuleKeys(moduleKeys));
        if (allowedModuleKeys.isEmpty()) {
            return List.of();
        }

        int normalizedLimit = Math.min(Math.max(limit, 1), MAX_TOTAL_LIMIT);
        return documentRepository.search(normalizedKeyword, trackId.orElse(null), normalizedLimit, allowedModuleKeys)
                .stream()
                .map(this::toResponse)
                .filter(Objects::nonNull)
                .limit(normalizedLimit)
                .toList();
    }

    private List<String> resolveModuleKeys(Set<String> requestedModuleKeys) {
        List<String> candidates = (requestedModuleKeys == null || requestedModuleKeys.isEmpty())
                ? DEFAULT_MODULE_KEYS
                : DEFAULT_MODULE_KEYS.stream()
                        .filter(requestedModuleKeys::contains)
                        .toList();
        if (!hasAuthenticatedContext()) {
            return candidates;
        }
        return candidates.stream()
                .filter(this::canReadModule)
                .toList();
    }

    private boolean canReadModule(String moduleKey) {
        String requiredPermission = MODULE_READ_PERMISSIONS.get(moduleKey);
        return requiredPermission != null && PermissionChecker.hasCurrent(requiredPermission);
    }

    private static boolean hasAuthenticatedContext() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated();
    }

    private Set<String> normalizeModuleKeys(List<String> moduleKeys) {
        if (moduleKeys == null || moduleKeys.isEmpty()) {
            return Set.of();
        }
        return moduleKeys.stream()
                .filter(Objects::nonNull)
                .flatMap(item -> List.of(item.split(",")).stream())
                .map(String::trim)
                .filter(item -> !item.isBlank())
                .collect(Collectors.toUnmodifiableSet());
    }

    private GlobalSearchResponse toResponse(GlobalSearchDocument document) {
        if (document.recordId() == null) {
            return null;
        }
        String trackId = String.valueOf(document.recordId());
        String primaryNo = Optional.ofNullable(document.primaryNo())
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .orElse(trackId);
        return new GlobalSearchResponse(
                document.moduleKey(),
                moduleTitle(document.moduleKey()),
                trackId,
                primaryNo,
                Optional.ofNullable(document.summary()).orElse(""),
                document.matchedByTrackId()
        );
    }

    private String moduleTitle(String moduleKey) {
        return moduleCatalog.resolveModuleName(moduleKey);
    }

    private boolean isLikelyTrackId(String keyword) {
        return keyword != null && keyword.matches("^\\d{12,}$");
    }

    private Optional<Long> parseTrackId(String keyword) {
        try {
            return Optional.of(Long.parseLong(keyword));
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }
}
