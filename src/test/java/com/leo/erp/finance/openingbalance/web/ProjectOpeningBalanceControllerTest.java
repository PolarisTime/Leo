package com.leo.erp.finance.openingbalance.web;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.web.ResourceVersionPrecondition;
import com.leo.erp.common.web.dto.StatusUpdateRequest;
import com.leo.erp.finance.openingbalance.ProjectOpeningBalanceProperties;
import com.leo.erp.finance.openingbalance.service.ProjectOpeningBalanceService;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceOptionResponse;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceRequest;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceResponse;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceSummaryResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectOpeningBalanceControllerTest {

    @Mock
    private ProjectOpeningBalanceService service;

    private ProjectOpeningBalanceProperties properties;

    @BeforeEach
    void setUp() {
        properties = new ProjectOpeningBalanceProperties();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private ProjectOpeningBalanceController controller(boolean requireVersion) {
        properties.setRequireResourceVersion(requireVersion);
        return new ProjectOpeningBalanceController(service, properties);
    }

    private ProjectOpeningBalanceRequest request() {
        return new ProjectOpeningBalanceRequest(
                "OB-100", 20L, "RECEIVABLE", LocalDate.of(2025, 12, 31),
                new BigDecimal("10000.00"), "LEGACY-01", "备注", false);
    }

    private ProjectOpeningBalanceResponse response(Long version) {
        return new ProjectOpeningBalanceResponse(
                100L, "OB-100", 20L, "项目A", "项A",
                10L, "C001", "客户A", 30L, "主体A",
                "RECEIVABLE", LocalDate.of(2025, 12, 31),
                new BigDecimal("10000.00"), BigDecimal.ZERO, new BigDecimal("10000.00"),
                StatusConstants.DRAFT, null, null, null, "LEGACY-01", "备注",
                LocalDateTime.now(), LocalDateTime.now(), version);
    }

    @Test
    void create_returnsCreatedWithLocation() {
        when(service.create(any())).thenReturn(response(1L));

        ResponseEntity<ProjectOpeningBalanceResponse> entity = controller(true).create(request());

        assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(entity.getHeaders().getLocation()).isNotNull();
        assertThat(entity.getHeaders().getLocation().getPath()).endsWith("/project-opening-balances/100");
    }

    @Test
    void update_withMatchingVersion_returnsVersionHeader() {
        when(service.update(eq(100L), any(), eq(2L))).thenReturn(response(3L));

        ResponseEntity<ProjectOpeningBalanceResponse> entity = controller(true).update(100L, "2", request());

        assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(entity.getHeaders().getFirst(ResourceVersionPrecondition.HEADER)).isEqualTo("3");
    }

    @Test
    void update_missingVersion_whenRequired_isRejectedWith428() {
        assertThatThrownBy(() -> controller(true).update(100L, null, request()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.PRECONDITION_REQUIRED);
    }

    @Test
    void updateStatus_returnsVersionHeader() {
        when(service.updateStatus(100L, StatusConstants.CONFIRMED)).thenReturn(response(4L));

        ResponseEntity<ProjectOpeningBalanceResponse> entity =
                controller(true).updateStatus(100L, new StatusUpdateRequest(StatusConstants.CONFIRMED));

        assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(entity.getHeaders().getFirst(ResourceVersionPrecondition.HEADER)).isEqualTo("4");
    }

    @Test
    void summaryAndAllocatable_delegateToService() {
        ProjectOpeningBalanceSummaryResponse summary = new ProjectOpeningBalanceSummaryResponse(
                2, 1, 1, new BigDecimal("10000.00"), new BigDecimal("2000.00"),
                new BigDecimal("8000.00"), new BigDecimal("1000.00"), new BigDecimal("7000.00"));
        when(service.summary(null, 20L, null, null, null, null, null, null)).thenReturn(summary);
        when(service.listAllocatable(20L, 10L, 30L)).thenReturn(List.of(
                new ProjectOpeningBalanceOptionResponse(
                        100L, "OB-100", 20L, "项目A", 10L, "C001", "客户A",
                        30L, "主体A", LocalDate.of(2025, 12, 31),
                        new BigDecimal("10000.00"), new BigDecimal("2000.00"),
                        new BigDecimal("8000.00"), "LEGACY-01")
        ));

        assertThat(controller(true).summary(null, 20L, null, null, null, null, null, null)
                .openingNetBalance()).isEqualByComparingTo("7000.00");
        assertThat(controller(true).allocatable(20L, 10L, 30L)).hasSize(1);
    }

    @Test
    void delete_returnsNoContent() {
        doNothing().when(service).delete(100L);

        assertThat(controller(true).delete(100L).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }
}
