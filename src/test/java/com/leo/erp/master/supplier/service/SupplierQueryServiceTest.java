package com.leo.erp.master.supplier.service;

import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.master.api.SupplierQuery;
import com.leo.erp.master.api.SupplierQuery.SupplierSnapshot;
import com.leo.erp.master.supplier.domain.entity.Supplier;
import com.leo.erp.master.supplier.domain.entity.SupplierBrand;
import com.leo.erp.master.supplier.domain.entity.SupplierBrandSpec;
import com.leo.erp.master.supplier.repository.SupplierBrandRepository;
import com.leo.erp.master.supplier.repository.SupplierBrandSpecRepository;
import com.leo.erp.master.supplier.repository.SupplierRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SupplierQueryService 极端情况测试：映射完整性、列表保序、查询未命中返回 empty、批量准入范围查询。
 */
@ExtendWith(MockitoExtension.class)
class SupplierQueryServiceTest {

    @Mock
    private SupplierRepository repository;

    @Mock
    private SupplierBrandRepository supplierBrandRepository;

    @Mock
    private SupplierBrandSpecRepository supplierBrandSpecRepository;

    @InjectMocks
    private SupplierQueryService service;

    private Supplier supplier() {
        Supplier supplier = new Supplier();
        supplier.setId(1L);
        supplier.setSupplierCode("S001");
        supplier.setSupplierName("供应商甲");
        return supplier;
    }

    // ---------- findActiveById ----------

    @Test
    void findActiveById_shouldMapSnapshotWhenPresent() {
        when(repository.findByIdAndDeletedFlagFalse(1L)).thenReturn(Optional.of(supplier()));

        assertThat(service.findActiveById(1L)).contains(new SupplierSnapshot(1L, "S001", "供应商甲"));
    }

    @Test
    void findActiveById_shouldReturnEmptyWhenMissing() {
        when(repository.findByIdAndDeletedFlagFalse(1L)).thenReturn(Optional.empty());

        assertThat(service.findActiveById(1L)).isEmpty();
    }

    // ---------- findActiveNormalById ----------

    @Test
    void findActiveNormalById_shouldMapSnapshotWhenNormalStatus() {
        when(repository.findByIdAndDeletedFlagFalseAndStatus(1L, StatusConstants.NORMAL))
                .thenReturn(Optional.of(supplier()));

        assertThat(service.findActiveNormalById(1L)).contains(new SupplierSnapshot(1L, "S001", "供应商甲"));
    }

    @Test
    void findActiveNormalById_shouldReturnEmptyWhenDisabled() {
        when(repository.findByIdAndDeletedFlagFalseAndStatus(1L, StatusConstants.NORMAL))
                .thenReturn(Optional.empty());

        assertThat(service.findActiveNormalById(1L)).isEmpty();
    }

    // ---------- findActiveByCode ----------

    @Test
    void findActiveByCode_shouldMapSnapshotWhenPresent() {
        when(repository.findBySupplierCodeAndDeletedFlagFalse("S001")).thenReturn(Optional.of(supplier()));

        assertThat(service.findActiveByCode("S001")).contains(new SupplierSnapshot(1L, "S001", "供应商甲"));
    }

    @Test
    void findActiveByCode_shouldReturnEmptyWhenMissing() {
        when(repository.findBySupplierCodeAndDeletedFlagFalse("S001")).thenReturn(Optional.empty());

        assertThat(service.findActiveByCode("S001")).isEmpty();
    }

    // ---------- findFirstActiveByNameOrderByCode ----------

    @Test
    void findFirstActiveByNameOrderByCode_shouldMapSnapshotWhenPresent() {
        when(repository.findFirstBySupplierNameAndDeletedFlagFalseOrderBySupplierCodeAsc("供应商甲"))
                .thenReturn(Optional.of(supplier()));

        assertThat(service.findFirstActiveByNameOrderByCode("供应商甲"))
                .contains(new SupplierSnapshot(1L, "S001", "供应商甲"));
    }

    @Test
    void findFirstActiveByNameOrderByCode_shouldReturnEmptyWhenMissing() {
        when(repository.findFirstBySupplierNameAndDeletedFlagFalseOrderBySupplierCodeAsc("供应商甲"))
                .thenReturn(Optional.empty());

        assertThat(service.findFirstActiveByNameOrderByCode("供应商甲")).isEmpty();
    }

    // ---------- findActiveByNameOrderByCode ----------

    @Test
    void findActiveByNameOrderByCode_shouldMapListPreservingOrder() {
        Supplier first = new Supplier();
        first.setId(1L);
        first.setSupplierCode("S001");
        first.setSupplierName("供应商甲");
        Supplier second = new Supplier();
        second.setId(2L);
        second.setSupplierCode("S002");
        second.setSupplierName("供应商乙");
        when(repository.findBySupplierNameAndDeletedFlagFalseOrderBySupplierCodeAsc("供应商"))
                .thenReturn(List.of(first, second));

        List<SupplierSnapshot> snapshots = service.findActiveByNameOrderByCode("供应商");

        assertThat(snapshots).containsExactly(
                new SupplierSnapshot(1L, "S001", "供应商甲"),
                new SupplierSnapshot(2L, "S002", "供应商乙")
        );
    }

    @Test
    void findActiveByNameOrderByCode_shouldReturnEmptyWhenNone() {
        when(repository.findBySupplierNameAndDeletedFlagFalseOrderBySupplierCodeAsc("不存在"))
                .thenReturn(List.of());

        assertThat(service.findActiveByNameOrderByCode("不存在")).isEmpty();
    }

    // ---------- findQuoteScopesByIds ----------

    @Test
    void findQuoteScopesByIds_batchesBrandsAndNormalizesSpecWhitelists() {
        SupplierBrand s1Zhongtian = brand(101L, 1L, "中天");
        SupplierBrand s1Shagang = brand(102L, 1L, "沙钢");
        when(supplierBrandRepository.findBySupplierIdInAndDeletedFlagFalseOrderBySupplierIdAscBrandNameAsc(
                Set.of(1L, 2L)))
                .thenReturn(List.of(s1Zhongtian, s1Shagang));

        SupplierBrandSpec rebarSpec = spec(101L, "直条", "HRB400E", 12, "9米");
        SupplierBrandSpec coilSpec = spec(101L, "盘螺", "HRB400E", 8, "");
        when(supplierBrandSpecRepository.findBySupplierBrandIdInAndDeletedFlagFalse(Set.of(101L, 102L)))
                .thenReturn(List.of(rebarSpec, coilSpec));

        Map<Long, SupplierQuery.SupplierQuoteScope> scopes = service.findQuoteScopesByIds(List.of(1L, 2L, 1L));

        assertThat(scopes).containsKeys(1L, 2L);
        SupplierQuery.SupplierQuoteScope scope1 = scopes.get(1L);
        assertThat(scope1.activeBrands()).containsExactlyInAnyOrder("中天", "沙钢");
        assertThat(scope1.brandSpecWhitelists()).containsOnlyKeys("中天");
        assertThat(scope1.brandSpecWhitelists().get("中天")).containsExactlyInAnyOrder(
                new SupplierQuery.BrandSpecKey("螺纹钢", "HRB400E", 12, "9米"),
                new SupplierQuery.BrandSpecKey("盘螺", "HRB400E", 8, "-"));

        assertThat(scopes.get(2L).activeBrands()).isEmpty();
        assertThat(scopes.get(2L).brandSpecWhitelists()).isEmpty();

        verify(supplierBrandRepository, times(1))
                .findBySupplierIdInAndDeletedFlagFalseOrderBySupplierIdAscBrandNameAsc(Set.of(1L, 2L));
        verify(supplierBrandSpecRepository, times(1))
                .findBySupplierBrandIdInAndDeletedFlagFalse(Set.of(101L, 102L));
    }

    private static SupplierBrand brand(Long id, Long supplierId, String brandName) {
        SupplierBrand brand = new SupplierBrand();
        brand.setId(id);
        brand.setSupplierId(supplierId);
        brand.setBrandName(brandName);
        return brand;
    }

    private static SupplierBrandSpec spec(Long brandId, String category, String material, int spec, String length) {
        SupplierBrandSpec row = new SupplierBrandSpec();
        row.setSupplierBrandId(brandId);
        row.setCategory(category);
        row.setMaterial(material);
        row.setSpec(spec);
        row.setLength(length);
        return row;
    }
}
