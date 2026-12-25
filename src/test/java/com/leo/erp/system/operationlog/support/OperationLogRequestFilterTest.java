package com.leo.erp.system.operationlog.support;

import jakarta.servlet.ServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.util.ContentCachingRequestWrapper;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link OperationLogRequestFilter} 内存防护测试：限制请求体缓存上限并跳过 multipart 上传。
 */
class OperationLogRequestFilterTest {

    private final OperationLogRequestFilter filter = new OperationLogRequestFilter();

    @Test
    void boundsCachedRequestBodyToMaxCacheBytesWhileAllowingFullStreamRead() throws Exception {
        byte[] payload = ("{\"data\":\"" + "x".repeat(OperationLogRequestFilter.MAX_CACHE_BYTES + 4096) + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v2.0/quote-sheets");
        request.setContentType("application/json");
        request.setContent(payload);
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<ServletRequest> seenRequest = new AtomicReference<>();
        AtomicReference<byte[]> controllerRead = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> {
            seenRequest.set(req);
            controllerRead.set(req.getInputStream().readAllBytes());
        });

        assertThat(seenRequest.get()).isInstanceOf(ContentCachingRequestWrapper.class);
        assertThat(controllerRead.get()).hasSize(payload.length);

        ContentCachingRequestWrapper wrapper = (ContentCachingRequestWrapper) seenRequest.get();
        assertThat(wrapper.getContentAsByteArray()).hasSize(OperationLogRequestFilter.MAX_CACHE_BYTES);
    }

    @Test
    void skipsWrappingMultipartRequests() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v2.0/attachments");
        request.setContentType("multipart/form-data; boundary=----boundary");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<ServletRequest> seenRequest = new AtomicReference<>();
        filter.doFilter(request, response, (req, res) -> seenRequest.set(req));

        assertThat(seenRequest.get()).isSameAs(request);
    }
}
