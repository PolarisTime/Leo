package com.leo.erp.system.operationlog.support;

import jakarta.servlet.http.HttpServletRequestWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.util.ContentCachingRequestWrapper;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 请求体采集与脱敏单测。
 *
 * <p>审计日志会长期保存，密码/令牌一旦原样落库就是事故；这里锁定三条契约：
 * 敏感键必须脱敏、非 JSON/超长必须退化为 raw、GET/上传不采集。</p>
 */
class OperationLogRequestBodySanitizerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final OperationLogRequestBodySanitizer sanitizer =
            new OperationLogRequestBodySanitizer(objectMapper);

    /** 包一层 ContentCachingRequestWrapper，并先把 body 读出来触发缓存（与真实链路一致）。 */
    private ContentCachingRequestWrapper wrapper(String method, String body, String contentType) throws IOException {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/v2.0/materials");
        request.setContentType(contentType);
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        ContentCachingRequestWrapper wrapper = new ContentCachingRequestWrapper(request, 0);
        wrapper.getInputStream().readAllBytes();
        return wrapper;
    }

    @Test
    void masksSensitiveKeysIncludingNestedAndArrays() throws IOException {
        String body = """
                {"loginName":"admin","password":"secret-value",
                 "nested":{"accessToken":"tok-1","keep":1},
                 "list":[{"refreshToken":"tok-2","price":3280}]}
                """;
        String sanitized = sanitizer.sanitize(wrapper("POST", body, "application/json"));
        assertThat(sanitized).isNotNull();
        JsonNode node = objectMapper.readTree(sanitized);

        assertThat(node.get("password").asString()).isEqualTo("***");
        assertThat(node.at("/nested/accessToken").asString()).isEqualTo("***");
        assertThat(node.at("/nested/keep").asInt()).isEqualTo(1);
        assertThat(node.at("/list/0/refreshToken").asString()).isEqualTo("***");
        assertThat(node.at("/list/0/price").asInt()).isEqualTo(3280);
        assertThat(sanitized).doesNotContain("secret-value").doesNotContain("tok-1").doesNotContain("tok-2");
    }

    @Test
    void keepsStructuredJsonWhenWithinLimit() throws IOException {
        String sanitized = sanitizer.sanitize(wrapper("PUT", "{\"price\":3280}", "application/json"));
        assertThat(objectMapper.readTree(sanitized).get("price").asInt()).isEqualTo(3280);
    }

    @Test
    void wrapsNonJsonBodyAsRaw() throws IOException {
        String sanitized = sanitizer.sanitize(wrapper("POST", "price=3280&password=x", "text/plain"));
        assertThat(objectMapper.readTree(sanitized).get("raw").asString()).contains("price=3280");
    }

    @Test
    void truncatesOversizedBodyAndKeepsValidJson() throws IOException {
        String huge = "{\"remark\":\"" + "a".repeat(20_000) + "\"}";
        String sanitized = sanitizer.sanitize(wrapper("POST", huge, "application/json"));
        assertThat(sanitized.length()).isLessThanOrEqualTo(OperationLogRequestBodySanitizer.MAX_PAYLOAD_CHARS);
        assertThat(objectMapper.readTree(sanitized)).isNotNull();
    }

    @Test
    void findsCacheWrapperEvenWhenSecurityWrapsItAgain() throws IOException {
        // 回归：Spring Security 会在最外层再包一层 wrapper，直接 instanceof 会永远失败，
        // 表现为「请求体与业务单号静默丢失」。必须能从 wrapper 链里找到缓存层。
        ContentCachingRequestWrapper cached = wrapper("POST", "{\"password\":\"p\",\"keep\":1}", "application/json");
        HttpServletRequestWrapper firewalled = new HttpServletRequestWrapper(cached) { };

        String sanitized = sanitizer.sanitize(firewalled);

        assertThat(sanitized).isNotNull();
        JsonNode node = objectMapper.readTree(sanitized);
        assertThat(node.get("password").asString()).isEqualTo("***");
        assertThat(node.get("keep").asInt()).isEqualTo(1);
    }

    @Test
    void ignoresBodylessAndMultipartRequests() throws IOException {
        assertThat(sanitizer.sanitize(wrapper("GET", "{\"a\":1}", "application/json"))).isNull();
        assertThat(sanitizer.sanitize(wrapper("POST", "binary", "multipart/form-data; boundary=x"))).isNull();
    }

    @Test
    void masksPasswordChangeAndResetPayloads() throws IOException {
        String changeBody = "{\"currentPassword\":\"OldPass!234\",\"newPassword\":\"NewPass!567\"}";
        String changeSanitized = sanitizer.sanitize(wrapper("PUT", changeBody, "application/json"));
        JsonNode changeNode = objectMapper.readTree(changeSanitized);
        assertThat(changeNode.get("currentPassword").asString()).isEqualTo("***");
        assertThat(changeNode.get("newPassword").asString()).isEqualTo("***");
        assertThat(changeSanitized).doesNotContain("OldPass!234").doesNotContain("NewPass!567");

        String resetBody = "{\"newPassword\":\"ResetPass!890\"}";
        String resetSanitized = sanitizer.sanitize(wrapper("POST", resetBody, "application/json"));
        JsonNode resetNode = objectMapper.readTree(resetSanitized);
        assertThat(resetNode.get("newPassword").asString()).isEqualTo("***");
        assertThat(resetSanitized).doesNotContain("ResetPass!890");
    }

    @Test
    void masksSensitiveSubstringsExactMatchesAndNestedStructuresWhileKeepingNormalKeys() throws IOException {
        String body = """
                {
                  "old_password": "p1",
                  "confirm-password": "p2",
                  "userPasswd": "p3",
                  "pwd": "p4",
                  "jwt_secret": "s1",
                  "sessionToken": "t1",
                  "api_key": "k1",
                  "x-api-key": "k2",
                  "sessionCookie": "c1",
                  "clientCredential": "cr1",
                  "private_key": "pk1",
                  "rsaPrivateKey": "pk2",
                  "authorization": "Bearer abc",
                  "auth": "raw-auth",
                  "nested": {
                    "currentPassword": "np1",
                    "items": [{"newPassword": "np2", "apiKey": "nk1", "orderNo": "SO-001"}]
                  },
                  "loginName": "alice",
                  "userName": "Alice",
                  "authType": "WEB",
                  "author": "bob",
                  "keyword": "rebar",
                  "publicKey": "pub-123",
                  "price": 3500
                }
                """;

        String sanitized = sanitizer.sanitize(wrapper("POST", body, "application/json"));
        assertThat(sanitized).isNotNull();
        JsonNode node = objectMapper.readTree(sanitized);

        assertThat(node.get("old_password").asString()).isEqualTo("***");
        assertThat(node.get("confirm-password").asString()).isEqualTo("***");
        assertThat(node.get("userPasswd").asString()).isEqualTo("***");
        assertThat(node.get("pwd").asString()).isEqualTo("***");
        assertThat(node.get("jwt_secret").asString()).isEqualTo("***");
        assertThat(node.get("sessionToken").asString()).isEqualTo("***");
        assertThat(node.get("api_key").asString()).isEqualTo("***");
        assertThat(node.get("x-api-key").asString()).isEqualTo("***");
        assertThat(node.get("sessionCookie").asString()).isEqualTo("***");
        assertThat(node.get("clientCredential").asString()).isEqualTo("***");
        assertThat(node.get("private_key").asString()).isEqualTo("***");
        assertThat(node.get("rsaPrivateKey").asString()).isEqualTo("***");
        assertThat(node.get("authorization").asString()).isEqualTo("***");
        assertThat(node.get("auth").asString()).isEqualTo("***");
        assertThat(node.at("/nested/currentPassword").asString()).isEqualTo("***");
        assertThat(node.at("/nested/items/0/newPassword").asString()).isEqualTo("***");
        assertThat(node.at("/nested/items/0/apiKey").asString()).isEqualTo("***");
        assertThat(node.at("/nested/items/0/orderNo").asString()).isEqualTo("SO-001");

        // 非敏感业务键保持明文
        assertThat(node.get("loginName").asString()).isEqualTo("alice");
        assertThat(node.get("userName").asString()).isEqualTo("Alice");
        assertThat(node.get("authType").asString()).isEqualTo("WEB");
        assertThat(node.get("author").asString()).isEqualTo("bob");
        assertThat(node.get("keyword").asString()).isEqualTo("rebar");
        assertThat(node.get("publicKey").asString()).isEqualTo("pub-123");
        assertThat(node.get("price").asInt()).isEqualTo(3500);

        assertThat(sanitized)
                .doesNotContain("p1", "p2", "p3", "p4", "s1", "t1", "k1", "k2",
                        "c1", "cr1", "pk1", "pk2", "Bearer abc", "raw-auth", "np1", "np2", "nk1");
    }
}
