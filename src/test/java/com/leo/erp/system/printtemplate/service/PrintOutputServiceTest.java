package com.leo.erp.system.printtemplate.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PrintOutputService 直接二进制 PDF 导出与 406 渲染前快速失败测试。
 */
@ExtendWith(MockitoExtension.class)
class PrintOutputServiceTest {

    @Mock
    private PrintScriptService printScriptService;

    @Mock
    private PrintPdfFormService printPdfFormService;

    @Mock
    private PrintExportFilenameService filenameService;

    @InjectMocks
    private PrintOutputService service;

    @Test
    void generatePdfFile_returnsRawPdfBytesWithoutBase64Roundtrip() {
        Map<String, Object> payload = payload("PDF_FORM");
        byte[] rawPdf = {37, 80, 68, 70, 45};
        when(printScriptService.generateFromRecord(
                "10", "sales-order", 42L, PrintRenderOptions.defaults(), PrintOutput.Kind.PDF))
                .thenReturn(payload);
        when(printPdfFormService.generateFromPayload(payload)).thenReturn(rawPdf);
        when(filenameService.fromPrintData(Map.of(), "SO-42", "pdf")).thenReturn("SO-42.pdf");

        PrintOutputService.PdfFileOutput output = service.generatePdfFile(
                "10", "sales-order", 42L, PrintRenderOptions.defaults());

        assertThat(output.content()).isSameAs(rawPdf);
        assertThat(output.contentType()).isEqualTo(MediaType.APPLICATION_PDF_VALUE);
        assertThat(output.fileName()).isEqualTo("SO-42.pdf");
    }

    @Test
    void generateScript_rejectsPdfFormBeforeRenderingPdf() {
        Map<String, Object> payload = payload("PDF_FORM");
        when(printScriptService.generateFromRecord(
                "10", "sales-order", 42L, PrintRenderOptions.defaults(), PrintOutput.Kind.LODOP_SCRIPT))
                .thenReturn(payload);

        assertThatThrownBy(() -> service.generateScript(
                "10", "sales-order", 42L, PrintRenderOptions.defaults()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.NOT_ACCEPTABLE);

        verify(printPdfFormService, never()).generateFromPayload(any());
    }

    @Test
    void generatePdfFile_rejectsScriptTemplateBeforeRenderingPdf() {
        Map<String, Object> payload = payload("COORD");
        when(printScriptService.generateFromRecord(
                "10", "sales-order", 42L, PrintRenderOptions.defaults(), PrintOutput.Kind.PDF))
                .thenReturn(payload);

        assertThatThrownBy(() -> service.generatePdfFile(
                "10", "sales-order", 42L, PrintRenderOptions.defaults()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.NOT_ACCEPTABLE);

        verify(printPdfFormService, never()).generateFromPayload(any());
    }

    @Test
    void generateFromRecord_preservesLegacyBase64Contract() {
        Map<String, Object> payload = payload("PDF_FORM");
        byte[] rawPdf = {1, 2, 3};
        when(printScriptService.generateFromRecord(
                "10", "sales-order", 42L, PrintRenderOptions.defaults()))
                .thenReturn(payload);
        when(printPdfFormService.generateFromPayload(payload)).thenReturn(rawPdf);
        when(filenameService.fromPrintData(Map.of(), "SO-42", "pdf")).thenReturn("SO-42.pdf");

        PrintOutput output = service.generateFromRecord(
                "10", "sales-order", 42L, PrintRenderOptions.defaults());

        assertThat(output.kind()).isEqualTo(PrintOutput.Kind.PDF);
        assertThat(output.pdfBase64()).isEqualTo(Base64.getEncoder().encodeToString(rawPdf));
    }

    private Map<String, Object> payload(String templateType) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("templateName", "销售订单打印");
        payload.put("templateType", templateType);
        payload.put("businessNo", "SO-42");
        payload.put("recordId", 42L);
        payload.put("moduleKey", "sales-order");
        payload.put("data", Map.of());
        return payload;
    }
}
