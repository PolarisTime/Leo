package com.leo.erp.market.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.market.QuoteNotPublishedException;
import com.leo.erp.market.domain.entity.SteelArticle;
import com.leo.erp.market.mysteel.MysteelClient;
import com.leo.erp.market.mysteel.MysteelProperties;
import com.leo.erp.market.repository.SteelArticleRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SteelQuoteSyncServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 9, 9);
    private static final String ARTICLE_URL = "https://jiancai.mysteel.com/m/26090915/X.html";
    private static final String MORNING_URL = "https://jiancai.mysteel.com/m/26090910/M.html";

    @Mock
    private MysteelClient mysteelClient;

    @Mock
    private SteelQuoteStore steelQuoteStore;

    @Mock
    private SteelArticleRepository articleRepository;

    @Mock
    private SteelQuoteClosedDayService closedDayService;

    @Test
    void sync_fetchesAndImportsNewArticle() {
        SteelQuoteSyncService service = service();
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(ARTICLE_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(ARTICLE_URL)).thenReturn("<html>行情</html>");
        SteelArticle stored = article();
        when(steelQuoteStore.persistArticle(ARTICLE_URL, "<html>行情</html>", "杭州")).thenReturn(stored);

        SteelQuoteSyncService.SyncResult result = service.sync(DATE);

        assertThat(result.created()).isTrue();
        assertThat(result.articleId()).isEqualTo(100L);
        assertThat(result.articleUrl()).isEqualTo(ARTICLE_URL);
        assertThat(result.articleDate()).isEqualTo("2026-09-09");
        assertThat(result.articleTime()).isEqualTo("1540");
        assertThat(result.period()).isEqualTo("下午");
        assertThat(result.rowCount()).isEqualTo(540);
    }

    @Test
    void sync_isIdempotentForKnownArticle() {
        SteelQuoteSyncService service = service();
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(ARTICLE_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.of(article()));

        SteelQuoteSyncService.SyncResult result = service.sync(DATE);

        assertThat(result.created()).isFalse();
        verify(mysteelClient, never()).fetchArticle(anyString());
        verify(steelQuoteStore, never()).persistArticle(anyString(), anyString(), anyString());
    }

    @Test
    void sync_rejectsMissingArticle() {
        SteelQuoteSyncService service = service();
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of());

        // 该日无行情文章属于「休市/未发布」而不是故障：单独抛 QuoteNotPublishedException，
        // 供补数记为跳过；对外仍是业务异常(4220)，HTTP 契约不变。
        assertThatThrownBy(() -> service.sync(DATE))
                .isInstanceOf(QuoteNotPublishedException.class)
                .hasMessageContaining("未发布");
    }

    @Test
    void sync_reportsLoginRequiredPageAsBusinessError() {
        SteelQuoteSyncService service = service();
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(ARTICLE_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(ARTICLE_URL)).thenReturn("""
                <table id="marketTable" class="table">
                  <tr data-sort="sort">
                    <td>螺纹钢</td><td>Φ16-25</td><td>HRB400E</td><td>中天</td>
                    <td data-type="price"><a class="icon-key"></a></td>
                    <td data-type="raise"><a class="icon-key"></a></td>
                    <td></td>
                  </tr>
                </table>
                """);

        // 登录占位页不是 500 故障：给用户可操作的业务错误，并提示配置 Cookie。
        assertThatThrownBy(() -> service.sync(DATE))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("登录可见")
                .hasMessageContaining("LEO_MARKET_STEEL_QUOTE_COOKIE");
        verify(steelQuoteStore, never()).persistArticle(anyString(), anyString(), anyString());
    }

    @Test
    void sync_rejectsRiskControlPage() {
        SteelQuoteSyncService service = service();
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(ARTICLE_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(ARTICLE_URL)).thenReturn("请完成安全验证");

        assertThatThrownBy(() -> service.sync(DATE))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("安全验证");
        verify(steelQuoteStore, never()).persistArticle(anyString(), anyString(), anyString());
    }

    @Test
    void syncAll_withPeriods_onlyImportsRequestedPeriods() {
        SteelQuoteSyncService service = service();
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(ARTICLE_URL), entry(MORNING_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.empty());
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(MORNING_URL)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(ARTICLE_URL)).thenReturn(articleHtml("15:40"));
        when(mysteelClient.fetchArticle(MORNING_URL)).thenReturn(articleHtml("10:30"));
        when(steelQuoteStore.persistArticle(ARTICLE_URL, articleHtml("15:40"), "杭州")).thenReturn(article());

        List<SteelQuoteSyncService.SyncResult> results = service.syncAll(DATE, List.of("下午"));

        assertThat(results).hasSize(1);
        assertThat(results.get(0).period()).isEqualTo("下午");
        verify(steelQuoteStore, never()).persistArticle(eq(MORNING_URL), anyString(), anyString());
    }

    @Test
    void syncAll_withPeriods_importsEveryRequestedPeriod() {
        SteelQuoteSyncService service = service();
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(ARTICLE_URL), entry(MORNING_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.empty());
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(MORNING_URL)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(ARTICLE_URL)).thenReturn(articleHtml("15:40"));
        when(mysteelClient.fetchArticle(MORNING_URL)).thenReturn(articleHtml("10:30"));
        SteelArticle morning = article();
        morning.setPeriod("上午");
        when(steelQuoteStore.persistArticle(eq(ARTICLE_URL), anyString(), anyString())).thenReturn(article());
        when(steelQuoteStore.persistArticle(eq(MORNING_URL), anyString(), anyString())).thenReturn(morning);

        List<SteelQuoteSyncService.SyncResult> results = service.syncAll(DATE, List.of("上午", "下午"));

        assertThat(results).extracting(SteelQuoteSyncService.SyncResult::period)
                .containsExactlyInAnyOrder("上午", "下午");
    }

    @Test
    void syncAll_withPeriods_throwsWhenNoArticleMatches() {
        SteelQuoteSyncService service = service();
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(MORNING_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(MORNING_URL)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(MORNING_URL)).thenReturn(articleHtml("10:30"));

        assertThatThrownBy(() -> service.syncAll(DATE, List.of("下午")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("所选时段");
        verify(steelQuoteStore, never()).persistArticle(anyString(), anyString(), anyString());
    }

    @Test
    void syncAll_withPeriods_skipsExistingArticleOfOtherPeriod() {
        SteelQuoteSyncService service = service();
        SteelArticle morning = article();
        morning.setPeriod("上午");
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(ARTICLE_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.of(morning));

        assertThatThrownBy(() -> service.syncAll(DATE, List.of("下午")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("所选时段");
        verify(mysteelClient, never()).fetchArticle(anyString());
    }

    @Test
    void syncAll_rejectsUnknownPeriod() {
        SteelQuoteSyncService service = service();

        assertThatThrownBy(() -> service.syncAll(DATE, List.of("晚上")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未知时段");
        verify(mysteelClient, never()).findArticles(any(LocalDate.class));
    }

    @Test
    void backfill_该日无行情记为跳过而不是失败() {
        SteelQuoteSyncService service = service();
        // 周六: 没有发布行情 -> 跳过; 周日(调休补班): 有行情 -> 成功。
        LocalDate saturday = LocalDate.of(2026, 9, 19);
        LocalDate sunday = LocalDate.of(2026, 9, 20);
        when(mysteelClient.findArticles(saturday)).thenReturn(List.of());
        when(mysteelClient.findArticles(sunday)).thenReturn(List.of(entry(ARTICLE_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(ARTICLE_URL)).thenReturn(articleHtml("15:40"));
        when(steelQuoteStore.persistArticle(eq(ARTICLE_URL), anyString(), eq("杭州"))).thenReturn(article());

        SteelQuoteSyncService.BackfillResult result = service.backfill(saturday, sunday);

        assertThat(result.syncedDays()).isEqualTo(1);
        assertThat(result.skippedDays()).isEqualTo(1);
        assertThat(result.skippedDates()).containsExactly(saturday);
        assertThat(result.failedDays()).isZero();
        assertThat(result.failures()).isEmpty();
    }

    @Test
    void backfill_不再盲跳周末() {
        SteelQuoteSyncService service = service();
        LocalDate saturday = LocalDate.of(2026, 9, 19);
        when(mysteelClient.findArticles(saturday)).thenReturn(List.of());

        service.backfill(saturday, saturday);

        // 周末照常发起查询: 是否入库由站点发布情况决定, 而不是由本地星期规则丢弃。
        verify(mysteelClient).findArticles(saturday);
    }

    @Test
    void backfill_真失败仍进失败清单() {
        SteelQuoteSyncService service = service();
        LocalDate day = LocalDate.of(2026, 9, 9);
        when(mysteelClient.findArticles(day))
                .thenThrow(new BusinessException(com.leo.erp.common.error.ErrorCode.BUSINESS_ERROR, "HTTP 500"));

        SteelQuoteSyncService.BackfillResult result = service.backfill(day, day);

        assertThat(result.failedDays()).isEqualTo(1);
        assertThat(result.skippedDays()).isZero();
        assertThat(result.failures()).hasSize(1);
        assertThat(result.failures().get(0).message()).contains("HTTP 500");
    }

    private String articleHtml(String time) {
        return "<html><title>2026年9月9日(" + time + ")杭州市场建筑钢材价格行情</title></html>";
    }

    @Test
    void 该日站点未发布时记为休市日() {
        SteelQuoteSyncService service = service();
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of());

        assertThatThrownBy(() -> service.syncAll(DATE))
                .isInstanceOf(QuoteNotPublishedException.class);

        // 节假日/调休无法由前端按周末推算, 必须在判定"未发布"的这一刻落库
        verify(closedDayService).recordClosedDay(eq(SteelQuoteStore.SOURCE_MYSTEEL), eq("杭州"),
                eq(DATE), anyString());
    }

    @Test
    void 抓到行情后撤销该日的休市标记() {
        SteelQuoteSyncService service = service();
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(ARTICLE_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(ARTICLE_URL)).thenReturn("<html>行情</html>");
        when(steelQuoteStore.persistArticle(ARTICLE_URL, "<html>行情</html>", "杭州")).thenReturn(article());

        service.sync(DATE);

        // 自愈: 该日既然有行情, 旧的休市结论必须撤销, 否则会长期压制真实数据
        verify(closedDayService).clearClosedDay(SteelQuoteStore.SOURCE_MYSTEEL, "杭州", DATE);
        verify(closedDayService, never()).recordClosedDay(anyString(), anyString(), any(), anyString());
    }

    @Test
    void syncAll_isolatesSingleMalformedArticleAndSyncsRemainingArticles() {
        SteelQuoteSyncService service = service();
        String malformedUrl = "https://jiancai.mysteel.com/m/26090911/BAD.html";
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(malformedUrl), entry(ARTICLE_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(malformedUrl)).thenReturn(Optional.empty());
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(malformedUrl)).thenReturn("<html><h1>异常标题无时间</h1></html>");
        when(mysteelClient.fetchArticle(ARTICLE_URL)).thenReturn(articleHtml("15:40"));
        when(steelQuoteStore.persistArticle(ARTICLE_URL, articleHtml("15:40"), "杭州")).thenReturn(article());

        List<SteelQuoteSyncService.SyncResult> results = service.syncAll(DATE, List.of("下午"));

        assertThat(results).hasSize(1);
        assertThat(results.get(0).articleUrl()).isEqualTo(ARTICLE_URL);
        verify(steelQuoteStore, never()).persistArticle(eq(malformedUrl), anyString(), anyString());
    }

    @Test
    void syncAll_withoutPeriods_isolatesPersistParseFailure() {
        SteelQuoteSyncService service = service();
        String malformedUrl = "https://jiancai.mysteel.com/m/26090911/BAD.html";
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(malformedUrl), entry(ARTICLE_URL)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(malformedUrl)).thenReturn(Optional.empty());
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(malformedUrl)).thenReturn("<html><h1>异常标题无时间</h1></html>");
        when(mysteelClient.fetchArticle(ARTICLE_URL)).thenReturn(articleHtml("15:40"));
        when(steelQuoteStore.persistArticle(eq(malformedUrl), anyString(), eq("杭州")))
                .thenThrow(new IllegalStateException("无法从文章解析行情时间，原始标题: 异常标题无时间"));
        when(steelQuoteStore.persistArticle(eq(ARTICLE_URL), anyString(), eq("杭州"))).thenReturn(article());

        List<SteelQuoteSyncService.SyncResult> results = service.syncAll(DATE);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).articleUrl()).isEqualTo(ARTICLE_URL);
    }

    @Test
    void syncAll_dec18MorningArticleWithoutTimeInTitle_resolvesMorningPeriodAndImports() {
        SteelQuoteSyncService service = service();
        LocalDate dec18 = LocalDate.of(2026, 12, 18);
        String morningUrl = "https://jiancai.mysteel.com/m/26121809/B0F16B99446FE5D5.html";
        String noonUrl = "https://jiancai.mysteel.com/m/26121811/72B4E7DF9FBD1485.html";
        String morningHtml = """
                <html>
                  <h1 class="content-title">2026年12月18日杭州市场建筑钢材价格行情</h1>
                  <span class="content-info-text publish-time">2026-12-18 09:40</span>
                </html>
                """;
        String noonHtml = """
                <html>
                  <h1 class="content-title">2026年12月18日(11:50)杭州市场建筑钢材价格行情</h1>
                  <span class="content-info-text publish-time">2026-12-18 11:52</span>
                </html>
                """;
        SteelArticle morningArticle = article();
        morningArticle.setArticleUrl(morningUrl);
        morningArticle.setArticleDate(dec18);
        morningArticle.setArticleTime("0940");
        morningArticle.setTitle("2026年12月18日杭州市场建筑钢材价格行情");
        morningArticle.setPeriod("上午");

        MysteelClient.ArticleEntry morningEntry = new MysteelClient.ArticleEntry(
                morningUrl, "12月18日杭州市场建筑钢材价格行情", java.time.LocalDateTime.of(2026, 12, 18, 9, 40));
        when(mysteelClient.findArticles(dec18)).thenReturn(List.of(entry(noonUrl), morningEntry));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(noonUrl)).thenReturn(Optional.empty());
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(morningUrl)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(noonUrl)).thenReturn(noonHtml);
        when(mysteelClient.fetchArticle(morningUrl)).thenReturn(morningHtml);
        when(steelQuoteStore.persistArticle(eq(morningUrl), eq(morningHtml), eq("杭州"), any()))
                .thenReturn(morningArticle);

        List<SteelQuoteSyncService.SyncResult> results = service.syncAll(dec18, List.of("上午"));

        assertThat(results).hasSize(1);
        assertThat(results.get(0).articleUrl()).isEqualTo(morningUrl);
        assertThat(results.get(0).articleTime()).isEqualTo("0940");
        assertThat(results.get(0).period()).isEqualTo("上午");
        verify(steelQuoteStore, never()).persistArticle(eq(noonUrl), anyString(), anyString());
    }

    @Test
    void syncByUrl_normalizesUrlAndImportsSingleArticle() {
        SteelQuoteSyncService service = service();
        String rawUrl = "http://jiancai.mysteel.com/m/26090915/X.html?from=wechat#top";
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(ARTICLE_URL)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(ARTICLE_URL)).thenReturn(articleHtml("15:40"));
        when(steelQuoteStore.persistArticle(ARTICLE_URL, articleHtml("15:40"), "杭州")).thenReturn(article());

        SteelQuoteSyncService.SyncResult result = service.syncByUrl(rawUrl);

        assertThat(result.created()).isTrue();
        assertThat(result.articleUrl()).isEqualTo(ARTICLE_URL);
        verify(mysteelClient).fetchArticle(ARTICLE_URL);
    }

    @Test
    void syncByUrl_rejectsNonMysteelUrlBeforeFetching() {
        SteelQuoteSyncService service = service();

        assertThatThrownBy(() -> service.syncByUrl("http://127.0.0.1:8080/internal.html"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("mysteel.com");
        verify(mysteelClient, never()).fetchArticle(anyString());
    }

    @Test
    void syncAll_whenAllArticlesUnparseable_throwsBusinessExceptionWithRawTitle() {
        SteelQuoteSyncService service = service();
        String malformedUrl = "https://jiancai.mysteel.com/m/26090911/BAD.html";
        when(mysteelClient.findArticles(DATE)).thenReturn(List.of(entry(malformedUrl)));
        when(articleRepository.findByArticleUrlAndDeletedFlagFalse(malformedUrl)).thenReturn(Optional.empty());
        when(mysteelClient.fetchArticle(malformedUrl)).thenReturn("<html><h1>特殊行情简报</h1></html>");

        assertThatThrownBy(() -> service.syncAll(DATE, List.of("下午")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无法从行情文章解析发布时段")
                .hasMessageContaining("特殊行情简报");
    }

    private static MysteelClient.ArticleEntry entry(String url) {
        return new MysteelClient.ArticleEntry(url, "", null);
    }

    private SteelQuoteSyncService service() {
        MysteelProperties properties = new MysteelProperties();
        properties.setRateLimitMillis(0);
        return new SteelQuoteSyncService(properties, mysteelClient,
                new com.leo.erp.market.mysteel.MysteelRateLimiter(properties),
                steelQuoteStore, articleRepository, closedDayService);
    }

    private SteelArticle article() {
        SteelArticle article = new SteelArticle();
        article.setId(100L);
        article.setArticleUrl(ARTICLE_URL);
        article.setArticleDate(DATE);
        article.setArticleTime("1540");
        article.setTitle("2026年9月9日(15:40)杭州市场建筑钢材价格行情");
        article.setPeriod("下午");
        article.setRowCount(540);
        article.setMarket("杭州");
        article.setFetchedAt(DATE.atTime(15, 45));
        return article;
    }
}
