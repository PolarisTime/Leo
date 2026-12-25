package com.leo.erp.inventory.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.Comparator;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 库存维度事务锁：对 (material_id, warehouse_id) 获取 PostgreSQL 事务级咨询锁，
 * 串行化同一库存维度的余额读取与记账写入，避免并发下移动加权成本与余额错乱。
 *
 * <p>统一加锁协议（<b>顺序不可调换</b>）：</p>
 * <ol>
 *   <li>库存写事务（含常规记账、软删回补与期初回填批次）先取 {@code inv:backfill} 的<b>事务级共享锁</b>
 *       （{@link #lockBackfillSharedTxScoped()}）——与余额重建的<b>事务级排他锁</b>互斥；</li>
 *   <li>再对一组库存维度通过 {@link #lockAll(Collection)} 按 (materialId, warehouseId) 全局升序
 *       获取排他锁，同一事务内重复获取同一维度为可重入。</li>
 * </ol>
 * <p>先全局后维度的固定顺序 + 所有调用方共用同一维度升序，消除了常规记账与期初回填之间的
 * AB-BA 死锁；全局共享锁与排他锁的互斥则保证「按账本整表覆盖写」的余额重建不会吞掉
 * 并发已提交的增量记账。</p>
 *
 * <p>期初回填并发单飞互斥使用独立的会话级锁键 {@code inv:backfill:run}，由专用物理连接
 * 独立持有并同连接解锁关闭，既避免与回填批次自身的 {@code inv:backfill} 事务级共享锁自死锁，
 * 又杜绝会话级锁泄漏回 Hikari 连接池。</p>
 */
@Component
public class InventoryTransactionLockService {

    private static final Logger log = LoggerFactory.getLogger(InventoryTransactionLockService.class);

    private static final String LOCK_SQL =
            "SELECT pg_advisory_xact_lock(CAST(hashtext(:lockKey) AS bigint))";
    private static final String SHARED_LOCK_SQL =
            "SELECT pg_advisory_xact_lock_shared(CAST(hashtext(:lockKey) AS bigint))";
    private static final String TRY_SESSION_LOCK_SQL =
            "SELECT pg_try_advisory_lock(CAST(hashtext(?) AS bigint))";
    private static final String UNLOCK_SESSION_LOCK_SQL =
            "SELECT pg_advisory_unlock(CAST(hashtext(?) AS bigint))";
    private static final String BACKFILL_LOCK_KEY = "inv:backfill";
    /** 期初回填单飞互斥键：与 inv:backfill 事务级重建互斥键分离，防止专用连接与批次写事务跨连接自死锁。 */
    static final String BACKFILL_RUN_LOCK_KEY = "inv:backfill:run";

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final DataSource dataSource;

    public InventoryTransactionLockService(NamedParameterJdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, extractDataSource(jdbcTemplate));
    }

    @Autowired
    public InventoryTransactionLockService(NamedParameterJdbcTemplate jdbcTemplate, DataSource dataSource) {
        this.jdbcTemplate = jdbcTemplate;
        this.dataSource = dataSource;
    }

    /**
     * 库存维度：加锁与排序统一以 (materialId, warehouseId) 为准，warehouseId 允许为空。
     */
    public record Dimension(Long materialId, Long warehouseId) {
    }

    /**
     * 持有独立数据库连接的会话级回填互斥锁句柄。
     * 关闭时必须在同一条物理连接上执行 {@code pg_advisory_unlock} 并归还/销毁连接。
     */
    public interface BackfillLockHandle extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * 对单个库存维度加事务级排他咨询锁，随当前事务提交/回滚自动释放。可重入。
     */
    public void lock(Long materialId, Long warehouseId) {
        String lockKey = "inv:" + materialId + ":" + (warehouseId == null ? "0" : warehouseId);
        acquire(lockKey);
    }

    /**
     * 对一组库存维度按 (materialId, warehouseId) 全局升序（空值排最后）依次加锁。
     * 所有调用方共用该顺序，保证并发事务加锁序列一致，避免交叉等待死锁。
     */
    public void lockAll(Collection<Dimension> dimensions) {
        if (dimensions == null || dimensions.isEmpty()) {
            return;
        }
        dimensions.stream()
                .filter(dimension -> dimension != null && dimension.materialId() != null)
                .distinct()
                .sorted(Comparator
                        .comparing((Dimension dimension) -> sortKey(dimension.materialId()))
                        .thenComparing(dimension -> sortKey(dimension.warehouseId())))
                .forEach(dimension -> lock(dimension.materialId(), dimension.warehouseId()));
    }

    /**
     * 库存维护操作的<b>事务级</b>互斥锁：作用域与当前事务一致，提交/回滚时自动释放。
     *
     * <p>供 {@code InventoryBalanceMaintenanceService.rebuild()} 这类<b>单事务内完成</b>的
     * 短操作使用。与 {@link #tryAcquireBackfillLock()} 的区别是生命周期与阻塞语义：
     * 前者随事务、会等待；后者跨事务、立即返回。</p>
     */
    public void lockBackfillTxScoped() {
        acquire(BACKFILL_LOCK_KEY);
    }

    /**
     * 记账路径的<b>事务级共享锁</b>：与余额重建的排他锁（同一 {@code inv:backfill} 键）
     * 互斥，但多个记账/回填批次事务之间兼容（共享锁并发持有）。
     *
     * <p><b>为什么必须有：</b>余额重建按账本聚合值整表覆盖写 {@code inv_balance}，只拿维度锁的
     * 记账事务与它之间没有任何互斥——重建 SELECT 之后、UPSERT 之前提交的记账会被覆盖丢失，
     * 反之可能被重复计入。记账事务在此共享锁内完成「读余额 + 写账本 + 增量写快照」，
     * 重建的排他锁必须等所有在途记账提交后才获得，因此不会吞掉已提交记账。</p>
     *
     * <p><b>调用顺序：</b>必须在 {@link #lockAll(Collection)} 之前调用（先全局后维度），
     * 与重建/回填的加锁顺序一致，避免交叉等待。</p>
     */
    public void lockBackfillSharedTxScoped() {
        acquireShared(BACKFILL_LOCK_KEY);
    }

    /**
     * 在从 {@link DataSource} 独立借出的物理连接上尝试获取期初回填全局互斥锁（<b>会话级、非阻塞</b>）。
     *
     * <p>加锁与解锁强制绑定在同一条独立 {@link Connection} 上（由返回的 {@link BackfillLockHandle}
     * 管理生命周期），彻底消除经 {@code JdbcTemplate} 每次借还随机连接造成的：
     * (1) 连接归还连接池后仍残留会话级锁（池污染）；
     * (2) {@code unlock} 落到另一条连接上静默返回 {@code false} 导致锁永不释放；
     * (3) 与回填分批写事务共键导致跨连接自死锁。</p>
     *
     * @return 成功获取锁时返回句柄（调用方必须通过 try-with-resources 关闭）；已有回填执行时返回 empty
     */
    public Optional<BackfillLockHandle> tryAcquireBackfillLock() {
        if (dataSource == null) {
            throw new IllegalStateException("DataSource is required for session-scoped backfill advisory lock");
        }
        Connection connection = null;
        boolean acquired = false;
        try {
            connection = dataSource.getConnection();
            try (PreparedStatement statement = connection.prepareStatement(TRY_SESSION_LOCK_SQL)) {
                statement.setString(1, BACKFILL_RUN_LOCK_KEY);
                try (ResultSet rs = statement.executeQuery()) {
                    acquired = rs.next() && rs.getBoolean(1);
                }
            }
            if (!acquired) {
                closeQuietly(connection);
                return Optional.empty();
            }
            return Optional.of(new SessionAdvisoryLockHandle(connection, BACKFILL_RUN_LOCK_KEY));
        } catch (SQLException ex) {
            if (connection != null) {
                if (acquired) {
                    unlockAndClose(connection, BACKFILL_RUN_LOCK_KEY);
                } else {
                    closeQuietly(connection);
                }
            }
            throw new IllegalStateException("获取库存期初回填会话咨询锁失败", ex);
        }
    }

    private static DataSource extractDataSource(NamedParameterJdbcTemplate jdbcTemplate) {
        return jdbcTemplate == null || jdbcTemplate.getJdbcTemplate() == null
                ? null
                : jdbcTemplate.getJdbcTemplate().getDataSource();
    }

    private static long sortKey(Long value) {
        return value == null ? Long.MAX_VALUE : value;
    }

    private void acquire(String lockKey) {
        MapSqlParameterSource params = new MapSqlParameterSource("lockKey", lockKey);
        jdbcTemplate.query(LOCK_SQL, params, rs -> {
        });
    }

    private void acquireShared(String lockKey) {
        MapSqlParameterSource params = new MapSqlParameterSource("lockKey", lockKey);
        jdbcTemplate.query(SHARED_LOCK_SQL, params, rs -> {
        });
    }

    private static void unlockAndClose(Connection connection, String lockKey) {
        boolean unlocked = false;
        try (PreparedStatement statement = connection.prepareStatement(UNLOCK_SESSION_LOCK_SQL)) {
            statement.setString(1, lockKey);
            try (ResultSet rs = statement.executeQuery()) {
                unlocked = rs.next() && rs.getBoolean(1);
            }
        } catch (SQLException ex) {
            log.error("释放库存期初回填会话咨询锁失败，将销毁连接以防止锁泄漏回连接池: key={}", lockKey, ex);
            abortQuietly(connection);
            return;
        }
        if (!unlocked) {
            log.warn("库存期初回填会话咨询锁解锁返回 false，将销毁连接以防止残留锁状态: key={}", lockKey);
            abortQuietly(connection);
            return;
        }
        closeQuietly(connection);
    }

    private static void abortQuietly(Connection connection) {
        try {
            connection.abort(Runnable::run);
        } catch (SQLException | RuntimeException ex) {
            log.warn("销毁异常数据库连接失败，回退尝试 close", ex);
            closeQuietly(connection);
        }
    }

    private static void closeQuietly(Connection connection) {
        try {
            connection.close();
        } catch (SQLException ex) {
            log.warn("关闭库存回填锁专用数据库连接失败", ex);
        }
    }

    private static final class SessionAdvisoryLockHandle implements BackfillLockHandle {
        private final Connection connection;
        private final String lockKey;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private SessionAdvisoryLockHandle(Connection connection, String lockKey) {
            this.connection = connection;
            this.lockKey = lockKey;
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            unlockAndClose(connection, lockKey);
        }
    }
}
