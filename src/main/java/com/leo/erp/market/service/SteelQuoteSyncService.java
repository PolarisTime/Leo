package com.leo.erp.market.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.DateTimeFormatSupport;
import com.leo.erp.market.domain.entity.SteelArticle;
import com.leo.erp.market.mysteel.MysteelArticleParser;
import com.leo.erp.market.mysteel.MysteelClient;
import com.leo.erp.market.mysteel.MysteelRateLimiter;
import com.leo.erp.market.mysteel.MysteelProperties;
import com.leo.erp.market.QuoteNotPublishedException;
import com.leo.erp.market.mysteel.TradingPeriod;
import com.leo.erp.market.repository.SteelArticleRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 行情同步编排: 查找文章 -> 下载 -> 事务入库。
 * 数据库操作委托 SteelQuoteStore(独立事务), 本类不做事务。
 */
@Slf4j
@Service
public class SteelQuoteSyncService {

    private final MysteelProperties properties;
    private final MysteelClient mysteelClient;
    private final MysteelRateLimiter rateLimiter;
    private final SteelQuoteStore steelQuoteStore;
    private final SteelArticleRepository articleRepository;
    private final SteelQuoteClosedDayService closedDayService;

    public SteelQuoteSyncService(MysteelProperties properties, MysteelClient mysteelClient,
                                 MysteelRateLimiter rateLimiter, SteelQuoteStore steelQuoteStore,
                                 SteelArticleRepository articleRepository,
                                 SteelQuoteClosedDayService closedDayService) {
        this.properties = properties;
        this.mysteelClient = mysteelClient;
        this.rateLimiter = rateLimiter;
        this.steelQuoteStore = steelQuoteStore;
        this.articleRepository = articleRepository;
        this.closedDayService = closedDayService;
    }

    /** 同步结果。 */
    public record SyncResult(Long articleId, String articleUrl, String articleDate, String articleTime,
                             String period, int rowCount, boolean created) {
    }

    /** 同步指定日期最新行情文章; 文章已入库时直接返回既有结果(幂等)。 */
    public SyncResult sync(LocalDate date) {
        rateLimiter.acquire();
        MysteelClient.ArticleEntry article = mysteelClient.findArticles(date).stream().findFirst()
                .orElseThrow(() -> recordAndNotPublished(date, Set.of()));
        return syncArticle(article, Set.of());
    }

    /** 按指定 Mysteel 文章链接直接导入单篇行情; 同一规范化 URL 已入库时幂等返回。 */
    public SyncResult syncByUrl(String articleUrl) {
        String normalizedUrl = MysteelClient.validateArticleUrl(articleUrl);
        return syncArticle(new MysteelClient.ArticleEntry(normalizedUrl, "", null), Set.of());
    }

    /** 同步指定日期当天所有行情文章(覆盖上午/中午/下午), 返回各文章结果。 */
    public List<SyncResult> syncAll(LocalDate date) {
        return syncAll(date, Set.of());
    }

    /**
     * 同步指定日期当天行情文章, 可按时段过滤(上午/中午/下午), 返回命中文章结果。
     * <p>
     * {@code periods} 为空表示全部时段; 非空时仅入库命中时段的文章, 其余跳过。
     * 时段由文章标题/发布时间元数据推导, 需抓取文章后才能判定。
     *
     * @throws QuoteNotPublishedException 当日站点未发布行情文章(休市/节假日)
     * @throws BusinessException          所选时段均无对应文章
     */
    public List<SyncResult> syncAll(LocalDate date, Collection<String> periods) {
        Set<String> requestedPeriods = normalizePeriods(periods);
        List<MysteelClient.ArticleEntry> articles = mysteelClient.findArticles(date);
        if (articles.isEmpty()) {
            throw recordAndNotPublished(date, requestedPeriods);
        }
        List<SyncResult> results = new ArrayList<>(articles.size());
        BusinessException lastParseFailure = null;
        for (MysteelClient.ArticleEntry entry : articles) {
            try {
                SyncResult result = syncArticle(entry, requestedPeriods);
                if (result != null) {
                    results.add(result);
                }
            } catch (ArticleParseException ex) {
                lastParseFailure = ex;
                log.warn("单篇行情文章解析失败，跳过并继续同步其余文章: date={}, url={}, reason={}",
                        date, entry.url(), ex.getMessage());
            }
        }
        if (results.isEmpty()) {
            if (lastParseFailure != null) {
                throw lastParseFailure;
            }
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    DateTimeFormatSupport.displayDate(date) + " 未找到所选时段("
                            + String.join("/", requestedPeriods) + ")的行情文章");
        }
        return results;
    }

    /**
     * 该日无行情文章：站点正常响应但没有发布，属于「休市/节假日」而不是故障，
     * 因此单独抛 {@link QuoteNotPublishedException}，让补数记为跳过而非失败。
     *
     * <p>同时把该日记为休市日: 覆盖矩阵需要区分「本来就没有行情」与「该有行情却漏了」,
     * 而节假日/调休无法由前端按周末推算, 只能在这里落库。当天不记录(站点尚未发布属正常中间态)。</p>
     */
    private QuoteNotPublishedException recordAndNotPublished(LocalDate date, Set<String> periods) {
        QuoteNotPublishedException exception = notPublished(date, periods);
        closedDayService.recordClosedDay(SteelQuoteStore.SOURCE_MYSTEEL, properties.getMarket(),
                date, exception.getMessage());
        return exception;
    }

    private static QuoteNotPublishedException notPublished(LocalDate date, Set<String> periods) {
        String suffix = periods.isEmpty() ? "" : "所选时段(" + String.join("/", periods) + ")";
        return new QuoteNotPublishedException(DateTimeFormatSupport.displayDate(date)
                + " 站点未发布杭州市场建筑钢材价格行情文章" + suffix);
    }

    /**
     * 补数: 逐日同步区间内所有时段; 返回成功/跳过/失败天数与总行数。
     *
     * <p><b>不再按周末盲跳：</b>节假日与调休并不服从「周六周日无行情」的直觉
     * （实测 2026-09-20 周日为中秋调休补班、正常发布了 3 篇行情），盲跳会静默漏数且不报错。
     * 现在逐日都查，由站点是否发布决定结果：没有发布就记为跳过。</p>
     */
    public BackfillResult backfill(LocalDate from, LocalDate to) {
        int synced = 0;
        int skipped = 0;
        int failed = 0;
        int totalRows = 0;
        List<LocalDate> skippedDates = new ArrayList<>();
        List<BackfillFailure> failures = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            try {
                List<SyncResult> results = syncAll(date);
                synced++;
                totalRows += results.stream().mapToInt(SyncResult::rowCount).sum();
                log.info("行情补数成功: {} {}", date,
                        results.stream().map(SyncResult::period).distinct().toList());
            } catch (QuoteNotPublishedException ex) {
                skipped++;
                skippedDates.add(date);
                log.info("行情补数跳过(该日无行情): {} - {}", date, ex.getMessage());
            } catch (Exception ex) {
                failed++;
                failures.add(new BackfillFailure(date, ex.getMessage()));
                log.warn("行情补数失败: {} - {}", date, ex.getMessage(), ex);
            }
        }
        log.info("行情补数结束: 成功 {} 天, 跳过 {} 天, 失败 {} 天, 共 {} 行",
                synced, skipped, failed, totalRows);
        return new BackfillResult(from, to, synced, skipped, failed, totalRows, skippedDates, failures);
    }

    /** 补数失败项。 */
    public record BackfillFailure(LocalDate date, String message) {
    }

    /** 补数结果。 */
    public record BackfillResult(LocalDate from, LocalDate to, int syncedDays, int skippedDays, int failedDays,
                                 int totalRows, List<LocalDate> skippedDates, List<BackfillFailure> failures) {
    }

    private SyncResult syncArticle(MysteelClient.ArticleEntry entry, Set<String> requestedPeriods) {
        String articleUrl = entry.url();
        Optional<SteelArticle> existing = articleRepository.findByArticleUrlAndDeletedFlagFalse(articleUrl);
        if (existing.isPresent()) {
            SteelArticle article = existing.get();
            if (!matchesPeriod(article.getPeriod(), requestedPeriods)) {
                return null;
            }
            return toResult(article, false);
        }
        rateLimiter.acquire();
        String articleHtml = mysteelClient.fetchArticle(articleUrl);
        if (articleHtml.contains("安全验证")) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "文章页返回安全验证页(疑似触发IP风控), 请稍后再试");
        }
        if (MysteelArticleParser.requiresLogin(articleHtml)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "Mysteel 行情页已改为登录可见（价格单元格只有登录占位），自动同步无法取数；"
                            + "请配置有效的 Mysteel 登录 Cookie（LEO_MARKET_STEEL_QUOTE_COOKIE）后重试，"
                            + "或改用 SteelX 行情源");
        }
        MysteelArticleParser.TitleHint titleHint = entry.toTitleHint();
        if (!requestedPeriods.isEmpty()
                && !matchesPeriod(resolvePeriod(articleHtml, articleUrl, titleHint).label(), requestedPeriods)) {
            return null;
        }
        SteelArticle article;
        try {
            article = titleHint == null
                    ? steelQuoteStore.persistArticle(articleUrl, articleHtml, properties.getMarket())
                    : steelQuoteStore.persistArticle(articleUrl, articleHtml, properties.getMarket(), titleHint);
        } catch (IllegalStateException ex) {
            throw new ArticleParseException(ex.getMessage());
        } catch (BusinessException ex) {
            if (ex.getMessage() != null && ex.getMessage().contains("未解析到任何价格行")) {
                throw new ArticleParseException(ex.getMessage());
            }
            throw ex;
        }
        log.info("行情同步完成: {} 行, 文章 {}", article.getRowCount(), articleUrl);
        // 该日已有行情: 撤销可能存在的休市标记(自愈), 避免旧结论长期压制真实数据
        closedDayService.clearClosedDay(SteelQuoteStore.SOURCE_MYSTEEL, properties.getMarket(),
                article.getArticleDate());
        return toResult(article, true);
    }

    private boolean matchesPeriod(String period, Set<String> requestedPeriods) {
        return requestedPeriods.isEmpty() || requestedPeriods.contains(period);
    }

    private TradingPeriod resolvePeriod(String articleHtml,
                                        String articleUrl,
                                        MysteelArticleParser.TitleHint titleHint) {
        try {
            MysteelArticleParser.TitleInfo title =
                    MysteelArticleParser.parseTitle(articleHtml, articleUrl, titleHint);
            return TradingPeriod.fromHhmm(title.hhmm());
        } catch (RuntimeException ex) {
            String detail = ex.getMessage();
            String message = (detail == null || detail.isBlank())
                    ? "无法从行情文章解析发布时段"
                    : "无法从行情文章解析发布时段: " + detail;
            throw new ArticleParseException(message);
        }
    }

    /** 单篇文章解析失败：保留 422 BusinessException 契约，并在 syncAll 中按篇隔离。 */
    private static final class ArticleParseException extends BusinessException {

        private ArticleParseException(String message) {
            super(ErrorCode.BUSINESS_ERROR, message);
        }
    }

    /** 归一化并校验时段, 过滤空白; 未知时段抛 422。 */
    private Set<String> normalizePeriods(Collection<String> periods) {
        if (periods == null || periods.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String period : periods) {
            if (period == null || period.isBlank()) {
                continue;
            }
            String trimmed = period.trim();
            try {
                TradingPeriod.fromLabel(trimmed);
            } catch (IllegalArgumentException ex) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "未知时段: " + trimmed);
            }
            normalized.add(trimmed);
        }
        return normalized;
    }

    private SyncResult toResult(SteelArticle article, boolean created) {
        return new SyncResult(article.getId(), article.getArticleUrl(),
                article.getArticleDate().toString(), article.getArticleTime(),
                article.getPeriod(), article.getRowCount(), created);
    }
}
