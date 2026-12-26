package com.leo.erp.master.material.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.ProductLengthNormalizer;
import com.leo.erp.master.material.domain.MaterialTypes;
import com.leo.erp.master.material.domain.MaterialSnapshot;
import com.leo.erp.master.material.domain.entity.Material;
import com.leo.erp.master.material.web.dto.MaterialImportDTO;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Service
public class MaterialSpreadsheetImportService {

    private final MaterialImportProcessor importProcessor;
    private final MaterialDictionaryCache materialDictionaryCache;

    public MaterialSpreadsheetImportService(MaterialImportProcessor importProcessor,
                                            MaterialDictionaryCache materialDictionaryCache) {
        this.importProcessor = importProcessor;
        this.materialDictionaryCache = materialDictionaryCache;
    }

    /**
     * 单行导入轨迹：outcome 为 null 表示该行失败，failReason 记录原因。
     */
    public record ImportRowTrace(int rowNumber, MaterialImportProcessor.ImportOutcome outcome, Material material,
                                 String failReason) {

        public String outcomeName() {
            return outcome == null ? "FAILED" : outcome.name();
        }
    }

    public record SpreadsheetImportResult(
            int totalRows,
            int successCount,
            int createdCount,
            int updatedCount,
            int skippedCount,
            int failCount,
            List<ImportRowTrace> rows
    ) {
    }

    public SpreadsheetImportResult importRows(List<MaterialImportDTO> rows) {
        if (rows == null || rows.isEmpty()) {
            return new SpreadsheetImportResult(0, 0, 0, 0, 0, 0, List.of());
        }
        MaterialImportProcessor.ImportSession session = startSession(rows);

        int createdCount = 0;
        int updatedCount = 0;
        int skippedCount = 0;
        int failCount = 0;
        List<ImportRowTrace> traces = new ArrayList<>(rows.size());
        for (int index = 0; index < rows.size(); index++) {
            int rowNumber = index + 2;
            // 行级失败只记录并跳过，不中断其余行的导入（每行落库走独立事务，避免 PG 25P02 污染后续行）。
            try {
                MaterialImportData importData = toImportData(rows.get(index), rowNumber);
                MaterialImportProcessor.ImportRowResult result = importProcessor.importRow(
                        session,
                        importData,
                        rowNumber
                );
                traces.add(new ImportRowTrace(rowNumber, result.outcome(), result.material(), null));
                switch (result.outcome()) {
                    case CREATED -> createdCount++;
                    case UPDATED -> updatedCount++;
                    case SKIPPED -> skippedCount++;
                }
            } catch (BusinessException exception) {
                failCount++;
                traces.add(new ImportRowTrace(rowNumber, null, null, exception.getMessage()));
            } catch (DataIntegrityViolationException exception) {
                failCount++;
                traces.add(new ImportRowTrace(rowNumber, null, null, "保存失败，请检查该行数据"));
            } catch (DataAccessException exception) {
                failCount++;
                traces.add(new ImportRowTrace(rowNumber, null, null, "保存失败，请检查该行数据"));
            }
        }
        int successCount = createdCount + updatedCount;
        if (successCount > 0) {
            materialDictionaryCache.evictAll();
        }
        return new SpreadsheetImportResult(
                rows.size(), successCount, createdCount, updatedCount, skippedCount, failCount,
                List.copyOf(traces)
        );
    }

    @Transactional(readOnly = true)
    public MaterialImportPreviewResult previewRows(List<MaterialImportDTO> rows) {
        if (rows == null || rows.isEmpty()) {
            return new MaterialImportPreviewResult(0, 0, 0, 0, 0, List.of());
        }
        MaterialImportProcessor.ImportSession session = startSession(rows);

        int createdCount = 0;
        int updatedCount = 0;
        int skippedCount = 0;
        int failCount = 0;
        List<MaterialImportPreviewResult.Row> results = new ArrayList<>(rows.size());
        for (int index = 0; index < rows.size(); index++) {
            int rowNumber = index + 2;
            MaterialImportDTO row = rows.get(index);
            // 预览不落库：失败行同样只记录并继续，保证结果与正式导入一致。
            try {
                MaterialImportData importData = toImportData(row, rowNumber);
                MaterialImportProcessor.MaterialPreview preview =
                        importProcessor.previewRow(session, importData, rowNumber);
                switch (preview.outcome()) {
                    case CREATED -> createdCount++;
                    case UPDATED -> updatedCount++;
                    case SKIPPED -> skippedCount++;
                }
                MaterialSnapshot after = preview.after();
                results.add(new MaterialImportPreviewResult.Row(
                        rowNumber,
                        after == null ? row.materialCode() : after.materialCode(),
                        after == null ? null : after.brand(),
                        after == null ? null : after.material(),
                        after == null ? null : after.spec(),
                        after == null ? null : after.length(),
                        preview.outcome().name(),
                        preview.materialId(),
                        MaterialSnapshot.diff(preview.before(), after),
                        null
                ));
            } catch (BusinessException exception) {
                failCount++;
                results.add(MaterialImportPreviewResult.Row.failed(rowNumber, row.materialCode(), exception.getMessage()));
            } catch (DataIntegrityViolationException exception) {
                failCount++;
                results.add(MaterialImportPreviewResult.Row.failed(rowNumber, row.materialCode(), "保存失败，请检查该行数据"));
            } catch (DataAccessException exception) {
                failCount++;
                results.add(MaterialImportPreviewResult.Row.failed(rowNumber, row.materialCode(), "保存失败，请检查该行数据"));
            }
        }
        return new MaterialImportPreviewResult(
                rows.size(), createdCount, updatedCount, skippedCount, failCount, List.copyOf(results));
    }

    private MaterialImportProcessor.ImportSession startSession(List<MaterialImportDTO> rows) {
        List<MaterialIdentityService.Identity> identities = new ArrayList<>(rows.size());
        List<String> materialCodes = new ArrayList<>();
        List<String> categories = new ArrayList<>();
        for (MaterialImportDTO row : rows) {
            boolean expense = isExpense(row);
            identities.add(importProcessor.identity(
                    expense ? "" : row.brand(),
                    row.material(),
                    expense ? "" : row.spec(),
                    expense ? "" : ProductLengthNormalizer.normalizeMaterialLength(
                            row.category(), row.length())
            ));
            if (row.materialCode() != null && !row.materialCode().isBlank()) {
                materialCodes.add(row.materialCode());
            }
            if (!expense && row.category() != null && !row.category().isBlank()) {
                categories.add(row.category());
            }
        }
        return importProcessor.start(identities, materialCodes, categories);
    }

    private boolean isExpense(MaterialImportDTO row) {
        return MaterialImportData.TYPE_EXPENSE.equals(
                row.materialType() == null ? "" : row.materialType().trim());
    }

    private MaterialImportData toImportData(MaterialImportDTO row, int rowNumber) {
        boolean expense = MaterialImportData.TYPE_EXPENSE.equals(
                row.materialType() == null ? "" : row.materialType().trim());
        return new MaterialImportData(
                row.materialCode(),
                expense ? "" : row.brand(),
                row.material(),
                expense ? MaterialTypes.EXPENSE_CATEGORY : row.category(),
                expense ? "" : row.spec(),
                expense ? "" : ProductLengthNormalizer.normalizeMaterialLength(
                        row.category(), row.length()),
                row.unit(),
                row.quantityUnit(),
                expense ? java.math.BigDecimal.ZERO : parseBigDecimalOrZero(row.pieceWeightTon(), rowNumber, "件重(吨)"),
                expense ? 0 : parseIntegerOrZero(row.piecesPerBundle(), rowNumber, "每件支数"),
                parseBigDecimalOrZero(row.unitPrice(), rowNumber, "单价"),
                row.remark(),
                expense ? MaterialImportData.TYPE_EXPENSE : MaterialImportData.TYPE_PHYSICAL
        );
    }

    private BigDecimal parseBigDecimalOrZero(String value, int rowNumber, String label) {
        if (value == null || value.isBlank()) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException exception) {
            throw invalidNumber(rowNumber, label);
        }
    }

    private int parseIntegerOrZero(String value, int rowNumber, String label) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException exception) {
            throw invalidNumber(rowNumber, label);
        }
    }

    private BusinessException invalidNumber(int rowNumber, String label) {
        return new BusinessException(
                ErrorCode.VALIDATION_ERROR,
                "第" + rowNumber + "行【" + label + "】格式不正确"
        );
    }
}
