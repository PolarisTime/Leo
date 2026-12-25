package com.leo.erp.market.quotation.service;

import com.leo.erp.common.api.PageQuery;
import com.leo.erp.common.collab.CollabStructureNotifier;
import com.leo.erp.common.support.KeyedLockRegistry;
import com.leo.erp.market.quotation.web.dto.QuoteSheetRequest;
import com.leo.erp.market.quotation.web.dto.QuoteSheetResponse;
import com.leo.erp.security.support.SecurityPrincipal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.function.Supplier;

/**
 * 比价报价单门面: 读直连 {@link QuoteSheetStore}, 写按单据 id 在进程内串行化并对
 * 唯一键/乐观锁冲突做有限重试; 版本不匹配的 412(PRECONDITION_FAILED)由存储层直接抛出, 不参与重试。
 * <p>编辑签出锁由 {@link QuoteSheetEditLockService} 在进程锁内于写前校验(他人未过期锁 -> 409)。</p>
 */
@Slf4j
@Service
public class QuoteSheetService {

    private static final int MAX_ATTEMPTS = 3;
    private static final String COLLAB_ROOM_PREFIX = "quote-sheet:";

    private final QuoteSheetStore store;
    private final QuoteSheetEditLockService editLockService;
    private final KeyedLockRegistry locks = new KeyedLockRegistry();
    private CollabStructureNotifier collabStructureNotifier;

    public QuoteSheetService(QuoteSheetStore store, QuoteSheetEditLockService editLockService) {
        this.store = store;
        this.editLockService = editLockService;
    }

    @Autowired(required = false)
    void setCollabStructureNotifier(CollabStructureNotifier collabStructureNotifier) {
        this.collabStructureNotifier = collabStructureNotifier;
    }

    public QuoteSheetResponse create(QuoteSheetRequest request) {
        return store.create(request);
    }

    public QuoteSheetResponse detail(Long id) {
        return store.detail(id);
    }

    public Page<QuoteSheetResponse> page(PageQuery query, LocalDate orderDate, Long projectId, String keyword) {
        return store.page(query, orderDate, projectId, keyword);
    }

    public void delete(Long id) {
        delete(id, currentOwnerId());
    }

    public void delete(Long id, Long ownerId) {
        withLock(id, () -> {
            editLockService.ensureWritable(id, ownerId);
            store.delete(id);
            return null;
        });
        notifyStructureChanged(id, "sheet-deleted");
    }

    public QuoteSheetResponse update(Long id, QuoteSheetRequest request, Long expectedVersion, Long ownerId) {
        QuoteSheetResponse response = withLock(id, () -> {
            editLockService.ensureWritable(id, ownerId);
            return withCurrentVersion(store.update(id, request, expectedVersion), id);
        });
        notifyStructureChanged(id, "sheet-updated");
        return response;
    }

    public QuoteSheetItemWrite addItem(Long sheetId, QuoteSheetRequest.ItemRequest request,
                                       Long expectedVersion, Long ownerId) {
        QuoteSheetItemWrite result = withLock(sheetId, () -> {
            editLockService.ensureWritable(sheetId, ownerId);
            return withCurrentVersion(store.addItem(sheetId, request, expectedVersion), sheetId);
        });
        notifyStructureChanged(sheetId, "item-added");
        return result;
    }

    public QuoteSheetItemWrite updateItem(Long sheetId, Long itemId,
                                          QuoteSheetRequest.ItemRequest request,
                                          Long expectedVersion, Long ownerId) {
        QuoteSheetItemWrite result = withLock(sheetId, () -> {
            editLockService.ensureWritable(sheetId, ownerId);
            return withCurrentVersion(store.updateItem(sheetId, itemId, request, expectedVersion), sheetId);
        });
        notifyStructureChanged(sheetId, "item-updated");
        return result;
    }

    /** 调整商品行顺序(子资源 item-order): 行号由服务端归一化为 1..N。 */
    public QuoteSheetResponse reorderItems(Long sheetId, java.util.List<Long> itemIds,
                                           Long expectedVersion, Long ownerId) {
        QuoteSheetResponse response = withLock(sheetId, () -> {
            editLockService.ensureWritable(sheetId, ownerId);
            return withCurrentVersion(store.reorderItems(sheetId, itemIds, expectedVersion), sheetId);
        });
        notifyStructureChanged(sheetId, "items-reordered");
        return response;
    }

    public Long deleteItem(Long sheetId, Long itemId, Long expectedVersion, Long ownerId) {
        Long version = withLock(sheetId, () -> {
            editLockService.ensureWritable(sheetId, ownerId);
            return withCurrentVersion(store.deleteItem(sheetId, itemId, expectedVersion), sheetId);
        });
        notifyStructureChanged(sheetId, "item-deleted");
        return version;
    }

    private static Long currentOwnerId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof SecurityPrincipal principal) {
            return principal.id();
        }
        return 0L;
    }

    private void notifyStructureChanged(Long sheetId, String event) {
        if (collabStructureNotifier != null && sheetId != null) {
            collabStructureNotifier.notifyChanged(
                    COLLAB_ROOM_PREFIX + sheetId, event, String.valueOf(sheetId));
        }
    }

    /**
     * 用写事务提交后回读到的权威版本覆盖返回版本。
     * <p>父单据 {@code FORCE_INCREMENT} 在事务提交阶段才应用, 存储层 flush 后构造的 DTO 版本会落后 1;
     * 这里在写事务结束后(同一进程锁内)以新事务回读, 保证对外版本与数据库一致。</p>
     */
    private QuoteSheetResponse withCurrentVersion(QuoteSheetResponse response, Long sheetId) {
        Long version = store.currentVersion(sheetId);
        return version == null ? response : response.withVersion(version);
    }

    private QuoteSheetItemWrite withCurrentVersion(QuoteSheetItemWrite write, Long sheetId) {
        Long version = store.currentVersion(sheetId);
        return version == null ? write : new QuoteSheetItemWrite(write.item(), version);
    }

    /** 同 {@link #withCurrentVersion(QuoteSheetResponse, Long)}; 用于返回值为版本号的删除行写。 */
    private Long withCurrentVersion(Long version, Long sheetId) {
        Long current = store.currentVersion(sheetId);
        return current == null ? version : current;
    }

    private <T> T withLock(Long sheetId, Supplier<T> action) {
        return locks.execute(sheetId, () -> {
            RuntimeException lastError = null;
            for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
                try {
                    return action.get();
                } catch (DataIntegrityViolationException | CannotAcquireLockException ex) {
                    // 只重试唯一键/取锁类瞬时冲突; ObjectOptimisticLockingFailureException 表示版本已变更,
                    // 原样重试注定失败, 直接冒泡由全局异常按并发冲突(409 CONCURRENT_MODIFICATION)返回。
                    // 资源版本前置条件语义(412 PRECONDITION_FAILED / 428 PRECONDITION_REQUIRED)
                    // 由存储层按 X-Resource-Version 比较后显式抛 BusinessException 表达, 与 JPA 乐观锁分流。
                    lastError = ex;
                    log.warn("比价报价单保存冲突, 重试 {}/{}: sheetId={}, {}",
                            attempt, MAX_ATTEMPTS, sheetId, ex.getMessage());
                }
            }
            throw lastError == null ? new IllegalStateException("比价报价单保存失败") : lastError;
        });
    }
}
