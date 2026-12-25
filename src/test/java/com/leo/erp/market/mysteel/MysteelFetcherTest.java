package com.leo.erp.market.mysteel;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.retry.TransientCallException;
import com.leo.erp.market.QuoteNotPublishedException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link MysteelFetcher} 重试边界测试：用本地 HTTP 服务脚本化响应序列，
 * 断言「哪些失败会重试、重试次数上限、以及重试后仍失败时的对外异常」。
 */
class MysteelFetcherTest {

    private static final String LOGIN_PAGE_HTML = """
            <table id="marketTable" class="table">
              <tr data-sort="sort">
                <td>螺纹钢</td><td>Φ16-25</td><td>HRB400E</td><td>中天</td>
                <td data-type="price"><a class="icon-key"></a></td>
                <td data-type="raise"><a class="icon-key"></a></td>
              </tr>
            </table>
            """;

    private static final String PRICE_PAGE_HTML = """
            <table id="marketTable" k="key" m="mapping">
              <tr data-sort="sort">
                <td>螺纹钢</td><td>Φ16-25</td><td>HRB400E</td><td>中天</td>
                <td data-encrypt-v="A">x</td><td data-encrypt-v="B">x</td>
              </tr>
            </table>
            """;

    /** 按调用次序返回的脚本化响应。 */
    private static final class Script {
        private final List<Response> responses = new CopyOnWriteArrayList<>();
        private final AtomicInteger calls = new AtomicInteger();
        private final Response fallback = new Response(200, "fallback-html");

        Script then(int status, String body) {
            responses.add(new Response(status, body));
            return this;
        }

        private Response next() {
            int index = calls.getAndIncrement();
            return index < responses.size() ? responses.get(index) : fallback;
        }
    }

    private record Response(int status, String body) {
    }

    private HttpServer server;
    private java.util.concurrent.ExecutorService serverExecutor;
    private Script script;
    private final AtomicReference<String> lastReferer = new AtomicReference<>();
    private final AtomicReference<String> lastCookie = new AtomicReference<>();
    private final AtomicInteger loginCalls = new AtomicInteger();

    @BeforeEach
    void startServer() throws IOException {
        script = new Script();
        loginCalls.set(0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverExecutor = java.util.concurrent.Executors.newCachedThreadPool();
        server.setExecutor(serverExecutor);
        server.createContext("/page", exchange -> {
            lastReferer.set(exchange.getRequestHeaders().getFirst("Referer"));
            lastCookie.set(exchange.getRequestHeaders().getFirst("Cookie"));
            Response response = script.next();
            byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(response.status(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/loginJson.jsp", exchange -> {
            loginCalls.incrementAndGet();
            try {
                Thread.sleep(40);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            byte[] body = "loginJsn({\"result\":\"success\"})".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Set-Cookie", "_login_token=token-1; Path=/");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/login_success.jsp", exchange -> {
            byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Set-Cookie", "_MSPASS_SESSION=session-1; Path=/");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        serverExecutor.shutdownNow();
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private String url() {
        return baseUrl() + "/page";
    }

    /** 构造 fetcher；maxAttempts<=1 表示关闭重试，退避固定为 0 以避免测试等待。 */
    private MysteelFetcher fetcher(int maxAttempts) {
        return fetcher(maxAttempts, null);
    }

    private MysteelFetcher fetcher(int maxAttempts, String cookie) {
        MysteelProperties properties = new MysteelProperties();
        properties.setRequestTimeoutMs(3000);
        properties.setCookie(cookie);
        properties.getRetry().setMaxAttempts(maxAttempts);
        properties.getRetry().setInitialBackoffMillis(0L);
        properties.getRetry().setMaxBackoffMillis(0L);
        return new MysteelFetcher(properties);
    }

    private MysteelFetcher fetcherWithLogin(int maxAttempts) {
        MysteelProperties properties = new MysteelProperties();
        properties.setRequestTimeoutMs(3000);
        properties.setUsername("tester");
        properties.setPassword("secret");
        properties.setLoginUrl(baseUrl() + "/loginJson.jsp");
        properties.getRetry().setMaxAttempts(maxAttempts);
        properties.getRetry().setInitialBackoffMillis(0L);
        properties.getRetry().setMaxBackoffMillis(0L);
        return new MysteelFetcher(properties);
    }

    @Test
    void 首次成功时只请求一次() {
        script.then(200, "ok-html");

        assertThat(fetcher(3).fetch(url(), "行情列表页")).isEqualTo("ok-html");
        assertThat(script.calls.get()).isEqualTo(1);
    }

    @Test
    void 服务端5xx后重试并成功() {
        script.then(503, "unavailable").then(200, "ok-html");

        assertThat(fetcher(3).fetch(url(), "行情列表页")).isEqualTo("ok-html");
        assertThat(script.calls.get()).isEqualTo(2);
    }

    @Test
    void 限流429会重试() {
        script.then(429, "too-many").then(200, "ok-html");

        assertThat(fetcher(3).fetch(url(), "行情列表页")).isEqualTo("ok-html");
        assertThat(script.calls.get()).isEqualTo(2);
    }

    @Test
    void 客户端4xx不重试() {
        script.then(404, "not-found");

        assertThatThrownBy(() -> fetcher(3).fetch(url(), "行情列表页"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("HTTP 404");
        assertThat(script.calls.get()).isEqualTo(1);
    }

    @Test
    void 登录占位页且未配置账号时给出业务错误() {
        script.then(200, LOGIN_PAGE_HTML);

        assertThatThrownBy(() -> fetcher(1).fetch(url(), "行情文章"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("需要登录");
    }

    @Test
    void Cookie失效时使用账号密码自动登录并重试() {
        script.then(200, LOGIN_PAGE_HTML).then(200, PRICE_PAGE_HTML);

        try (MysteelFetcher fetcher = fetcherWithLogin(1)) {
            String html = fetcher.fetch(url(), "行情文章");

            assertThat(html).contains("marketTable");
            assertThat(lastCookie.get())
                    .contains("_login_token=token-1")
                    .contains("_MSPASS_SESSION=session-1");
            assertThat(script.calls.get()).isEqualTo(2);
            assertThat(loginCalls.get()).isEqualTo(1);
        }
    }

    @Test
    void 并发遇到登录占位页时双重检查只登录一次() throws Exception {
        // 使用独立路径按 Cookie 是否有效返回，模拟两个并发线程同时拿到旧 Cookie 的登录占位页
        java.util.concurrent.CountDownLatch bothSawLoginPage = new java.util.concurrent.CountDownLatch(2);
        server.createContext("/concurrent-page", exchange -> {
            String cookie = exchange.getRequestHeaders().getFirst("Cookie");
            boolean authenticated = cookie != null && cookie.contains("_MSPASS_SESSION=session-1");
            String bodyText = authenticated ? PRICE_PAGE_HTML : LOGIN_PAGE_HTML;
            if (!authenticated) {
                bothSawLoginPage.countDown();
                try {
                    bothSawLoginPage.await(2, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] body = bodyText.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });

        try (MysteelFetcher fetcher = fetcherWithLogin(1);
             var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            String targetUrl = baseUrl() + "/concurrent-page";
            var f1 = pool.submit(() -> fetcher.fetch(targetUrl, "行情文章1"));
            var f2 = pool.submit(() -> fetcher.fetch(targetUrl, "行情文章2"));

            assertThat(f1.get(5, java.util.concurrent.TimeUnit.SECONDS)).contains("data-encrypt-v");
            assertThat(f2.get(5, java.util.concurrent.TimeUnit.SECONDS)).contains("data-encrypt-v");
            assertThat(loginCalls.get()).isEqualTo(1);
        }
    }

    @Test
    void 风控页会重试且重试成功时返回正常内容() {
        script.then(200, "<html>请完成安全验证</html>").then(200, "ok-html");

        assertThat(fetcher(3).fetch(url(), "行情列表页")).isEqualTo("ok-html");
        assertThat(script.calls.get()).isEqualTo(2);
    }

    @Test
    void 空响应会重试() {
        script.then(200, "").then(200, "ok-html");

        assertThat(fetcher(3).fetch(url(), "行情列表页")).isEqualTo("ok-html");
        assertThat(script.calls.get()).isEqualTo(2);
    }

    @Test
    void 重试次数用尽后抛出业务异常并标注尝试次数() {
        script.then(500, "boom").then(500, "boom").then(500, "boom");

        assertThatThrownBy(() -> fetcher(3).fetch(url(), "行情列表页"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("HTTP 500")
                .hasMessageContaining("已尝试 3 次");
        assertThat(script.calls.get()).isEqualTo(3);
    }

    @Test
    void 关闭重试时5xx立即失败() {
        script.then(500, "boom");

        assertThatThrownBy(() -> fetcher(1).fetch(url(), "行情列表页"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("HTTP 500");
        assertThat(script.calls.get()).isEqualTo(1);
    }

    @Test
    void 自定义内容校验触发重试并在重试成功后返回() {
        script.then(200, "short").then(200, "x".repeat(12000));
        MysteelFetcher fetcher = fetcher(3);

        String html = fetcher.fetch(url(), "行情列表页", content -> {
            if (content.length() < 10000) {
                throw new TransientCallException("列表页内容不完整(长度 " + content.length() + "), 疑似被截断");
            }
        });

        assertThat(html).hasSize(12000);
        assertThat(script.calls.get()).isEqualTo(2);
    }

    @Test
    void 自定义内容校验始终不通过时用尽重试并抛出校验消息() {
        script.then(200, "short");

        assertThatThrownBy(() -> fetcher(2).fetch(url(), "行情列表页", content -> {
            throw new TransientCallException("内容不完整");
        }))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("内容不完整")
                .hasMessageContaining("已尝试 2 次");
        assertThat(script.calls.get()).isEqualTo(2);
    }

    @Test
    void 内容为空的校验结果上报为未发布报价异常() {
        script.then(200, "short");

        assertThatThrownBy(() -> fetcher(2).fetch(url(), "行情列表页", content -> {
            throw new TransientCallException(TransientCallException.Reason.CONTENT_EMPTY, "该日无行情");
        }))
                .isInstanceOf(QuoteNotPublishedException.class)
                .hasMessageContaining("该日无行情")
                .hasMessageContaining("已尝试 2 次");
    }

    @Test
    void 配置Cookie时请求携带会话Cookie() {
        script.then(200, "ok-html");

        fetcher(3, "mysteel_session=abc; uid=42").fetch(url(), "行情列表页");

        assertThat(lastCookie.get()).isEqualTo("mysteel_session=abc; uid=42");
    }

    @Test
    void 请求携带Referer() {
        script.then(200, "ok-html");

        fetcher(3).fetch(url(), "行情列表页");

        assertThat(lastReferer.get()).isEqualTo("https://hangzhou.mysteel.com/");
    }

    @Test
    void 仅429与5xx视为可重试状态() {
        assertThat(MysteelFetcher.isRetryableStatus(429)).isTrue();
        assertThat(MysteelFetcher.isRetryableStatus(500)).isTrue();
        assertThat(MysteelFetcher.isRetryableStatus(503)).isTrue();
        assertThat(MysteelFetcher.isRetryableStatus(400)).isFalse();
        assertThat(MysteelFetcher.isRetryableStatus(403)).isFalse();
        assertThat(MysteelFetcher.isRetryableStatus(404)).isFalse();
        assertThat(MysteelFetcher.isRetryableStatus(200)).isFalse();
    }

    @Test
    void 识别风控页标记() {
        MysteelFetcher fetcher = fetcher(1);

        assertThat(fetcher.looksLikeRiskControl("<html>安全验证</html>")).isTrue();
        assertThat(fetcher.looksLikeRiskControl("<html>normal</html>")).isFalse();
        assertThat(fetcher.looksLikeRiskControl(null)).isFalse();
    }
}
