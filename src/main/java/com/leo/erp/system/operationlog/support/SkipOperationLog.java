package com.leo.erp.system.operationlog.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 显式声明某控制器方法（或整个控制器）不写入 {@code sys_operation_log}。
 *
 * <p>默认情况下 {@link OperationLogMetadataResolver} 会为所有未标注
 * {@link OperationLoggable} / {@link DomainEventAudited} 的非只读端点自动补录兜底操作日志。
 * 对于高频个人偏好同步、编辑锁心跳/释放、dry-run 只读预览等纯技术性/非业务变更写端点，
 * 标注本注解可明确退出自动操作日志采集，避免审计表被噪声淹没。</p>
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface SkipOperationLog {

    /** 跳过操作日志的原因说明，便于代码审查与后续治理。 */
    String reason() default "";
}
