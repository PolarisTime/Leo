package com.leo.erp.master.material.service;

import com.leo.erp.common.api.LengthSpecCatalog;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.master.material.domain.entity.Material;
import com.leo.erp.master.material.domain.entity.MaterialCategory;
import com.leo.erp.master.material.repository.MaterialCategoryRepository;
import com.leo.erp.master.material.repository.MaterialRepository;
import com.leo.erp.master.material.web.dto.MaterialImportDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MaterialSpreadsheetImportService 行级失败收集、批量预加载与独立行事务隔离测试（包级可见，须同包）：
 * 格式错误行失败不阻塞后续行、身份守卫失败行级上报、全部失败不触发缓存失效、
 * 空行列表、行级 trace 记录 outcome 与失败原因、批量预加载消除 N+1、行级约束失败不污染后续事务。
 */
@ExtendWith(MockitoExtension.class)
class MaterialSpreadsheetImportServiceTest {

    @Mock
    private MaterialRepository materialRepository;
    @Mock
    private MaterialCategoryRepository categoryRepository;
    @Mock
    private MaterialHistoryRecorder historyRecorder;
    @Mock
    private MaterialDictionaryCache materialDictionaryCache;

    private AtomicInteger lengthCatalogCalls;
    private RecordingTransactionManager txManager;
    private MaterialSpreadsheetImportService service;

    @BeforeEach
    void setUp() {
        lengthCatalogCalls = new AtomicInteger();
        txManager = new RecordingTransactionManager();
        MaterialIdentityService identityService = new MaterialIdentityService(materialRepository);
        MaterialCategoryGuard categoryGuard = new MaterialCategoryGuard(categoryRepository);
        LengthSpecCatalog countingCatalog = new LengthSpecCatalog() {
            @Override
            public Set<String> activeLengthNames() {
                lengthCatalogCalls.incrementAndGet();
                return Set.of("9米", "12米");
            }

            @Override
            public Map<String, String> activeSpecSuffixMap() {
                return Map.of("12米", "*12");
            }
        };
        lenient().when(categoryRepository.findByCategoryNameInAndDeletedFlagFalse(anyCollection()))
                .thenReturn(List.of(activeCategory("直条"), activeCategory("盘螺")));

        MaterialImportProcessor processor = new MaterialImportProcessor(
                materialRepository, new SnowflakeIdGenerator(1), identityService, historyRecorder,
                categoryGuard, new MaterialLengthGuard(countingCatalog), txManager);
        service = new MaterialSpreadsheetImportService(processor, materialDictionaryCache);
    }

    @Test
    void invalidNumberRowShouldFailWithoutBlockingFollowingRows() {
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of());

        MaterialSpreadsheetImportService.SpreadsheetImportResult result = service.importRows(List.of(
                dto(null, "中天", "HRB400E", "直条", "12", "9米", "吨", "件", "abc", "250", "0", null),
                dto(null, "中天", "HRB400E", "直条", "14", "9米", "吨", "件", "2.0", "188", "0", null)
        ));

        assertThat(result.totalRows()).isEqualTo(2);
        assertThat(result.failCount()).isEqualTo(1);
        assertThat(result.createdCount()).isEqualTo(1);
        assertThat(result.successCount()).isEqualTo(1);

        assertThat(result.rows()).hasSize(2);
        MaterialSpreadsheetImportService.ImportRowTrace failed = result.rows().getFirst();
        assertThat(failed.rowNumber()).isEqualTo(2);
        assertThat(failed.outcome()).isNull();
        assertThat(failed.failReason()).contains("件重");
        MaterialSpreadsheetImportService.ImportRowTrace created = result.rows().get(1);
        assertThat(created.rowNumber()).isEqualTo(3);
        assertThat(created.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.CREATED);
        assertThat(created.material()).isNotNull();
        assertThat(created.failReason()).isNull();
        verify(materialDictionaryCache, times(1)).evictAll();
    }

    @Test
    void identityGuardFailureShouldBeReportedByRowAndContinue() {
        Material source = dbMaterial(100L, "A", "万泰", "HRB500E", "20", "9米", 1);
        Material occupier = dbMaterial(200L, "B", "中天", "HRB400E", "12", "9米", 1);
        when(materialRepository.findByMaterialCodeIn(anyCollection())).thenReturn(List.of(source));
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of(source, occupier));

        MaterialSpreadsheetImportService.SpreadsheetImportResult result = service.importRows(List.of(
                dto("A", "中天", "HRB400E", "直条", "12", "9米", "吨", "件", "2.0", "250", "0", null),
                dto(null, "永钢", "HRB400", "盘螺", "6", "-", "吨", "件", "2.3", "120", "0", null)
        ));

        assertThat(result.failCount()).isEqualTo(1);
        assertThat(result.createdCount()).isEqualTo(1);
        MaterialSpreadsheetImportService.ImportRowTrace failed = result.rows().getFirst();
        assertThat(failed.rowNumber()).isEqualTo(2);
        assertThat(failed.failReason()).contains("重复").contains("B");
        assertThat(result.rows().get(1).outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.CREATED);
        verify(materialRepository, never()).findByMaterialCode(anyString());
    }

    @Test
    void batchImportShouldPreloadCodesCategoriesAndLengthCatalogOnlyOnce() {
        Material existing1 = dbMaterial(101L, "CODE-1", "中天", "HRB400E", "12", "9米", 1);
        Material existing2 = dbMaterial(102L, "CODE-2", "永钢", "HRB400E", "14", "12米", 1);
        when(materialRepository.findByMaterialCodeIn(anyCollection())).thenReturn(List.of(existing1, existing2));
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of(existing1, existing2));

        MaterialSpreadsheetImportService.SpreadsheetImportResult result = service.importRows(List.of(
                dto("CODE-1", "中天", "HRB400E", "直条", "12", "9米", "吨", "件", "2.0", "200", "0", null),
                dto("CODE-2", "永钢", "HRB400E", "直条", "14", "12米", "吨", "件", "2.1", "210", "0", null),
                dto(null, "沙钢", "HRB400E", "盘螺", "10", "9米", "吨", "件", "2.2", "180", "0", null)
        ));

        assertThat(result.successCount()).isEqualTo(3);
        assertThat(result.updatedCount()).isEqualTo(2);
        assertThat(result.createdCount()).isEqualTo(1);
        // 消除 N+1: 编码、分类与定尺字典均在循环前各只查一次
        verify(materialRepository, times(1)).findByMaterialCodeIn(anyCollection());
        verify(materialRepository, never()).findByMaterialCode(anyString());
        verify(categoryRepository, times(1)).findByCategoryNameInAndDeletedFlagFalse(anyCollection());
        assertThat(lengthCatalogCalls.get()).isEqualTo(1);
    }

    @Test
    void constraintViolationOnOneRowShouldRollbackOnlyThatRowWithoutPoisoningNextRows() {
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of());
        when(materialRepository.save(any(Material.class)))
                .thenAnswer(invocation -> invocation.getArgument(0))
                .thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint"))
                .thenAnswer(invocation -> invocation.getArgument(0));

        MaterialSpreadsheetImportService.SpreadsheetImportResult result = service.importRows(List.of(
                dto(null, "中天", "HRB400E", "直条", "12", "9米", "吨", "件", "2.0", "200", "0", null),
                dto(null, "永钢", "HRB400E", "直条", "14", "9米", "吨", "件", "2.0", "200", "0", null),
                dto(null, "沙钢", "HRB400E", "直条", "16", "9米", "吨", "件", "2.0", "200", "0", null)
        ));

        assertThat(result.createdCount()).isEqualTo(2);
        assertThat(result.failCount()).isEqualTo(1);
        assertThat(result.rows().get(0).outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.CREATED);
        assertThat(result.rows().get(1).outcome()).isNull();
        assertThat(result.rows().get(1).failReason()).contains("保存失败");
        assertThat(result.rows().get(2).outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.CREATED);
        // 第 1 行提交、第 2 行独立事务回滚、第 3 行开启全新事务提交（杜绝 PG 25P02 污染）
        assertThat(txManager.events).containsExactly(
                "begin:REQUIRED:readOnly", "commit:readOnly",
                "begin:REQUIRES_NEW:write", "commit:write",
                "begin:REQUIRES_NEW:write", "rollback:write",
                "begin:REQUIRES_NEW:write", "commit:write"
        );
    }

    @Test
    void allRowsInvalidShouldFailAllWithoutCacheEviction() {
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of());

        MaterialSpreadsheetImportService.SpreadsheetImportResult result = service.importRows(List.of(
                dto(null, "中天", "HRB400E", "直条", "12", "9米", "吨", "件", "abc", "250", "0", null),
                dto(null, "中天", "HRB400E", "直条", "14", "9米", "吨", "件", "xyz", "188", "0", null)
        ));

        assertThat(result.successCount()).isZero();
        assertThat(result.failCount()).isEqualTo(2);
        assertThat(result.rows()).allSatisfy(trace -> assertThat(trace.outcome()).isNull());
        verify(materialDictionaryCache, never()).evictAll();
    }

    @Test
    void emptyRowsShouldReturnZeroCounters() {
        MaterialSpreadsheetImportService.SpreadsheetImportResult result = service.importRows(List.of());

        assertThat(result.totalRows()).isZero();
        assertThat(result.successCount()).isZero();
        assertThat(result.createdCount()).isZero();
        assertThat(result.updatedCount()).isZero();
        assertThat(result.skippedCount()).isZero();
        assertThat(result.failCount()).isZero();
        assertThat(result.rows()).isEmpty();
        verify(materialDictionaryCache, never()).evictAll();
    }

    @Test
    void reimportBlankLengthCoilShouldCreateThenSkipWithoutDuplicateError() {
        List<Material> persisted = new java.util.ArrayList<>();
        when(materialRepository.save(any(Material.class))).thenAnswer(invocation -> {
            Material saved = invocation.getArgument(0);
            persisted.removeIf(existing -> existing.getId().equals(saved.getId()));
            persisted.add(saved);
            return saved;
        });
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenAnswer(invocation -> List.copyOf(persisted));
        when(materialRepository.findByMaterialCodeIn(anyCollection()))
                .thenAnswer(invocation -> List.copyOf(persisted));

        MaterialImportDTO blankLengthCoil = dto(
                null, "永钢", "HRB400E", "盘螺", "8", "", "吨", "件", "2.1", "0", "0", null);

        MaterialSpreadsheetImportService.SpreadsheetImportResult first =
                service.importRows(List.of(blankLengthCoil));
        assertThat(first.createdCount()).isEqualTo(1);
        assertThat(first.failCount()).isZero();
        assertThat(persisted).singleElement()
                .extracting(Material::getLength)
                .isEqualTo("-");

        // 同条空定尺盘螺再次导入（不带编码 & 带编码）均应精确命中并 SKIPPED，不得报重复或误判 UPDATED
        MaterialSpreadsheetImportService.SpreadsheetImportResult secondWithoutCode =
                service.importRows(List.of(blankLengthCoil));
        assertThat(secondWithoutCode.skippedCount()).isEqualTo(1);
        assertThat(secondWithoutCode.updatedCount()).isZero();
        assertThat(secondWithoutCode.failCount()).isZero();

        String generatedCode = persisted.getFirst().getMaterialCode();
        MaterialImportDTO sameWithCode = dto(
                generatedCode, "永钢", "HRB400E", "盘螺", "8", "  ", "吨", "件", "2.1", "0", "0", null);
        MaterialSpreadsheetImportService.SpreadsheetImportResult thirdWithCode =
                service.importRows(List.of(sameWithCode));
        assertThat(thirdWithCode.skippedCount()).isEqualTo(1);
        assertThat(thirdWithCode.updatedCount()).isZero();
        assertThat(thirdWithCode.failCount()).isZero();
    }

    private MaterialCategory activeCategory(String name) {
        MaterialCategory category = new MaterialCategory();
        category.setCategoryName(name);
        category.setStatus(StatusConstants.NORMAL);
        return category;
    }

    private MaterialImportDTO dto(String materialCode, String brand, String material, String category, String spec,
                                  String length, String unit, String quantityUnit, String pieceWeightTon,
                                  String piecesPerBundle, String unitPrice, String remark) {
        return new MaterialImportDTO(
                materialCode, brand, material, category, spec, length, unit, quantityUnit,
                pieceWeightTon, piecesPerBundle, unitPrice, remark,
                com.leo.erp.master.material.web.dto.MaterialRequest.TYPE_PHYSICAL
        );
    }

    private Material dbMaterial(Long id, String code, String brand, String material, String spec, String length,
                                int piecesPerBundle) {
        Material material1 = new Material();
        material1.setId(id);
        material1.setMaterialCode(code);
        material1.setBrand(brand);
        material1.setMaterial(material);
        material1.setCategory("直条");
        material1.setSpec(spec);
        material1.setLength(length);
        material1.setUnit("吨");
        material1.setQuantityUnit("件");
        material1.setPieceWeightTon(new BigDecimal("1.998"));
        material1.setPiecesPerBundle(piecesPerBundle);
        material1.setUnitPrice(BigDecimal.ZERO);
        return material1;
    }

    private static final class RecordingTransactionManager implements PlatformTransactionManager {

        private final List<String> events = new ArrayList<>();

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            String propagation = definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW
                    ? "REQUIRES_NEW"
                    : "REQUIRED";
            String kind = definition.isReadOnly() ? "readOnly" : "write";
            events.add("begin:" + propagation + ":" + kind);
            return new TaggedStatus(kind);
        }

        @Override
        public void commit(TransactionStatus status) {
            events.add("commit:" + ((TaggedStatus) status).kind);
        }

        @Override
        public void rollback(TransactionStatus status) {
            events.add("rollback:" + ((TaggedStatus) status).kind);
        }
    }

    private static final class TaggedStatus extends SimpleTransactionStatus {
        private final String kind;

        private TaggedStatus(String kind) {
            this.kind = kind;
        }
    }
}
