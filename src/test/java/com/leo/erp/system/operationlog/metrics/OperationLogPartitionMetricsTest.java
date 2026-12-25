package com.leo.erp.system.operationlog.metrics;

import com.leo.erp.system.operationlog.config.OperationLogPartitionProperties;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 契约测试：锁定 {@link OperationLogPartitionMetrics} 暴露的 Prometheus 指标名与
 * {@code deploy/observability/prometheus/rules/leo-alerts.yml} 中的告警表达式完全一致。
 */
class OperationLogPartitionMetricsTest {

    private static final Pattern OPERATION_LOG_METRIC = Pattern.compile("\\b(leo_operation_log_[a-z0-9_]+)\\b");

    @Test
    void prometheusMetricNamesMatchAlertRulesYaml() throws IOException {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        OperationLogPartitionMetrics metrics = new OperationLogPartitionMetrics(
                mock(JdbcTemplate.class), registry, new OperationLogPartitionProperties());
        metrics.recordPartitionPrecreate(1, 2, 12);

        String scraped = registry.scrape();
        assertThat(scraped)
                .contains("leo_operation_log_partition_months_available_months")
                .contains("leo_operation_log_partition_precreate_failed 2.0")
                .contains("leo_operation_log_default_partition_rows")
                .contains("leo_operation_log_expired_rows");

        Path alertRulesPath = Path.of("deploy/observability/prometheus/rules/leo-alerts.yml");
        assertThat(alertRulesPath).exists();
        String rulesYaml = Files.readString(alertRulesPath);

        assertThat(rulesYaml)
                .contains("leo_operation_log_partition_months_available_months < 6")
                .contains("LeoOperationLogPartitionPrecreateFailed")
                .contains("leo_operation_log_partition_precreate_failed > 0");

        Set<String> referencedMetrics = new LinkedHashSet<>();
        Matcher matcher = OPERATION_LOG_METRIC.matcher(rulesYaml);
        while (matcher.find()) {
            referencedMetrics.add(matcher.group(1));
        }
        assertThat(referencedMetrics).isNotEmpty();
        for (String metricName : referencedMetrics) {
            assertThat(scraped)
                    .as("告警规则引用的指标 %s 必须与 Prometheus 实际导出的指标名一致", metricName)
                    .contains(metricName);
        }
    }
}
