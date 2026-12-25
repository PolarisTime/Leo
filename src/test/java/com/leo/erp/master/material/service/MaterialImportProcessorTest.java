package com.leo.erp.master.material.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.master.material.domain.entity.Material;
import com.leo.erp.master.material.repository.MaterialRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.anyString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MaterialImportProcessor 导入行判定测试（包级可见，须同包）：
 * 身份命中更新（UPSERT）、精确匹配跳过、编码命中更新、身份变更守卫、
 * 新建编码生成、文件内同身份合并、身份 trim 归一化。
 */
@ExtendWith(MockitoExtension.class)
class MaterialImportProcessorTest {

    @Mock
    private MaterialRepository materialRepository;
    @Mock
    private MaterialHistoryRecorder historyRecorder;

    @Mock
    private MaterialCategoryGuard categoryGuard;

    private MaterialImportProcessor processor;

    @BeforeEach
    void setUp() {
        MaterialIdentityService identityService = new MaterialIdentityService(materialRepository);
        lenient().when(categoryGuard.requireActive(anyString()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(categoryGuard.requireActive(anyString(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        processor = new MaterialImportProcessor(
                materialRepository, new SnowflakeIdGenerator(1), identityService, historyRecorder,
                categoryGuard, new MaterialLengthGuard(TestLengthSpecCatalog.empty()));
    }

    @Test
    void identityHitWithDifferentFieldsShouldUpdateExisting() {
        Material existing = dbMaterial(100L, "100", "中天", "HRB400E", "12", "9米", 1);
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of(existing));

        MaterialImportProcessor.ImportSession session = startSession("中天", "HRB400E", "12", "9米");
        MaterialImportProcessor.ImportRowResult result = processor.importRow(
                session, importData(null, "中天", "HRB400E", "12", "9米", 250), 2);

        assertThat(result.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.UPDATED);
        assertThat(result.material().getId()).isEqualTo(100L);
        assertThat(result.material().getPiecesPerBundle()).isEqualTo(250);
        verify(materialRepository).save(any(Material.class));
    }

    @Test
    void importHitOnDisabledMaterial_keepsDisabledStatus() {
        // 导入只维护商品属性，不得把已禁用商品改回「正常」；禁用只能由启停接口变更
        Material existing = dbMaterial(100L, "100", "中天", "HRB400E", "12", "9米", 1);
        existing.setStatus(StatusConstants.DISABLED);
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of(existing));

        MaterialImportProcessor.ImportSession session = startSession("中天", "HRB400E", "12", "9米");
        MaterialImportProcessor.ImportRowResult result = processor.importRow(
                session, importData(null, "中天", "HRB400E", "12", "9米", 250), 2);

        assertThat(result.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.UPDATED);
        assertThat(result.material().getStatus()).isEqualTo(StatusConstants.DISABLED);
    }

    @Test
    void importNewMaterial_createsAsNormal() {
        // 导入不接受状态列，新建商品一律「正常」，不会因导入产生禁用商品
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of());

        MaterialImportProcessor.ImportSession session = startSession("新品牌", "HRB400", "8", "9米");
        MaterialImportProcessor.ImportRowResult result = processor.importRow(
                session, importData(null, "新品牌", "HRB400", "8", "9米", 100), 2);

        assertThat(result.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.CREATED);
        assertThat(result.material().getStatus()).isEqualTo(StatusConstants.NORMAL);
    }

    @Test
    void identityHitShouldIgnoreSurroundingWhitespace() {
        Material existing = dbMaterial(100L, "100", "中天", "HRB400E", "12", "9米", 1);
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of(existing));

        MaterialImportProcessor.ImportSession session = startSession("中天", "HRB400E", "12", "9米");
        MaterialImportProcessor.ImportRowResult result = processor.importRow(
                session, importData(null, " 中天 ", "HRB400E", " 12 ", "9米", 250), 2);

        assertThat(result.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.UPDATED);
        assertThat(result.material().getId()).isEqualTo(100L);
    }

    @Test
    void exactMatchShouldSkipWithoutSave() {
        Material existing = dbMaterial(100L, "100", "中天", "HRB400E", "12", "9米", 1);
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of(existing));

        MaterialImportProcessor.ImportSession session = startSession("中天", "HRB400E", "12", "9米");
        MaterialImportProcessor.ImportRowResult result = processor.importRow(
                session, importData(null, "中天", "HRB400E", "12", "9米", 1), 2);

        assertThat(result.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.SKIPPED);
        verify(materialRepository, never()).save(any(Material.class));
    }

    @Test
    void materialCodeHitShouldUpdateExisting() {
        Material existing = dbMaterial(100L, "CODE-1", "中天", "HRB400E", "12", "9米", 1);
        when(materialRepository.findByMaterialCode("CODE-1")).thenReturn(Optional.of(existing));

        MaterialImportProcessor.ImportSession session = processor.start(List.of());
        MaterialImportProcessor.ImportRowResult result = processor.importRow(
                session, importData("CODE-1", "中天", "HRB400E", "12", "9米", 250), 2);

        assertThat(result.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.UPDATED);
        assertThat(result.material().getId()).isEqualTo(100L);
        assertThat(result.material().getMaterialCode()).isEqualTo("CODE-1");
    }

    @Test
    void identityChangeToOccupiedIdentityShouldFailByRow() {
        Material source = dbMaterial(100L, "A", "万泰", "HRB500E", "20", "9米", 1);
        Material occupier = dbMaterial(200L, "B", "中天", "HRB400E", "12", "9米", 1);
        when(materialRepository.findByMaterialCode("A")).thenReturn(Optional.of(source));
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of(source, occupier));

        MaterialImportProcessor.ImportSession session = processor.start(List.of(
                new MaterialIdentityService.Identity("万泰", "HRB500E", "20", "9米"),
                new MaterialIdentityService.Identity("中天", "HRB400E", "12", "9米")));
        MaterialImportData data = importData("A", "中天", "HRB400E", "12", "9米", 250);

        assertThatThrownBy(() -> processor.importRow(session, data, 5))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("第5行")
                .hasMessageContaining("B");
        verify(materialRepository, never()).save(any(Material.class));
    }

    @Test
    void newIdentityShouldCreateWithGeneratedCode() {
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of());

        MaterialImportProcessor.ImportSession session = startSession("新品牌", "HRB400", "8", "9米");
        MaterialImportProcessor.ImportRowResult result = processor.importRow(
                session, importData(null, "新品牌", "HRB400", "8", "9米", 100), 2);

        assertThat(result.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.CREATED);
        assertThat(result.material().getId()).isNotNull().isPositive();
        assertThat(result.material().getMaterialCode()).isEqualTo(String.valueOf(result.material().getId()));
    }

    @Test
    void duplicateIdentityRowsInFileShouldMergeIntoOneMaterial() {
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of());

        MaterialImportProcessor.ImportSession session = startSession("新品牌", "HRB400", "8", "9米");
        MaterialImportProcessor.ImportRowResult first = processor.importRow(
                session, importData(null, "新品牌", "HRB400", "8", "9米", 100), 2);
        MaterialImportProcessor.ImportRowResult second = processor.importRow(
                session, importData(null, "新品牌", "HRB400", "8", "9米", 120), 3);

        assertThat(first.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.CREATED);
        assertThat(second.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.UPDATED);
        assertThat(second.material().getId()).isEqualTo(first.material().getId());
        assertThat(second.material().getPiecesPerBundle()).isEqualTo(120);
        verify(materialRepository, times(2)).save(any(Material.class));
    }

    @Test
    void previewNewIdentityShouldNotPersistOrRecordHistory() {
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of());

        MaterialImportProcessor.ImportSession session = startSession("新品牌", "HRB400", "8", "9米");
        MaterialImportProcessor.MaterialPreview preview = processor.previewRow(
                session, importData(null, "新品牌", "HRB400", "8", "9米", 100), 2);

        assertThat(preview.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.CREATED);
        assertThat(preview.before()).isNull();
        assertThat(preview.after()).isNotNull();
        assertThat(preview.after().brand()).isEqualTo("新品牌");
        assertThat(preview.materialId()).isNull();
        verify(materialRepository, never()).save(any(Material.class));
        verify(historyRecorder, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void previewExactMatchShouldSkip() {
        Material existing = dbMaterial(100L, "100", "中天", "HRB400E", "12", "9米", 1);
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of(existing));

        MaterialImportProcessor.ImportSession session = startSession("中天", "HRB400E", "12", "9米");
        MaterialImportProcessor.MaterialPreview preview = processor.previewRow(
                session, importData(null, "中天", "HRB400E", "12", "9米", 1), 2);

        assertThat(preview.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.SKIPPED);
        assertThat(preview.materialId()).isEqualTo(100L);
        verify(materialRepository, never()).save(any(Material.class));
    }

    @Test
    void previewIdentityHitShouldReturnUpdatedDiffWithoutSaving() {
        Material existing = dbMaterial(100L, "100", "中天", "HRB400E", "12", "9米", 1);
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of(existing));

        MaterialImportProcessor.ImportSession session = startSession("中天", "HRB400E", "12", "9米");
        MaterialImportProcessor.MaterialPreview preview = processor.previewRow(
                session, importData(null, "中天", "HRB400E", "12", "9米", 250), 2);

        assertThat(preview.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.UPDATED);
        assertThat(preview.before().piecesPerBundle()).isEqualTo(1);
        assertThat(preview.after().piecesPerBundle()).isEqualTo(250);
        assertThat(preview.materialId()).isEqualTo(100L);
        verify(materialRepository, never()).save(any(Material.class));
        verify(historyRecorder, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void importRowWithLengthMissingFromMasterDataFailsForThatRow() {
        MaterialImportProcessor seeded = processorWithCatalog(TestLengthSpecCatalog.of("9米", "12米"));
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of());

        MaterialImportProcessor.ImportSession session = seeded.start(List.of(
                new MaterialIdentityService.Identity("新品牌", "HRB400", "8", "10米")));

        assertThatThrownBy(() -> seeded.importRow(
                session, importData(null, "新品牌", "HRB400", "8", "10米", 100), 3))
                .isInstanceOf(BusinessException.class)
                .satisfies(exception -> assertThat(((BusinessException) exception).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_ERROR))
                .hasMessage("长度「10米」不在定尺主数据中，请先在定尺加价维护中添加");
        verify(materialRepository, never()).save(any(Material.class));
    }

    @Test
    void importRowAllowsDashLength() {
        MaterialImportProcessor seeded = processorWithCatalog(TestLengthSpecCatalog.of("9米", "12米"));
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of());

        MaterialImportProcessor.ImportSession session = seeded.start(List.of(
                new MaterialIdentityService.Identity("新品牌", "HRB400", "8", "-")));
        MaterialImportProcessor.ImportRowResult result = seeded.importRow(
                session, importData(null, "新品牌", "HRB400", "8", "-", 100), 2);

        assertThat(result.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.CREATED);
        assertThat(result.material().getLength()).isEqualTo("-");
    }

    @Test
    void importRowKeepsExistingLengthEvenWhenLengthNoLongerInMasterData() {
        // 定尺被禁用后老数据必须仍可维护: 长度未改动时跳过校验
        MaterialImportProcessor seeded = processorWithCatalog(TestLengthSpecCatalog.of("9米", "12米"));
        Material existing = dbMaterial(100L, "100", "中天", "HRB400E", "12", "8米", 1);
        when(materialRepository.findActiveIdentityCandidates(anyCollection(), anyCollection(), anyCollection()))
                .thenReturn(List.of(existing));

        MaterialImportProcessor.ImportSession session = seeded.start(List.of(
                new MaterialIdentityService.Identity("中天", "HRB400E", "12", "8米")));
        MaterialImportProcessor.ImportRowResult result = seeded.importRow(
                session, importData(null, "中天", "HRB400E", "12", "8米", 250), 2);

        assertThat(result.outcome()).isEqualTo(MaterialImportProcessor.ImportOutcome.UPDATED);
        assertThat(result.material().getLength()).isEqualTo("8米");
    }

    private MaterialImportProcessor processorWithCatalog(TestLengthSpecCatalog catalog) {
        MaterialIdentityService identityService = new MaterialIdentityService(materialRepository);
        return new MaterialImportProcessor(materialRepository, new SnowflakeIdGenerator(1), identityService,
                historyRecorder, categoryGuard, new MaterialLengthGuard(catalog));
    }

    private MaterialImportProcessor.ImportSession startSession(String brand, String material, String spec, String length) {
        return processor.start(List.of(new MaterialIdentityService.Identity(brand, material, spec, length)));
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

    private MaterialImportData importData(String code, String brand, String material, String spec, String length,
                                          Integer piecesPerBundle) {
        return new MaterialImportData(
                code, brand, material, "直条", spec, length, "吨", "件",
                new BigDecimal("1.998"), piecesPerBundle, BigDecimal.ZERO, null,
                MaterialImportData.TYPE_PHYSICAL
        );
    }
}
