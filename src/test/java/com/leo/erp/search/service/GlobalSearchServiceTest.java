package com.leo.erp.search.service;

import com.leo.erp.common.support.ModuleCatalog;
import com.leo.erp.common.support.ModuleKeys;
import com.leo.erp.search.repository.GlobalSearchDocument;
import com.leo.erp.search.repository.GlobalSearchDocumentRepository;
import com.leo.erp.search.web.GlobalSearchResponse;
import com.leo.erp.security.permission.PermissionCodes;
import com.leo.erp.security.support.SecurityPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link GlobalSearchService} 权限收敛测试：用户仅能搜索具备对应模块 {@code :read} 权限的单据。
 */
@ExtendWith(MockitoExtension.class)
class GlobalSearchServiceTest {

    @Mock
    private GlobalSearchDocumentRepository documentRepository;

    private GlobalSearchService service;

    @BeforeEach
    void setUp() {
        service = new GlobalSearchService(documentRepository, new ModuleCatalog());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(String... authorities) {
        var granted = Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList();
        var authentication = new UsernamePasswordAuthenticationToken(
                SecurityPrincipal.authenticated(101L, "tester", 0L),
                "n/a",
                granted);
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    @Test
    @SuppressWarnings("unchecked")
    void search_filtersDefaultModulesByCallerReadPermissions() {
        authenticate(PermissionCodes.GLOBAL_SEARCH_READ, PermissionCodes.SALES_ORDERS_READ);
        when(documentRepository.search(anyString(), any(), anyInt(), anyList()))
                .thenReturn(List.of(new GlobalSearchDocument(
                        ModuleKeys.SALES_ORDER, 1001L, "SO-001", "客户A / 正常", false)));

        List<GlobalSearchResponse> results = service.search("SO-001", 20, null);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).moduleKey()).isEqualTo(ModuleKeys.SALES_ORDER);

        ArgumentCaptor<List<String>> modulesCaptor = ArgumentCaptor.forClass(List.class);
        verify(documentRepository).search(anyString(), any(), anyInt(), modulesCaptor.capture());
        assertThat(modulesCaptor.getValue()).containsExactly(ModuleKeys.SALES_ORDER);
    }

    @Test
    void search_rejectsUnauthorizedRequestedModulesWithoutQueryingRepository() {
        authenticate(PermissionCodes.GLOBAL_SEARCH_READ, PermissionCodes.SALES_ORDERS_READ);

        List<GlobalSearchResponse> results = service.search("PAY-001", 20, List.of(ModuleKeys.PAYMENT, ModuleKeys.RECEIPT));

        assertThat(results).isEmpty();
        verify(documentRepository, never()).search(anyString(), any(), anyInt(), anyList());
    }

    @Test
    void search_withOnlyGlobalSearchPermissionReturnsEmpty() {
        authenticate(PermissionCodes.GLOBAL_SEARCH_READ);

        List<GlobalSearchResponse> results = service.search("PO-001", 20, null);

        assertThat(results).isEmpty();
        verify(documentRepository, never()).search(anyString(), any(), anyInt(), anyList());
    }

    @Test
    @SuppressWarnings("unchecked")
    void search_supportsResourceAndGlobalWildcardPermissions() {
        authenticate(PermissionCodes.ofResourceWildcard(PermissionCodes.Resources.PAYMENTS));
        when(documentRepository.search(anyString(), any(), anyInt(), anyList())).thenReturn(List.of());

        service.search("PAY-001", 20, null);

        ArgumentCaptor<List<String>> modulesCaptor = ArgumentCaptor.forClass(List.class);
        verify(documentRepository).search(anyString(), any(), anyInt(), modulesCaptor.capture());
        assertThat(modulesCaptor.getValue()).containsExactly(ModuleKeys.PAYMENT);
    }

    @Test
    @SuppressWarnings("unchecked")
    void search_withoutSecurityContextPreservesInternalCallBehavior() {
        when(documentRepository.search(anyString(), any(), anyInt(), anyList())).thenReturn(List.of());

        service.search("PO-001", 20, null);

        ArgumentCaptor<List<String>> modulesCaptor = ArgumentCaptor.forClass(List.class);
        verify(documentRepository).search(anyString(), any(), anyInt(), modulesCaptor.capture());
        assertThat(modulesCaptor.getValue()).contains(
                ModuleKeys.PURCHASE_ORDER,
                ModuleKeys.SALES_ORDER,
                ModuleKeys.PAYMENT,
                ModuleKeys.RECEIPT);
    }
}
