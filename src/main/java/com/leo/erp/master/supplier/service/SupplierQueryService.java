package com.leo.erp.master.supplier.service;

import com.leo.erp.common.support.ProductLengthNormalizer;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.master.api.SupplierQuery;
import com.leo.erp.master.supplier.domain.entity.Supplier;
import com.leo.erp.master.supplier.domain.entity.SupplierBrand;
import com.leo.erp.master.supplier.domain.entity.SupplierBrandSpec;
import com.leo.erp.master.supplier.repository.SupplierBrandRepository;
import com.leo.erp.master.supplier.repository.SupplierBrandSpecRepository;
import com.leo.erp.master.supplier.repository.SupplierRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class SupplierQueryService implements SupplierQuery {

    private final SupplierRepository repository;
    private final SupplierBrandRepository supplierBrandRepository;
    private final SupplierBrandSpecRepository supplierBrandSpecRepository;

    public SupplierQueryService(SupplierRepository repository,
                                SupplierBrandRepository supplierBrandRepository,
                                SupplierBrandSpecRepository supplierBrandSpecRepository) {
        this.repository = repository;
        this.supplierBrandRepository = supplierBrandRepository;
        this.supplierBrandSpecRepository = supplierBrandSpecRepository;
    }

    @Override
    public Optional<SupplierSnapshot> findActiveById(Long id) {
        return repository.findByIdAndDeletedFlagFalse(id).map(this::toSnapshot);
    }

    @Override
    public Optional<SupplierSnapshot> findActiveNormalById(Long id) {
        return repository.findByIdAndDeletedFlagFalseAndStatus(id, StatusConstants.NORMAL).map(this::toSnapshot);
    }

    @Override
    public Map<Long, SupplierSnapshot> findActiveNormalByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Set<Long> distinctIds = ids.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (distinctIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, SupplierSnapshot> snapshots = new LinkedHashMap<>();
        repository.findByIdInAndDeletedFlagFalseAndStatus(distinctIds, StatusConstants.NORMAL)
                .forEach(supplier -> snapshots.put(supplier.getId(), toSnapshot(supplier)));
        return snapshots.isEmpty() ? Map.of() : snapshots;
    }

    @Override
    public Map<Long, SupplierQuoteScope> findQuoteScopesByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Set<Long> distinctIds = ids.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (distinctIds.isEmpty()) {
            return Map.of();
        }
        List<SupplierBrand> brands = supplierBrandRepository
                .findBySupplierIdInAndDeletedFlagFalseOrderBySupplierIdAscBrandNameAsc(distinctIds);
        Map<Long, Set<String>> activeBrandsBySupplier = new LinkedHashMap<>();
        Map<Long, SupplierBrand> brandById = new LinkedHashMap<>();
        for (SupplierBrand brand : brands) {
            if (brand.getSupplierId() == null || brand.getBrandName() == null) {
                continue;
            }
            String normalizedBrand = brand.getBrandName().trim();
            if (normalizedBrand.isEmpty()) {
                continue;
            }
            activeBrandsBySupplier
                    .computeIfAbsent(brand.getSupplierId(), ignored -> new LinkedHashSet<>())
                    .add(normalizedBrand);
            if (brand.getId() != null) {
                brandById.put(brand.getId(), brand);
            }
        }
        Map<Long, Map<String, Set<BrandSpecKey>>> whitelistsBySupplier = new LinkedHashMap<>();
        if (!brandById.isEmpty()) {
            List<SupplierBrandSpec> specs = supplierBrandSpecRepository
                    .findBySupplierBrandIdInAndDeletedFlagFalse(brandById.keySet());
            for (SupplierBrandSpec spec : specs) {
                SupplierBrand brand = brandById.get(spec.getSupplierBrandId());
                if (brand == null || brand.getSupplierId() == null || brand.getBrandName() == null) {
                    continue;
                }
                String brandName = brand.getBrandName().trim();
                String category = ProductLengthNormalizer.canonicalCategory(spec.getCategory());
                String material = spec.getMaterial() == null ? "" : spec.getMaterial().trim();
                String length = ProductLengthNormalizer.normalizeForCategory(spec.getCategory(), spec.getLength());
                whitelistsBySupplier
                        .computeIfAbsent(brand.getSupplierId(), ignored -> new LinkedHashMap<>())
                        .computeIfAbsent(brandName, ignored -> new LinkedHashSet<>())
                        .add(new BrandSpecKey(category, material, spec.getSpec(), length));
            }
        }
        Map<Long, SupplierQuoteScope> scopes = new LinkedHashMap<>(distinctIds.size());
        for (Long supplierId : distinctIds) {
            scopes.put(supplierId, new SupplierQuoteScope(
                    activeBrandsBySupplier.getOrDefault(supplierId, Set.of()),
                    whitelistsBySupplier.getOrDefault(supplierId, Map.of())));
        }
        return scopes;
    }

    @Override
    public Optional<SupplierSnapshot> findActiveByCode(String supplierCode) {
        return repository.findBySupplierCodeAndDeletedFlagFalse(supplierCode).map(this::toSnapshot);
    }

    @Override
    public Optional<SupplierSnapshot> findFirstActiveByNameOrderByCode(String supplierName) {
        return repository.findFirstBySupplierNameAndDeletedFlagFalseOrderBySupplierCodeAsc(supplierName)
                .map(this::toSnapshot);
    }

    @Override
    public List<SupplierSnapshot> findActiveByNameOrderByCode(String supplierName) {
        return repository.findBySupplierNameAndDeletedFlagFalseOrderBySupplierCodeAsc(supplierName).stream()
                .map(this::toSnapshot)
                .toList();
    }

    private SupplierSnapshot toSnapshot(Supplier supplier) {
        return new SupplierSnapshot(supplier.getId(), supplier.getSupplierCode(), supplier.getSupplierName(),
                supplier.getShortName());
    }
}
