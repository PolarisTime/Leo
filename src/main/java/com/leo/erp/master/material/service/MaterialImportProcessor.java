package com.leo.erp.master.material.service;

import com.leo.erp.common.service.CrudStatusGuard;
import com.leo.erp.common.support.ValidationMessages;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.ProductLengthNormalizer;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.master.material.domain.MaterialSnapshot;
import com.leo.erp.master.material.domain.MaterialTypes;
import com.leo.erp.master.material.domain.entity.Material;
import com.leo.erp.master.material.repository.MaterialRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

@Service
class MaterialImportProcessor {

    /** 实体 status 的写入必须经 CrudStatusGuard（ArchUnit 规则），导入新建同样如此。 */
    private static final CrudStatusGuard<Material> STATUS_GUARD = CrudStatusGuard.forStatusAwareEntities();

    private final MaterialRepository materialRepository;
    private final SnowflakeIdGenerator idGenerator;
    private final MaterialIdentityService identityService;
    private final MaterialHistoryRecorder historyRecorder;
    private final MaterialCategoryGuard categoryGuard;
    private final MaterialLengthGuard lengthGuard;
    private final TransactionTemplate readOnlyTransactionTemplate;
    private final TransactionTemplate rowWriteTransactionTemplate;

    MaterialImportProcessor(MaterialRepository materialRepository,
                            SnowflakeIdGenerator idGenerator,
                            MaterialIdentityService identityService,
                            MaterialHistoryRecorder historyRecorder,
                            MaterialCategoryGuard categoryGuard,
                            MaterialLengthGuard lengthGuard) {
        this(materialRepository, idGenerator, identityService, historyRecorder,
                categoryGuard, lengthGuard, null);
    }

    @Autowired
    MaterialImportProcessor(MaterialRepository materialRepository,
                            SnowflakeIdGenerator idGenerator,
                            MaterialIdentityService identityService,
                            MaterialHistoryRecorder historyRecorder,
                            MaterialCategoryGuard categoryGuard,
                            MaterialLengthGuard lengthGuard,
                            PlatformTransactionManager transactionManager) {
        this.materialRepository = materialRepository;
        this.idGenerator = idGenerator;
        this.identityService = identityService;
        this.historyRecorder = historyRecorder;
        this.categoryGuard = categoryGuard;
        this.lengthGuard = lengthGuard;
        this.readOnlyTransactionTemplate = createTransactionTemplate(
                transactionManager, TransactionDefinition.PROPAGATION_REQUIRED, true);
        // 每行落库走独立事务(REQUIRES_NEW): 单行触发 DB 约束异常时仅回滚该行并释放受损的
        // Hibernate Session / PostgreSQL 事务, 绝不会把整批事务打成 PG 25P02 污染状态。
        this.rowWriteTransactionTemplate = createTransactionTemplate(
                transactionManager, TransactionDefinition.PROPAGATION_REQUIRES_NEW, false);
    }

    ImportSession start(Collection<MaterialIdentityService.Identity> identities) {
        // 一次导入生成一个批次号，用于写入历史并在需要时按批次回滚。
        String batchNo = String.valueOf(idGenerator.nextId());
        return executeReadOnly(() -> new ImportSession(
                identityService.activeIndex(identities),
                new LinkedHashMap<>(),
                false,
                null,
                lengthGuard.loadActiveLengthNames(),
                batchNo
        ));
    }

    /**
     * 批量导入会话启动：循环前一次性预加载身份索引、商品编码映射、启用分类集合与启用定尺集合，
     * 避免逐行触发 N+1 数据库与 Redis 查询。
     */
    ImportSession start(Collection<MaterialIdentityService.Identity> identities,
                        Collection<String> materialCodes,
                        Collection<String> categoryNames) {
        String batchNo = String.valueOf(idGenerator.nextId());
        return executeReadOnly(() -> new ImportSession(
                identityService.activeIndex(identities),
                preloadMaterialsByCode(materialCodes),
                true,
                categoryGuard.findActiveNames(categoryNames),
                lengthGuard.loadActiveLengthNames(),
                batchNo
        ));
    }

    ImportRowResult importRow(ImportSession session, MaterialImportData data, int rowNumber) {
        String providedMaterialCode = normalizeText(data.materialCode());
        Optional<Material> materialByCode = findByMaterialCode(session, providedMaterialCode);
        MaterialIdentityService.Identity identity = identityService.identity(data);
        // 商品编码或身份（品牌、材质、规格、长度）命中已有商品时按更新处理，导入即批量维护主数据。
        Material material = materialByCode.orElse(session.identityIndex().get(identity));
        if (identityService.isExactImportMatch(material, data, materialByCode.isPresent())) {
            return new ImportRowResult(ImportOutcome.SKIPPED, material);
        }

        boolean exists = material != null;
        if (!exists) {
            material = newMaterial();
        }
        MaterialIdentityService.Identity previousIdentity = identityService.identity(material);
        String previousCode = material.getMaterialCode();
        boolean previousDeletedFlag = material.isDeletedFlag();
        MaterialSnapshot before = exists ? MaterialSnapshot.of(material) : null;
        identityService.validateImport(material, identity, session.identityIndex(), rowNumber);
        // 所有可前置的内存/预加载校验都在开启写事务之前完成，减少无效事务开销。
        String resolvedCategory = validateAndResolveCategory(session, material, data);
        material.setDeletedFlag(false);
        applyValidated(material, data, resolvedCategory);

        Material target = material;
        Material persisted;
        try {
            persisted = executeRowWrite(() -> {
                Material saved = materialRepository.save(target);
                Material effective = saved != null ? saved : target;
                historyRecorder.record(effective.getId(), MaterialHistoryRecorder.SOURCE_IMPORT,
                        exists ? MaterialHistoryRecorder.TYPE_UPDATED : MaterialHistoryRecorder.TYPE_CREATED,
                        before, MaterialSnapshot.of(effective), session.batchNo(), null);
                return effective;
            });
        } catch (DataIntegrityViolationException exception) {
            restoreOnFailure(target, exists, before, previousDeletedFlag);
            throw identityService.mapViolation(exception, ErrorCode.VALIDATION_ERROR, rowNumber);
        } catch (RuntimeException exception) {
            restoreOnFailure(target, exists, before, previousDeletedFlag);
            throw exception;
        }
        identityService.registerImport(session.identityIndex(), previousIdentity, identity, persisted);
        registerMaterialCode(session.materialByCodeIndex(), previousCode, persisted);
        return new ImportRowResult(exists ? ImportOutcome.UPDATED : ImportOutcome.CREATED, persisted);
    }

    /**
     * 预览单行导入结果：不落库、不写历史，只返回判定结果与前后字段差异。
     * 为与正式导入行为一致，预览同样按顺序在会话索引中登记工作副本，但不触碰数据库实体。
     */
    MaterialPreview previewRow(ImportSession session, MaterialImportData data, int rowNumber) {
        String providedMaterialCode = normalizeText(data.materialCode());
        Optional<Material> materialByCode = findByMaterialCode(session, providedMaterialCode);
        MaterialIdentityService.Identity identity = identityService.identity(data);
        Material existing = materialByCode.orElse(session.identityIndex().get(identity));
        if (identityService.isExactImportMatch(existing, data, materialByCode.isPresent())) {
            MaterialSnapshot current = MaterialSnapshot.of(existing);
            return new MaterialPreview(ImportOutcome.SKIPPED, current, current, existing.getId());
        }

        boolean exists = existing != null;
        Material working = new Material();
        if (exists) {
            MaterialSnapshot.of(existing).applyTo(working);
        } else {
            working.setId(idGenerator.nextId());
        }
        MaterialIdentityService.Identity previousIdentity = identityService.identity(working);
        String previousCode = working.getMaterialCode();
        identityService.validateImport(working, identity, session.identityIndex(), rowNumber);
        String resolvedCategory = validateAndResolveCategory(session, working, data);
        working.setDeletedFlag(false);
        applyValidated(working, data, resolvedCategory);
        identityService.registerImport(session.identityIndex(), previousIdentity, identity, working);
        registerMaterialCode(session.materialByCodeIndex(), previousCode, working);
        return new MaterialPreview(
                exists ? ImportOutcome.UPDATED : ImportOutcome.CREATED,
                exists ? MaterialSnapshot.of(existing) : null,
                MaterialSnapshot.of(working),
                exists ? existing.getId() : null
        );
    }

    MaterialIdentityService.Identity identity(MaterialImportData data) {
        return identityService.identity(data);
    }

    MaterialIdentityService.Identity identity(String brand, String material, String spec, String length) {
        return identityService.identity(brand, material, spec, length);
    }

    private Map<String, Material> preloadMaterialsByCode(Collection<String> materialCodes) {
        Map<String, Material> index = new LinkedHashMap<>();
        if (materialCodes == null || materialCodes.isEmpty()) {
            return index;
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String code : materialCodes) {
            String trimmed = normalizeText(code);
            if (!trimmed.isEmpty()) {
                normalized.add(trimmed);
            }
        }
        if (normalized.isEmpty()) {
            return index;
        }
        List<Material> loaded = materialRepository.findByMaterialCodeIn(normalized);
        if (loaded != null) {
            for (Material material : loaded) {
                String code = normalizeText(material.getMaterialCode());
                if (!code.isEmpty()) {
                    index.putIfAbsent(code, material);
                }
            }
        }
        return index;
    }

    private Optional<Material> findByMaterialCode(ImportSession session, String providedMaterialCode) {
        if (providedMaterialCode.isBlank()) {
            return Optional.empty();
        }
        Material cached = session.materialByCodeIndex().get(providedMaterialCode);
        if (cached != null) {
            return Optional.of(cached);
        }
        if (session.codesPreloaded()) {
            return Optional.empty();
        }
        Optional<Material> loaded = materialRepository.findByMaterialCode(providedMaterialCode);
        loaded.ifPresent(material -> session.materialByCodeIndex().put(providedMaterialCode, material));
        return loaded;
    }

    private void registerMaterialCode(Map<String, Material> codeIndex, String previousCode, Material material) {
        String normalizedPrevious = normalizeText(previousCode);
        String normalizedCurrent = normalizeText(material.getMaterialCode());
        if (!normalizedPrevious.isEmpty() && !normalizedPrevious.equals(normalizedCurrent)) {
            Material mapped = codeIndex.get(normalizedPrevious);
            if (mapped != null && Objects.equals(mapped.getId(), material.getId())) {
                codeIndex.remove(normalizedPrevious);
            }
        }
        if (!normalizedCurrent.isEmpty()) {
            codeIndex.put(normalizedCurrent, material);
        }
    }

    private Material newMaterial() {
        Material material = new Material();
        material.setId(idGenerator.nextId());
        // 导入新建的商品一律「正常」；导入不提供、也不接受状态列。
        STATUS_GUARD.writeStatus(material, StatusConstants.NORMAL);
        return material;
    }

    private String validateAndResolveCategory(ImportSession session, Material material, MaterialImportData data) {
        // 长度校验与手工保存同一口径；这里是逐行调用, 抛出的 VALIDATION_ERROR 由导入服务
        // 捕获成「该行失败」而不是整体异常(见 MaterialCsvImportService.importRow)。
        lengthGuard.validate(data.materialType(), data.length(), material.getLength(), session.activeLengthNames());
        // 类别校验与手工保存同一口径: 物理商品的类别必须存在于分类主数据,
        // 否则分类上的业务开关(如采购是否需过磅)会因名称拼错而静默失效。
        // 附加费用类不走分类主数据, 其类别固定为常量, 与 MaterialService.applyExpense 一致。
        return data.isExpense()
                ? MaterialTypes.EXPENSE_CATEGORY
                : categoryGuard.requireActive(data.category(), session.activeCategories());
    }

    /**
     * 导入只维护商品属性，<b>不触碰 status</b>：命中已有商品（含已禁用商品）时保持其当前状态，
     * 既不会把禁用商品改回正常，也不会把正常商品改成禁用。
     */
    private void applyValidated(Material material, MaterialImportData data, String resolvedCategory) {
        material.setMaterialCode(resolveMaterialCode(material.getMaterialCode(), material.getId()));
        material.setBrand(data.brand());
        material.setMaterial(data.material());
        material.setCategory(resolvedCategory);
        material.setSpec(data.spec());
        material.setLength(data.isExpense()
                ? data.length()
                : ProductLengthNormalizer.normalizeMaterialLength(resolvedCategory, data.length()));
        material.setUnit(data.unit());
        material.setQuantityUnit(TradeItemCalculator.normalizeQuantityUnit(data.quantityUnit()));
        material.setPieceWeightTon(data.pieceWeightTon());
        material.setPiecesPerBundle(data.piecesPerBundle() == null ? 0 : data.piecesPerBundle());
        material.setUnitPrice(data.unitPrice() == null ? BigDecimal.ZERO : data.unitPrice());
        material.setRemark(data.remark());
        material.setMaterialType(data.isExpense()
                ? MaterialImportData.TYPE_EXPENSE
                : MaterialImportData.TYPE_PHYSICAL);
    }

    private void restoreOnFailure(Material target, boolean exists, MaterialSnapshot before, boolean previousDeletedFlag) {
        if (exists && before != null) {
            before.applyTo(target);
            target.setDeletedFlag(previousDeletedFlag);
        }
    }

    private <T> T executeReadOnly(Supplier<T> action) {
        if (readOnlyTransactionTemplate == null) {
            return action.get();
        }
        return readOnlyTransactionTemplate.execute(status -> action.get());
    }

    private <T> T executeRowWrite(Supplier<T> action) {
        if (rowWriteTransactionTemplate == null) {
            return action.get();
        }
        return rowWriteTransactionTemplate.execute(status -> action.get());
    }

    private static TransactionTemplate createTransactionTemplate(PlatformTransactionManager transactionManager,
                                                                 int propagation,
                                                                 boolean readOnly) {
        if (transactionManager == null) {
            return null;
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(propagation);
        template.setReadOnly(readOnly);
        return template;
    }

    private String resolveMaterialCode(String currentCode, Long materialId) {
        if (currentCode != null && !currentCode.isBlank()) {
            return currentCode.trim();
        }
        if (materialId == null || materialId <= 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, ValidationMessages.SNOWFLAKE_ID_NOT_ASSIGNED);
        }
        return String.valueOf(materialId);
    }

    private String normalizeText(String value) {
        return value == null ? "" : value.trim();
    }

    record ImportSession(Map<MaterialIdentityService.Identity, Material> identityIndex,
                         Map<String, Material> materialByCodeIndex,
                         boolean codesPreloaded,
                         Set<String> activeCategories,
                         Set<String> activeLengthNames,
                         String batchNo) {
    }

    record ImportRowResult(ImportOutcome outcome, Material material) {
    }

    record MaterialPreview(ImportOutcome outcome, MaterialSnapshot before, MaterialSnapshot after, Long materialId) {
    }

    enum ImportOutcome {
        CREATED,
        UPDATED,
        SKIPPED
    }
}
