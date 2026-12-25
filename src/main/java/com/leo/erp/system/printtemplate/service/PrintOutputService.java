package com.leo.erp.system.printtemplate.service;

import com.leo.erp.common.api.ApiVersion;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

import java.util.Base64;
import java.util.Map;

@Service
public class PrintOutputService {

    private static final String PDF_FORM_TEMPLATE_TYPE = "PDF_FORM";

    private final PrintScriptService printScriptService;
    private final PrintPdfFormService printPdfFormService;
    private final PrintExportFilenameService filenameService;

    public PrintOutputService(
            PrintScriptService printScriptService,
            PrintPdfFormService printPdfFormService,
            PrintExportFilenameService filenameService
    ) {
        this.printScriptService = printScriptService;
        this.printPdfFormService = printPdfFormService;
        this.filenameService = filenameService;
    }

    /** 二进制 PDF 导出表示，直接携带原始 byte[]，避免大 PDF 经历无谓的 Base64 编码再解码。 */
    public record PdfFileOutput(byte[] content, String contentType, String fileName) {
    }

    public PrintOutput generateFromRecord(
            String templateId,
            String moduleKey,
            Long recordId,
            PrintRenderOptions options
    ) {
        Map<String, Object> payload = printScriptService.generateFromRecord(templateId, moduleKey, recordId, options);
        if (isPdfTemplate(payload)) {
            byte[] pdf = printPdfFormService.generateFromPayload(payload);
            return PrintOutput.pdf(
                    payload,
                    Base64.getEncoder().encodeToString(pdf),
                    MediaType.APPLICATION_PDF_VALUE,
                    resolvePdfFileName(payload)
            );
        }
        return PrintOutput.fromPayload(payload);
    }

    /** 生成套打脚本表示；若模板为 PDF_FORM 则在渲染 PDF 前即快速返回 406。 */
    public PrintOutput generateScript(
            String templateId,
            String moduleKey,
            Long recordId,
            PrintRenderOptions options
    ) {
        Map<String, Object> payload = printScriptService.generateFromRecord(
                templateId, moduleKey, recordId, options, PrintOutput.Kind.LODOP_SCRIPT);
        if (isPdfTemplate(payload)) {
            throw new BusinessException(ErrorCode.NOT_ACCEPTABLE,
                    "该模板为 PDF 表单，请请求 POST " + ApiVersion.PREFIX + "/print-export-files");
        }
        return PrintOutput.fromPayload(payload);
    }

    /** 直接生成 PDF 二进制表示；非 PDF_FORM 模板快速返回 406，且全程不经过 Base64 编解码。 */
    public PdfFileOutput generatePdfFile(
            String templateId,
            String moduleKey,
            Long recordId,
            PrintRenderOptions options
    ) {
        Map<String, Object> payload = printScriptService.generateFromRecord(
                templateId, moduleKey, recordId, options, PrintOutput.Kind.PDF);
        if (!isPdfTemplate(payload)) {
            throw new BusinessException(ErrorCode.NOT_ACCEPTABLE,
                    "该模板为套打脚本，请请求 POST " + ApiVersion.PREFIX + "/print-exports");
        }
        byte[] pdf = printPdfFormService.generateFromPayload(payload);
        return new PdfFileOutput(pdf, MediaType.APPLICATION_PDF_VALUE, resolvePdfFileName(payload));
    }

    private boolean isPdfTemplate(Map<String, Object> payload) {
        return PDF_FORM_TEMPLATE_TYPE.equals(String.valueOf(payload.getOrDefault("templateType", "")));
    }

    private String resolvePdfFileName(Map<String, Object> payload) {
        return filenameService.fromPrintData(
                data(payload.get("data")),
                String.valueOf(payload.getOrDefault("businessNo", "")),
                "pdf"
        );
    }

    private Map<?, ?> data(Object value) {
        return value instanceof Map<?, ?> map ? map : Map.of();
    }
}
