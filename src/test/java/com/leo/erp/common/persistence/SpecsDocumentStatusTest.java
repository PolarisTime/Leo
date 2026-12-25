package com.leo.erp.common.persistence;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link Specs#documentStatus(String)} 回归测试：锁定 V219 状态码迁移后的删除筛选与状态归一化语义。
 */
@ExtendWith(MockitoExtension.class)
class SpecsDocumentStatusTest {

    @Mock
    private Root<Object> root;

    @Mock
    private CriteriaQuery<?> query;

    @Mock
    private CriteriaBuilder cb;

    @Mock
    @SuppressWarnings("rawtypes")
    private Path deletedFlagPath;

    @Mock
    @SuppressWarnings("rawtypes")
    private Path statusPath;

    @Mock
    private Predicate deletedPredicate;

    @Mock
    private Predicate activePredicate;

    @Mock
    private Predicate combinedPredicate;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        lenient().when(root.get("deletedFlag")).thenReturn(deletedFlagPath);
        lenient().when(root.get("status")).thenReturn(statusPath);
        lenient().when(cb.isTrue(deletedFlagPath)).thenReturn(deletedPredicate);
        lenient().when(cb.isFalse(deletedFlagPath)).thenReturn(activePredicate);
    }

    @Test
    void deletedCodeAndLegacyChineseLabelBothMatchDeletedRows() {
        assertThat(Specs.documentStatus("DELETED").toPredicate(root, query, cb))
                .isSameAs(deletedPredicate);
        assertThat(Specs.documentStatus(" deleted ").toPredicate(root, query, cb))
                .isSameAs(deletedPredicate);
        assertThat(Specs.documentStatus("已删除").toPredicate(root, query, cb))
                .isSameAs(deletedPredicate);
        assertThat(Specs.documentStatus(" 已删除 ").toPredicate(root, query, cb))
                .isSameAs(deletedPredicate);

        verify(cb, never()).isFalse(deletedFlagPath);
        verify(cb, never()).equal(statusPath, "DELETED");
        verify(cb, never()).equal(statusPath, "已删除");
    }

    @Test
    void blankOrNullStatusReturnsActiveOnlyPredicate() {
        assertThat(Specs.documentStatus(null).toPredicate(root, query, cb)).isSameAs(activePredicate);
        assertThat(Specs.documentStatus("").toPredicate(root, query, cb)).isSameAs(activePredicate);
        assertThat(Specs.documentStatus("   ").toPredicate(root, query, cb)).isSameAs(activePredicate);

        verify(cb, never()).isTrue(deletedFlagPath);
    }

    @Test
    void normalizesBothCodeAndLegacyChineseLabelToCanonicalStatusCode() {
        Predicate draftEq = mock(Predicate.class);
        Predicate auditedEq = mock(Predicate.class);
        Predicate paidEq = mock(Predicate.class);
        when(cb.equal(statusPath, "DRAFT")).thenReturn(draftEq);
        when(cb.equal(statusPath, "AUDITED")).thenReturn(auditedEq);
        when(cb.equal(statusPath, "PAID")).thenReturn(paidEq);
        when(cb.and(activePredicate, draftEq)).thenReturn(combinedPredicate);
        when(cb.and(activePredicate, auditedEq)).thenReturn(combinedPredicate);
        when(cb.and(activePredicate, paidEq)).thenReturn(combinedPredicate);

        assertThat(Specs.documentStatus("DRAFT").toPredicate(root, query, cb)).isSameAs(combinedPredicate);
        assertThat(Specs.documentStatus("草稿").toPredicate(root, query, cb)).isSameAs(combinedPredicate);
        assertThat(Specs.documentStatus("已审核").toPredicate(root, query, cb)).isSameAs(combinedPredicate);
        assertThat(Specs.documentStatus("AUDITED").toPredicate(root, query, cb)).isSameAs(combinedPredicate);
        assertThat(Specs.documentStatus("已付款").toPredicate(root, query, cb)).isSameAs(combinedPredicate);

        verify(cb, never()).equal(statusPath, "草稿");
        verify(cb, never()).equal(statusPath, "已审核");
        verify(cb, never()).equal(statusPath, "已付款");
    }
}
