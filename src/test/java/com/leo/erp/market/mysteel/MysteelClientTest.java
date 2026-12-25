package com.leo.erp.market.mysteel;

import com.leo.erp.common.retry.TransientCallException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MysteelClientTest {

    private static final String LIST_URL = "https://jiancai.mysteel.com/market/pa228a15472aa0aaaaa1.html";

    @Mock
    private MysteelProperties properties;

    @Mock
    private MysteelFetcher fetcher;

    @InjectMocks
    private MysteelClient client;

    private String listHtmlWith(String... urls) {
        StringBuilder sb = new StringBuilder("x".repeat(12000));
        for (String url : urls) {
            sb.append("<a href=\"").append(url)
                    .append("\" title=\"9月10日杭州市场建筑钢材价格行情\">");
        }
        return sb.toString();
    }

    @Test
    void findArticleUrls_返回当天全部文章并去重() {
        when(properties.getListUrl()).thenReturn(LIST_URL);
        when(fetcher.fetch(anyString(), anyString(), any()))
                .thenReturn(listHtmlWith(
                        "https://jiancai.mysteel.com/m/1.html",
                        "https://jiancai.mysteel.com/m/1.html",
                        "https://jiancai.mysteel.com/m/2.html"));

        List<String> urls = client.findArticleUrls(LocalDate.of(2026, 9, 10));

        assertThat(urls).containsExactly(
                "https://jiancai.mysteel.com/m/1.html",
                "https://jiancai.mysteel.com/m/2.html");
    }

    @Test
    void findArticleUrls_按目标日期查询列表页而不是读第一页() {
        when(properties.getListUrl()).thenReturn(LIST_URL);
        when(fetcher.fetch(anyString(), anyString(), any())).thenReturn(listHtmlWith(
                "https://jiancai.mysteel.com/m/1.html"));

        client.findArticleUrls(LocalDate.of(2026, 8, 10));

        // 列表页第 1 页只覆盖最近约 17 个交易日，历史日期必须靠日期过滤定位。
        verify(fetcher).fetch(eq(LIST_URL + "?startTime=2026-08-10&endTime=2026-08-10"), anyString(), any());
    }

    @Test
    void 相同日期的列表页短时缓存避免重复请求() {
        when(properties.getListUrl()).thenReturn(LIST_URL);
        when(fetcher.fetch(anyString(), anyString(), any())).thenReturn(listHtmlWith(
                "https://jiancai.mysteel.com/m/1.html"));

        client.findArticleUrls(LocalDate.of(2026, 9, 10));
        client.findArticleUrls(LocalDate.of(2026, 9, 10));

        verify(fetcher, times(1)).fetch(anyString(), anyString(), any());
    }

    @Test
    void 不同日期不复用缓存() {
        when(properties.getListUrl()).thenReturn(LIST_URL);
        when(fetcher.fetch(anyString(), anyString(), any())).thenReturn(listHtmlWith(
                "https://jiancai.mysteel.com/m/1.html"));

        client.findArticleUrls(LocalDate.of(2026, 9, 10));
        client.findArticleUrls(LocalDate.of(2026, 9, 11));

        verify(fetcher, times(2)).fetch(anyString(), anyString(), any());
    }

    @Test
    void 列表页被截断时交给传输层重试判定() {
        when(properties.getListUrl()).thenReturn(LIST_URL);
        when(fetcher.fetch(anyString(), anyString(), any())).thenReturn(listHtmlWith(
                "https://jiancai.mysteel.com/m/1.html"));

        client.findArticleUrls(LocalDate.of(2026, 9, 10));

        Consumer<String> check = capturedContentCheck();
        // 正常页面(含「该日无行情」的正常空结果): 校验通过, 是否跳过由调用方按文章数判定。
        assertThatCode(() -> check.accept("x".repeat(12000))).doesNotThrowAnyException();
        // 被截断的短页面: 抛可重试的瞬时失败, 由传输层在同一个预算内重试。
        assertThatThrownBy(() -> check.accept("被截断的短页面"))
                .isInstanceOf(TransientCallException.class)
                .hasMessageContaining("长度");
    }

    @Test
    void 日期过滤地址拼接正确() {
        assertThat(MysteelClient.urlFor(LIST_URL, LocalDate.of(2026, 8, 10)))
                .isEqualTo(LIST_URL + "?startTime=2026-08-10&endTime=2026-08-10");
        assertThat(MysteelClient.urlFor(LIST_URL + "?keyWord=", LocalDate.of(2026, 8, 10)))
                .isEqualTo(LIST_URL + "?keyWord=&startTime=2026-08-10&endTime=2026-08-10");
    }

    @Test
    void findArticleUrls_兼容12月18日上午缺时间标题与多种变体() {
        when(properties.getListUrl()).thenReturn(LIST_URL);
        String html = "x".repeat(12000) + """
                <ul class="nlist">
                  <li>
                    <span class="date">2026-12-18 15:39</span>
                    ·<a href="https://jiancai.mysteel.com/m/26121815/950F6C2C01BBCBBD.html" title="12月18日(15:40)杭州市场建筑钢材价格行情" target="_blank">12月18日(15:40)杭州市场建筑钢材价格行情</a>
                  </li>
                  <li>
                    <span class="date">2026-12-18 11:52</span>
                    ·<a title="12月18日（11:50）杭州建筑钢材价格行情（更新）" href="https://jiancai.mysteel.com/m/26121811/72B4E7DF9FBD1485.html" target="_blank">12月18日（11:50）杭州建筑钢材价格行情（更新）</a>
                  </li>
                  <li>
                    <span class="date">2026-12-18 09:40</span>
                    ·<a href="https://jiancai.mysteel.com/m/26121809/B0F16B99446FE5D5.html" title="12月18日杭州市场建筑钢材价格行情" target="_blank">12月18日杭州市场建筑钢材价格行情</a>
                  </li>
                  <li>
                    <span class="date">2026-12-18 09:35</span>
                    ·<a href="https://jiancai.mysteel.com/m/26121809/FALLBACK.html" target="_blank">杭州市场建筑钢材早盘报价</a>
                  </li>
                </ul>
                """;
        when(fetcher.fetch(anyString(), anyString(), any())).thenReturn(html);

        List<String> urls = client.findArticleUrls(LocalDate.of(2026, 12, 18));

        assertThat(urls).containsExactly(
                "https://jiancai.mysteel.com/m/26121815/950F6C2C01BBCBBD.html",
                "https://jiancai.mysteel.com/m/26121811/72B4E7DF9FBD1485.html",
                "https://jiancai.mysteel.com/m/26121809/B0F16B99446FE5D5.html",
                "https://jiancai.mysteel.com/m/26121809/FALLBACK.html");
    }

    @Test
    void findArticleUrls_兼容补零日期且不误匹配跨月与非行情文章() {
        when(properties.getListUrl()).thenReturn(LIST_URL);
        String html = "x".repeat(12000) + """
                <ul class="nlist">
                  <li>
                    <span class="date">2026-02-18 09:40</span>
                    ·<a href="https://jiancai.mysteel.com/m/26021809/OK.html" title="02月18日杭州市场建筑钢材价格行情"></a>
                  </li>
                  <li>
                    <span class="date">2026-12-18 09:40</span>
                    ·<a href="https://jiancai.mysteel.com/m/26121809/WRONG_MONTH.html" title="12月18日杭州市场建筑钢材价格行情"></a>
                  </li>
                  <li>
                    <span class="date">2026-02-18 10:00</span>
                    ·<a href="https://jiancai.mysteel.com/m/26021810/ENGINEERING.html" title="2月18日杭州市场建筑钢材工程采购价格行情"></a>
                  </li>
                  <li>
                    <span class="date">2026-02-18 10:10</span>
                    ·<a href="https://jiancai.mysteel.com/m/26021810/ADJUST.html" title="2月18日杭州市场建筑钢材调价汇总"></a>
                  </li>
                </ul>
                """;
        when(fetcher.fetch(anyString(), anyString(), any())).thenReturn(html);

        List<String> urls = client.findArticleUrls(LocalDate.of(2026, 2, 18));

        assertThat(urls).containsExactly("https://jiancai.mysteel.com/m/26021809/OK.html");
    }

    @Test
    void findArticles_专属列表按机器日期收录并透传发布时间_不依赖编辑手打标题文案() {
        when(properties.getListUrl()).thenReturn(LIST_URL);
        String html = "x".repeat(12000) + """
                <ul class="nlist">
                  <li>
                    <span class="date">2026-12-26 09:38</span>
                    ·<a href="https://jiancai.mysteel.com/m/26122609/WEIRD.html" title="杭城早盘最新报价" target="_blank">杭城早盘最新报价</a>
                  </li>
                  <li>
                    <span class="date">2026-12-26 10:05</span>
                    ·<a href="https://jiancai.mysteel.com/m/26122610/EXCLUDED.html" title="杭城钢厂调价汇总" target="_blank">杭城钢厂调价汇总</a>
                  </li>
                </ul>
                """;
        when(fetcher.fetch(anyString(), anyString(), any())).thenReturn(html);

        List<MysteelClient.ArticleEntry> entries = client.findArticles(LocalDate.of(2026, 12, 26));

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).url()).isEqualTo("https://jiancai.mysteel.com/m/26122609/WEIRD.html");
        assertThat(entries.get(0).listTitle()).isEqualTo("杭城早盘最新报价");
        assertThat(entries.get(0).listPublishedAt()).isEqualTo(java.time.LocalDateTime.of(2026, 12, 26, 9, 38));
    }

    @Test
    void validateArticleUrl_归一化合法链接并拦截SSRF与非法路径() {
        assertThat(MysteelClient.validateArticleUrl(
                "http://JIANCAI.MYSTEEL.COM/m/26121809/B0F16B99446FE5D5.html?from=share#top"))
                .isEqualTo("https://jiancai.mysteel.com/m/26121809/B0F16B99446FE5D5.html");

        for (String badUrl : List.of(
                "",
                "http://127.0.0.1/m/26121809/A.html",
                "https://evil.com/m/26121809/A.html",
                "https://jiancai.mysteel.com@evil.com/m/26121809/A.html",
                "https://jiancai.mysteel.com:8443/m/26121809/A.html",
                "https://jiancai.mysteel.com/m/../secret.html",
                "https://jiancai.mysteel.com/m/26121809/noext",
                "ftp://jiancai.mysteel.com/m/26121809/A.html")) {
            assertThatThrownBy(() -> MysteelClient.validateArticleUrl(badUrl))
                    .isInstanceOf(com.leo.erp.common.error.BusinessException.class);
        }
    }

    /** 取出客户端传给传输层的内容校验函数。 */
    @SuppressWarnings("unchecked")
    private Consumer<String> capturedContentCheck() {
        ArgumentCaptor<Consumer<String>> captor = ArgumentCaptor.forClass(Consumer.class);
        verify(fetcher).fetch(anyString(), anyString(), captor.capture());
        return captor.getValue();
    }
}
