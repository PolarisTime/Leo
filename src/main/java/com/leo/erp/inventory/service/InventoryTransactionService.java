package com.leo.erp.inventory.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.inventory.api.InventoryTransactionCommand;
import com.leo.erp.inventory.api.InventoryTransactionInput;
import com.leo.erp.inventory.api.InventoryTransactionType;
import com.leo.erp.inventory.domain.entity.InventoryTransaction;
import com.leo.erp.inventory.repository.InventoryBalanceSnapshotRepository;
import com.leo.erp.inventory.repository.InventoryTransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 库存事务记账服务。
 *
 * <p>成本采用移动加权平均：出库/退货入账前读取 (material, warehouse) 当前余额
 * （{@code Σ signed qty} / {@code Σ signed amount}）得到单位成本；
 * 无存量时用来源单价兜底。
 *
 * <p>业务侧不允许负库存：常规出库类事务在持锁内校验可用量，不足即拒绝整单并回滚；
 * 期初回填补记历史单据时豁免该校验（见 {@link #recordBackfill}）。
 *
 * <p>幂等：同一来源明细同一事务类型在未删除状态下只记一次。反审核/删除软删事务。
 * 记账在同一事务内完成，读取余额前先取 {@code inv:backfill} 共享咨询锁（与余额重建/期初回填的
 * 排他锁互斥），再对库存维度取事务级咨询锁防并发。
 */
@Service
public class InventoryTransactionService implements InventoryTransactionCommand {

    private static final Logger log = LoggerFactory.getLogger(InventoryTransactionService.class);
    private static final int COST_SCALE = 2;

    private final InventoryTransactionRepository repository;
    private final SnowflakeIdGenerator idGenerator;
    private final InventoryTransactionLockService lockService;
    private final InventoryBalanceReader balanceReader;
    private final InventoryBalanceSnapshotRepository snapshotRepository;

    public InventoryTransactionService(InventoryTransactionRepository repository,
                                       SnowflakeIdGenerator idGenerator,
                                       InventoryTransactionLockService lockService,
                                       InventoryBalanceReader balanceReader,
                                       InventoryBalanceSnapshotRepository snapshotRepository) {
        this.repository = repository;
        this.idGenerator = idGenerator;
        this.lockService = lockService;
        this.balanceReader = balanceReader;
        this.snapshotRepository = snapshotRepository;
    }

    @Override
    @Transactional
    public void recordPurchaseIn(InventoryTransactionInput input) {
        record(input, InventoryTransactionType.PURCHASE_IN, true);
    }

    @Override
    @Transactional
    public void recordSalesOut(InventoryTransactionInput input) {
        record(input, InventoryTransactionType.SALES_OUT, true);
    }

    @Override
    @Transactional
    public void recordSalesReturnIn(InventoryTransactionInput input) {
        record(input, InventoryTransactionType.SALES_RETURN_IN, true);
    }

    @Override
    @Transactional
    public void recordBackfill(InventoryTransactionInput input, InventoryTransactionType type) {
        record(input, type, false);
    }

    @Override
    @Transactional
    public void softDeleteBySource(String sourceDocumentType, Long sourceDocumentId) {
        if (sourceDocumentType == null || sourceDocumentId == null) {
            return;
        }
        List<InventoryTransaction> active = repository
                .findBySourceDocumentTypeAndSourceDocumentIdAndDeletedFlagFalse(sourceDocumentType, sourceDocumentId);
        if (active.isEmpty()) {
            return;
        }
        // 与记账共用加锁协议：先取 inv:backfill 共享锁（与余额重建互斥），
        // 再按 (materialId, warehouseId) 升序锁定待回补维度，
        // 校验正向入库回退不会导致负库存后，在同一事务内反向更新快照，保证软删与快照守恒。
        lockService.lockBackfillSharedTxScoped();
        lockService.lockAll(active.stream()
                .filter(transaction -> transaction.getMaterialId() != null)
                .map(transaction -> new InventoryTransactionLockService.Dimension(
                        transaction.getMaterialId(), transaction.getWarehouseId()))
                .toList());
        assertReversalWillNotDriveBalanceNegative(active);
        for (InventoryTransaction transaction : active) {
            reverseSnapshot(transaction);
            transaction.setDeletedFlag(true);
        }
        repository.saveAll(active);
        repository.flush();
    }

    /**
     * 正向入库回退（采购入库/销售退货反审核）前的可用量守恒校验：
     * 必须在持有维度咨询锁后、修改任何快照之前执行。同一单据内同一 (materialId, warehouseId)
     * 维度的多条正向入库行按累计扣减量合并校验，防止库存被扣成负数并破坏移动加权平均成本。
     */
    private void assertReversalWillNotDriveBalanceNegative(List<InventoryTransaction> active) {
        Map<InventoryTransactionLockService.Dimension, Long> requiredByDimension = new LinkedHashMap<>();
        Map<InventoryTransactionLockService.Dimension, InventoryTransaction> sampleByDimension = new HashMap<>();
        for (InventoryTransaction transaction : active) {
            if (transaction.getMaterialId() == null
                    || transaction.getDirection() == null
                    || transaction.getDirection() <= 0
                    || transaction.getQuantity() == null
                    || transaction.getQuantity() <= 0) {
                continue;
            }
            InventoryTransactionLockService.Dimension dimension =
                    new InventoryTransactionLockService.Dimension(
                            transaction.getMaterialId(), transaction.getWarehouseId());
            requiredByDimension.merge(dimension, transaction.getQuantity().longValue(), Long::sum);
            sampleByDimension.putIfAbsent(dimension, transaction);
        }
        for (Map.Entry<InventoryTransactionLockService.Dimension, Long> entry : requiredByDimension.entrySet()) {
            InventoryTransactionLockService.Dimension dimension = entry.getKey();
            long requiredQty = entry.getValue();
            InventoryBalanceTotals balance = balanceReader.currentBalance(
                    dimension.materialId(), dimension.warehouseId());
            long available = balance == null ? 0L : balance.quantity();
            if (available < requiredQty) {
                InventoryTransaction sample = sampleByDimension.get(dimension);
                String material = sample != null && sample.getMaterialCode() != null
                        ? sample.getMaterialCode()
                        : String.valueOf(dimension.materialId());
                String warehouseName = sample == null || sample.getWarehouseName() == null
                        ? "未指定"
                        : sample.getWarehouseName();
                throw new BusinessException(
                        ErrorCode.BUSINESS_ERROR,
                        "库存不足，无法撤销入库：物料 " + material
                                + " 在仓库「" + warehouseName + "」当前可用 "
                                + Math.max(available, 0) + " 件，本次需回退 " + requiredQty + " 件"
                );
            }
        }
    }

    /**
     * 软删时将账本行以负增量回补到快照，保持 Σ账本 == 快照。
     */
    private void reverseSnapshot(InventoryTransaction transaction) {
        if (transaction.getMaterialId() == null
                || transaction.getDirection() == null
                || transaction.getQuantity() == null
                || transaction.getAmount() == null) {
            return;
        }
        int quantityDelta = -transaction.getDirection() * transaction.getQuantity();
        snapshotRepository.applyDelta(
                transaction.getMaterialId(),
                transaction.getWarehouseId(),
                transaction.getMaterialCode(),
                transaction.getWarehouseName(),
                transaction.getBatchNo(),
                quantityDelta,
                transaction.getAmount().negate());
    }

    private void record(InventoryTransactionInput input,
                        InventoryTransactionType type,
                        boolean enforceAvailability) {
        if (input == null || input.lines() == null || input.lines().isEmpty()) {
            return;
        }
        List<InventoryTransactionInput.Line> lines = input.lines().stream()
                .filter(Objects::nonNull)
                .sorted(Comparator
                        .comparing((InventoryTransactionInput.Line line) -> sortKey(line.materialId()))
                        .thenComparing(line -> sortKey(resolveWarehouseId(line, input))))
                .toList();
        // 统一锁顺序：先取 inv:backfill 共享锁（与余额重建/期初回填的排他锁互斥），
        // 再按 (materialId, warehouseId) 升序一次性获取本单全部维度锁，
        // 与期初回填的批次加锁协议一致，避免 AB-BA 死锁。
        lockService.lockBackfillSharedTxScoped();
        lockService.lockAll(lines.stream()
                .filter(line -> line.materialId() != null && line.quantity() > 0)
                .map(line -> new InventoryTransactionLockService.Dimension(
                        line.materialId(), resolveWarehouseId(line, input)))
                .toList());
        for (InventoryTransactionInput.Line line : lines) {
            if (line.materialId() == null || line.quantity() <= 0) {
                log.warn("跳过非法库存明细行: materialId={}, quantity={}", line.materialId(), line.quantity());
                continue;
            }
            if (repository.existsBySourceDocumentTypeAndSourceItemIdAndTransactionTypeAndDeletedFlagFalse(
                    input.sourceDocumentType(), line.sourceItemId(), type.name())) {
                continue;
            }
            Long warehouseId = resolveWarehouseId(line, input);
            String warehouseName = line.warehouseName() != null
                    ? line.warehouseName()
                    : input.defaultWarehouseName();
            InventoryBalanceTotals balance = type == InventoryTransactionType.PURCHASE_IN
                    ? InventoryBalanceTotals.EMPTY
                    : balanceReader.currentBalance(line.materialId(), warehouseId);
            if (enforceAvailability) {
                assertAvailableForOutbound(type, line, warehouseName, balance);
            }
            BigDecimal unitCost = resolveUnitCost(type, line, warehouseId, balance);
            BigDecimal amount = resolveAmount(type, line, balance, unitCost);
            repository.save(buildTransaction(input, type, line, warehouseId, warehouseName, unitCost, amount));
            repository.flush();
            // 与账本同事务、同维度锁内增量维护余额快照：+direction*quantity、+带符号金额。
            snapshotRepository.applyDelta(
                    line.materialId(),
                    warehouseId,
                    line.materialCode(),
                    warehouseName,
                    line.batchNo(),
                    type.direction() * line.quantity(),
                    amount);
        }
    }

    /**
     * 出库类事务的可用量校验：业务侧不允许负库存，可用量不足即拒绝整单（事务回滚）。
     *
     * <p>必须在持有 (materialId, warehouseId) 咨询锁的事务内调用，且逐行处理、逐行更新快照，
     * 因此同一单据内同一维度的多行会累计扣减后再校验，不会互相绕过。
     */
    private void assertAvailableForOutbound(InventoryTransactionType type,
                                            InventoryTransactionInput.Line line,
                                            String warehouseName,
                                            InventoryBalanceTotals balance) {
        if (!isOutbound(type)) {
            return;
        }
        long available = balance.quantity();
        if (available < line.quantity()) {
            String material = line.materialCode() != null
                    ? line.materialCode()
                    : String.valueOf(line.materialId());
            throw new BusinessException(
                    ErrorCode.BUSINESS_ERROR,
                    "库存不足，无法出库：物料 " + material
                            + " 在仓库「" + (warehouseName == null ? "未指定" : warehouseName) + "」当前可用 "
                            + Math.max(available, 0) + " 件，本次需出库 " + line.quantity() + " 件"
            );
        }
    }

    /** 减少库存的事务类型；TRANSFER/COUNT_ADJUST 方向不固定，不参与可用量校验。 */
    private static boolean isOutbound(InventoryTransactionType type) {
        return type == InventoryTransactionType.SALES_OUT
                || type == InventoryTransactionType.PURCHASE_RETURN_OUT;
    }

    private static Long resolveWarehouseId(InventoryTransactionInput.Line line, InventoryTransactionInput input) {
        return line.warehouseId() != null ? line.warehouseId() : input.defaultWarehouseId();
    }

    private InventoryTransaction buildTransaction(InventoryTransactionInput input,
                                                  InventoryTransactionType type,
                                                  InventoryTransactionInput.Line line,
                                                  Long warehouseId,
                                                  String warehouseName,
                                                  BigDecimal unitCost,
                                                  BigDecimal amount) {
        InventoryTransaction entity = new InventoryTransaction();
        long id = idGenerator.nextId();
        entity.setId(id);
        entity.setTransactionNo(String.valueOf(id));
        entity.setTransactionType(type.name());
        entity.setMaterialId(line.materialId());
        entity.setMaterialCode(line.materialCode());
        entity.setWarehouseId(warehouseId);
        entity.setWarehouseName(warehouseName);
        entity.setBatchNo(line.batchNo());
        entity.setDirection(type.direction());
        entity.setQuantity(line.quantity());
        entity.setQuantityUnit(line.quantityUnit());
        entity.setUnitCost(unitCost);
        entity.setAmount(amount);
        entity.setSourceDocumentType(input.sourceDocumentType());
        entity.setSourceDocumentId(input.sourceDocumentId());
        entity.setSourceDocumentNo(input.sourceDocumentNo());
        entity.setSourceItemId(line.sourceItemId());
        entity.setOccurredAt(input.occurredAt());
        return entity;
    }

    /**
     * 计算本次带符号金额。
     *
     * <p>移动加权成本按 2 位舍入，出库把某 (material, warehouse) 维度数量恰好清零时，
     * {@code 单价 * 数量} 与快照剩余金额往往差出 1 分以内的残值。此处对「恰好清零」的销售出库
     * 做残值修正：金额直接取当前维度余额金额的相反数，使数量与金额同时归零，
     * 账本 Σamount 与快照严格守恒，不再长期挂残值。
     */
    private BigDecimal resolveAmount(InventoryTransactionType type,
                                     InventoryTransactionInput.Line line,
                                     InventoryBalanceTotals balance,
                                     BigDecimal unitCost) {
        if (type == InventoryTransactionType.SALES_OUT
                && balance.quantity() > 0
                && balance.quantity() == line.quantity()) {
            return balance.amount().negate();
        }
        return BigDecimal.valueOf(type.direction())
                .multiply(unitCost)
                .multiply(BigDecimal.valueOf(line.quantity()))
                .setScale(COST_SCALE, RoundingMode.HALF_UP);
    }

    private BigDecimal resolveUnitCost(InventoryTransactionType type,
                                       InventoryTransactionInput.Line line,
                                       Long warehouseId,
                                       InventoryBalanceTotals totals) {
        BigDecimal sourcePrice = line.sourceUnitPrice() == null
                ? BigDecimal.ZERO
                : line.sourceUnitPrice();
        if (type == InventoryTransactionType.PURCHASE_IN) {
            return sourcePrice.setScale(COST_SCALE, RoundingMode.HALF_UP);
        }
        if (totals.quantity() > 0) {
            if (type == InventoryTransactionType.SALES_OUT && totals.quantity() < line.quantity()) {
                log.warn("库存存量不足，按当前移动平均成本出库: materialId={}, warehouseId={}, balanceQty={}, outQty={}",
                        line.materialId(), warehouseId, totals.quantity(), line.quantity());
            }
            return totals.amount().divide(
                    BigDecimal.valueOf(totals.quantity()), COST_SCALE, RoundingMode.HALF_UP);
        }
        if (type == InventoryTransactionType.SALES_OUT) {
            log.warn("库存无存量，销售出库成本按来源单价兜底: materialId={}, warehouseId={}",
                    line.materialId(), warehouseId);
        }
        return sourcePrice.setScale(COST_SCALE, RoundingMode.HALF_UP);
    }

    private static long sortKey(Long value) {
        return value == null ? Long.MAX_VALUE : value;
    }
}
