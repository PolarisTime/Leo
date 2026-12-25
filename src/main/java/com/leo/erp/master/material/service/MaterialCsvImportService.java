package com.leo.erp.master.material.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.master.material.domain.MaterialSnapshot;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class MaterialCsvImportService {

    private final MaterialCsvFileReader fileReader;
    private final MaterialCsvRowMapper rowMapper;
    private final MaterialImportProcessor importProcessor;
    private final MaterialDictionaryCache materialDictionaryCache;

    public MaterialCsvImportService(MaterialCsvFileReader fileReader,
                                    MaterialCsvRowMapper rowMapper,
                                    MaterialImportProcessor importProcessor,
                                    MaterialDictionaryCache materialDictionaryCache) {
        this.fileReader = fileReader;
        this.rowMapper = rowMapper;
        this.importProcessor = importProcessor;
        this.materialDictionaryCache = materialDictionaryCache;
    }

    public MaterialCsvImportResult importBytes(byte[] raw) throws IOException {
        MaterialCsvFileReader.CsvTable table = fileReader.read(raw);
        MaterialImportProcessor.ImportSession session = startSession(table);
        ImportCounters counters = new ImportCounters();
        List<MaterialCsvImportResult.Failure> failures = new ArrayList<>();
        List<MaterialCsvImportResult.RowTrace> rows = new ArrayList<>();

        for (int index = 1; index < table.rows().size(); index++) {
            List<String> row = table.rows().get(index);
            if (rowMapper.isBlank(row)) {
                continue;
            }
            counters.incrementTotal();
            importRow(session, table.headerIndexes(), row, index + 1, counters, failures, rows);
        }

        // 导入会新增/更新物料主数据，字典缓存必须在事务提交后失效
        if (counters.successCount() > 0) {
            materialDictionaryCache.evictAll();
        }
        return counters.toResult(failures, rows);
    }

    @Transactional(readOnly = true)
    public MaterialImportPreviewResult previewBytes(byte[] raw) throws IOException {
        MaterialCsvFileReader.CsvTable table = fileReader.read(raw);
        MaterialImportProcessor.ImportSession session = startSession(table);
        int totalRows = 0;
        int createdCount = 0;
        int updatedCount = 0;
        int skippedCount = 0;
        int failCount = 0;
        List<MaterialImportPreviewResult.Row> results = new ArrayList<>();

        for (int index = 1; index < table.rows().size(); index++) {
            List<String> row = table.rows().get(index);
            if (rowMapper.isBlank(row)) {
                continue;
            }
            totalRows++;
            int rowNumber = index + 1;
            String materialCode = rowMapper.materialCode(row, table.headerIndexes());
            // 预览不落库：失败行同样只记录并继续，保证结果与正式导入一致。
            try {
                MaterialImportData data = rowMapper.toImportData(row, table.headerIndexes(), rowNumber);
                MaterialImportProcessor.MaterialPreview preview =
                        importProcessor.previewRow(session, data, rowNumber);
                switch (preview.outcome()) {
                    case CREATED -> createdCount++;
                    case UPDATED -> updatedCount++;
                    case SKIPPED -> skippedCount++;
                }
                MaterialSnapshot after = preview.after();
                results.add(new MaterialImportPreviewResult.Row(
                        rowNumber,
                        after == null ? materialCode : after.materialCode(),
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
                results.add(MaterialImportPreviewResult.Row.failed(rowNumber, materialCode, exception.getMessage()));
            } catch (DataIntegrityViolationException exception) {
                failCount++;
                results.add(MaterialImportPreviewResult.Row.failed(rowNumber, materialCode, "保存失败，请检查该行数据"));
            } catch (DataAccessException exception) {
                failCount++;
                results.add(MaterialImportPreviewResult.Row.failed(rowNumber, materialCode, "保存失败，请检查该行数据"));
            }
        }
        return new MaterialImportPreviewResult(
                totalRows, createdCount, updatedCount, skippedCount, failCount, List.copyOf(results));
    }

    private void importRow(MaterialImportProcessor.ImportSession session,
                           Map<String, Integer> headerIndexes,
                           List<String> row,
                           int rowNumber,
                           ImportCounters counters,
                           List<MaterialCsvImportResult.Failure> failures,
                           List<MaterialCsvImportResult.RowTrace> rows) {
        String materialCode = rowMapper.materialCode(row, headerIndexes);
        try {
            MaterialImportData data = rowMapper.toImportData(row, headerIndexes, rowNumber);
            MaterialImportProcessor.ImportRowResult result = importProcessor.importRow(session, data, rowNumber);
            counters.increment(result.outcome());
            rows.add(new MaterialCsvImportResult.RowTrace(
                    rowNumber, safe(data.materialCode()), data.brand(), data.material(),
                    data.spec(), data.length(), result.outcome().name(), null));
        } catch (BusinessException exception) {
            failures.add(failure(rowNumber, materialCode, exception.getMessage()));
            rows.add(MaterialCsvImportResult.RowTrace.failed(rowNumber, materialCode, exception.getMessage()));
        } catch (DataIntegrityViolationException exception) {
            failures.add(failure(rowNumber, materialCode, "保存失败，请检查该行数据"));
            rows.add(MaterialCsvImportResult.RowTrace.failed(rowNumber, materialCode, "保存失败，请检查该行数据"));
        } catch (DataAccessException exception) {
            failures.add(failure(rowNumber, materialCode, "保存失败，请检查该行数据"));
            rows.add(MaterialCsvImportResult.RowTrace.failed(rowNumber, materialCode, "保存失败，请检查该行数据"));
        }
    }

    private MaterialImportProcessor.ImportSession startSession(MaterialCsvFileReader.CsvTable table) {
        List<MaterialIdentityService.Identity> identities = new ArrayList<>();
        List<String> materialCodes = new ArrayList<>();
        List<String> categories = new ArrayList<>();
        for (int index = 1; index < table.rows().size(); index++) {
            List<String> row = table.rows().get(index);
            if (rowMapper.isBlank(row)) {
                continue;
            }
            String materialCode = rowMapper.materialCode(row, table.headerIndexes());
            if (materialCode != null && !materialCode.isBlank()) {
                materialCodes.add(materialCode);
            }
            String category = rowMapper.category(row, table.headerIndexes());
            if (category != null && !category.isBlank()) {
                categories.add(category);
            }
            try {
                identities.add(rowMapper.toIdentity(row, table.headerIndexes(), index + 1));
            } catch (BusinessException ignored) {
                // 无效行由正式导入循环生成行级失败记录。
            }
        }
        return importProcessor.start(identities, materialCodes, categories);
    }

    private MaterialCsvImportResult.Failure failure(int rowNumber, String materialCode, String reason) {
        return new MaterialCsvImportResult.Failure(rowNumber, safe(materialCode), reason);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private static final class ImportCounters {

        private int totalRows;
        private int createdCount;
        private int updatedCount;
        private int skippedCount;

        void incrementTotal() {
            totalRows++;
        }

        void increment(MaterialImportProcessor.ImportOutcome outcome) {
            switch (outcome) {
                case CREATED -> createdCount++;
                case UPDATED -> updatedCount++;
                case SKIPPED -> skippedCount++;
            }
        }

        int successCount() {
            return createdCount + updatedCount;
        }

        MaterialCsvImportResult toResult(List<MaterialCsvImportResult.Failure> failures,
                                         List<MaterialCsvImportResult.RowTrace> rows) {
            return new MaterialCsvImportResult(
                    totalRows,
                    successCount(),
                    createdCount,
                    updatedCount,
                    skippedCount,
                    failures.size(),
                    List.copyOf(failures),
                    List.copyOf(rows)
            );
        }
    }
}
