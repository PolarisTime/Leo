package com.leo.erp.finance.openingbalance.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V223 项目期初往来迁移脚本的真实库契约测试（默认跳过，设置 {@code LEO_TEST_POSTGRES=true} 时执行）。
 *
 * <p>若当前库尚未执行 V223，则在本测试事务内执行脚本并在用例结束后由 {@code @DataJpaTest} 自动回滚，
 * 不改动开发库状态；若库已执行 V223，则直接断言表结构、约束与索引契约。</p>
 */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false",
        "spring.jpa.show-sql=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "LEO_TEST_POSTGRES", matches = "true")
class ProjectOpeningBalanceMigrationPostgresTest {

    private static final String MIGRATION = "db/migration/V223__create_project_opening_balance.sql";

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void migrationShouldCreateOpeningBalanceTableAndAlterReceiptAllocationIdempotently() throws IOException {
        String script = new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
        if (!tableExists("fm_project_opening_balance")) {
            jdbc.execute(script);
        }
        // 幂等性校验：重复执行一次不得报对象已存在错误
        jdbc.execute(script);

        List<String> openingColumns = columnsOf("fm_project_opening_balance");
        assertThat(openingColumns).contains(
                "id",
                "version",
                "balance_no",
                "project_id",
                "project_name",
                "customer_id",
                "customer_code",
                "customer_name",
                "settlement_company_id",
                "settlement_company_name",
                "balance_type",
                "cutoff_date",
                "opening_amount",
                "settled_amount",
                "remaining_amount",
                "status",
                "confirmed_at",
                "confirmed_by",
                "confirmed_by_name",
                "legacy_doc_no",
                "remark",
                "deleted_flag"
        );

        assertThat(constraintsOf("fm_project_opening_balance")).contains(
                "fm_project_opening_balance_pkey",
                "ck_fm_project_opening_balance_type",
                "ck_fm_project_opening_balance_status",
                "ck_fm_project_opening_balance_amount",
                "ck_fm_project_opening_balance_settled",
                "ck_fm_project_opening_balance_remaining",
                "fk_fm_project_opening_balance_customer",
                "fk_fm_project_opening_balance_project_customer",
                "fk_fm_project_opening_balance_settlement_company"
        );
        assertThat(indexesOf("fm_project_opening_balance")).contains(
                "uk_fm_project_opening_balance_no_active",
                "idx_fm_project_opening_balance_project_status",
                "idx_fm_project_opening_balance_company_status_cutoff",
                "idx_fm_project_opening_balance_customer"
        );

        assertThat(columnsOf("fm_receipt_allocation")).contains("source_opening_balance_id");
        assertThat(isNullable("fm_receipt_allocation", "source_customer_statement_id")).isTrue();
        assertThat(constraintsOf("fm_receipt_allocation")).contains(
                "fk_fm_receipt_allocation_opening_balance",
                "ck_fm_receipt_allocation_single_source"
        );
        assertThat(indexesOf("fm_receipt_allocation")).contains("idx_fm_receipt_allocation_opening_balance");
    }

    private boolean tableExists(String table) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name = ?",
                Integer.class,
                table
        );
        return count != null && count > 0;
    }

    private List<String> columnsOf(String table) {
        return jdbc.queryForList(
                "SELECT column_name FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = ? ORDER BY ordinal_position",
                String.class,
                table
        );
    }

    private List<String> constraintsOf(String table) {
        return jdbc.queryForList(
                "SELECT conname FROM pg_constraint WHERE conrelid = ('public.' || ?)::regclass",
                String.class,
                table
        );
    }

    private List<String> indexesOf(String table) {
        return jdbc.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'public' AND tablename = ?",
                String.class,
                table
        );
    }

    private boolean isNullable(String table, String column) {
        String value = jdbc.queryForObject(
                "SELECT is_nullable FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?",
                String.class,
                table,
                column
        );
        return "YES".equalsIgnoreCase(value);
    }
}
