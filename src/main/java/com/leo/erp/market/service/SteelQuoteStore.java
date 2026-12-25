package com.leo.erp.market.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.market.domain.entity.SteelArticle;
import com.leo.erp.market.domain.entity.SteelQuote;
import com.leo.erp.market.mysteel.MysteelArticleParser;
import com.leo.erp.market.mysteel.MysteelArticleParser.SteelQuoteRow;
import com.leo.erp.market.mysteel.TradingPeriod;
import com.leo.erp.market.repository.SteelArticleRepository;
import com.leo.erp.market.repository.SteelQuoteRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 行情入库: 文章与明细的幂等 upsert(独立事务, 只做数据库操作)。
 */
@Service
public class SteelQuoteStore {

    /** 数据源标识。 */
    public static final String SOURCE_MYSTEEL = "MYSTEEL";
    public static final String SOURCE_STEELX = "STEELX";

    private final SteelArticleRepository articleRepository;
    private final SteelQuoteRepository quoteRepository;
    private final SnowflakeIdGenerator snowflakeIdGenerator;
    private final TransactionTemplate writeTransactionTemplate;
    private final TransactionTemplate readOnlyTransactionTemplate;

    @Autowired
    public SteelQuoteStore(SteelArticleRepository articleRepository,
                           SteelQuoteRepository quoteRepository,
                           SnowflakeIdGenerator snowflakeIdGenerator,
                           PlatformTransactionManager transactionManager) {
        this.articleRepository = articleRepository;
        this.quoteRepository = quoteRepository;
        this.snowflakeIdGenerator = snowflakeIdGenerator;
        this.writeTransactionTemplate = createTransactionTemplate(transactionManager, false);
        this.readOnlyTransactionTemplate = createTransactionTemplate(transactionManager, true);
    }

    /** 事务内完成文章与全部明细行入库, 返回文章实体。 */
    public SteelArticle persistArticle(String articleUrl, String articleHtml, String market) {
        return persistArticle(articleUrl, articleHtml, market, null);
    }

    /** 事务内完成文章与全部明细行入库, 支持透传列表页辅助元数据(标题/机器发布时间)。 */
    public SteelArticle persistArticle(String articleUrl,
                                       String articleHtml,
                                       String market,
                                       MysteelArticleParser.TitleHint titleHint) {
        MysteelArticleParser.TitleInfo title = MysteelArticleParser.parseTitle(articleHtml, articleUrl, titleHint);
        List<SteelQuoteRow> rows = MysteelArticleParser.decryptRows(articleHtml);
        if (rows.isEmpty()) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "解密后未解析到任何价格行");
        }
        TradingPeriod period = TradingPeriod.fromHhmm(title.hhmm());

        try {
            return executeWrite(() -> saveMysteelArticleAndQuotes(articleUrl, title, period, market, rows));
        } catch (DataIntegrityViolationException ex) {
            // 并发重复抓取同一文章时, 原写事务已回滚; 在全新只读事务中回查既有文章, 避免 PG 25P02 事务污染。
            return executeReadOnly(() -> articleRepository
                    .findBySourceAndArticleUrlAndDeletedFlagFalse(SOURCE_MYSTEEL, articleUrl)
                    .or(() -> articleRepository.findByArticleUrlAndDeletedFlagFalse(articleUrl)))
                    .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR, "行情文章入库冲突"));
        }
    }

    private SteelArticle saveMysteelArticleAndQuotes(String articleUrl,
                                                     MysteelArticleParser.TitleInfo title,
                                                     TradingPeriod period,
                                                     String market,
                                                     List<SteelQuoteRow> rows) {
        Optional<SteelArticle> existing = articleRepository.findBySourceAndArticleUrl(SOURCE_MYSTEEL, articleUrl);
        LocalDateTime now = LocalDateTime.now();
        SteelArticle article;
        if (existing.isPresent()) {
            article = existing.get();
            if (!article.isDeletedFlag()) {
                return article;
            }
            // 唯一键 (source, article_url) 不含 deleted_flag: 软删文章占用同一 URL 时复活并更新。
            article.setDeletedFlag(false);
            article.setArticleDate(title.articleDate());
            article.setArticleTime(title.hhmm());
            article.setTitle(title.fullTitle());
            article.setPeriod(period.label());
            article.setRowCount(rows.size());
            article.setMarket(market);
            article.setFetchedAt(now);
            articleRepository.saveAndFlush(article);
        } else {
            article = new SteelArticle();
            article.setId(snowflakeIdGenerator.nextId());
            article.setArticleUrl(articleUrl);
            article.setArticleDate(title.articleDate());
            article.setArticleTime(title.hhmm());
            article.setTitle(title.fullTitle());
            article.setPeriod(period.label());
            article.setRowCount(rows.size());
            article.setMarket(market);
            article.setSource(SOURCE_MYSTEEL);
            article.setFetchedAt(now);
            articleRepository.saveAndFlush(article);
        }
        upsertMysteelQuotes(article, rows, now);
        return article;
    }

    private void upsertMysteelQuotes(SteelArticle article, List<SteelQuoteRow> rows, LocalDateTime scrapedAt) {
        Map<QuoteKey, SteelQuote> existingByKey = indexExistingQuotes(article);
        Map<QuoteKey, SteelQuote> toSave = new LinkedHashMap<>(rows.size());
        for (SteelQuoteRow row : rows) {
            QuoteKey key = new QuoteKey(row.breed(), row.spec(), row.material(), row.factory());
            SteelQuote quote = existingByKey.get(key);
            if (quote != null) {
                if (quote.isDeletedFlag()) {
                    quote.setDeletedFlag(false);
                    quote.setArticleId(article.getId());
                }
                quote.setPrice(row.price());
                quote.setChangeVal(row.change());
                quote.setRemark(row.remark());
                quote.setScrapedAt(scrapedAt);
                toSave.put(key, quote);
                continue;
            }
            SteelQuote created = new SteelQuote();
            created.setId(snowflakeIdGenerator.nextId());
            created.setArticleId(article.getId());
            created.setSource(article.getSource());
            created.setMarket(article.getMarket());
            created.setQuoteDate(article.getArticleDate());
            created.setPeriod(article.getPeriod());
            created.setBreed(row.breed());
            created.setSpec(row.spec());
            created.setMaterial(row.material());
            created.setFactory(row.factory());
            created.setPrice(row.price());
            created.setChangeVal(row.change());
            created.setRemark(row.remark());
            created.setScrapedAt(scrapedAt);
            existingByKey.put(key, created);
            toSave.put(key, created);
        }
        quoteRepository.saveAll(toSave.values());
    }

    /**
     * 西本报价入库: 每地区每日一个价, 无品牌(factory 存空串), period 固定上午。
     * 同一 URL 已入库时幂等返回既有文章。
     */
    public SteelArticle persistSteelxArticle(String articleUrl,
                                             com.leo.erp.market.steelx.SteelxArticleParser.TitleInfo title,
                                             String region,
                                             List<com.leo.erp.market.steelx.SteelxArticleParser.SteelxQuoteRow> rows,
                                             String source) {
        // 西本页面 URL 每天相同(仅内容按日更新), 故以 "URL#日期" 作为文章唯一键, 保证按日幂等。
        String datedUrl = articleUrl + "#" + title.articleDate();
        try {
            return executeWrite(() -> saveSteelxArticleAndQuotes(datedUrl, title, region, rows, source));
        } catch (DataIntegrityViolationException ex) {
            // 原写事务已回滚; 在全新只读事务中回查, 避免 PG 25P02 事务污染。
            return executeReadOnly(() -> articleRepository.findBySourceAndArticleUrl(source, datedUrl))
                    .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR, "西本行情文章入库冲突"));
        }
    }

    private SteelArticle saveSteelxArticleAndQuotes(String datedUrl,
                                                    com.leo.erp.market.steelx.SteelxArticleParser.TitleInfo title,
                                                    String region,
                                                    List<com.leo.erp.market.steelx.SteelxArticleParser.SteelxQuoteRow> rows,
                                                    String source) {
        Optional<SteelArticle> existing =
                articleRepository.findBySourceAndArticleUrlAndDeletedFlagFalse(source, datedUrl);
        if (existing.isPresent()) {
            return existing.get();
        }
        LocalDateTime now = LocalDateTime.now();
        // 唯一键不含 deleted_flag: 软删文章占用同一 URL 时复活并更新, 避免插入撞唯一键。
        Optional<SteelArticle> softDeleted =
                articleRepository.findBySourceAndArticleUrl(source, datedUrl);
        if (softDeleted.isPresent()) {
            SteelArticle revived = softDeleted.get();
            revived.setDeletedFlag(false);
            revived.setArticleDate(title.articleDate());
            revived.setTitle(title.fullTitle());
            revived.setRowCount(rows.size());
            revived.setMarket(region);
            revived.setFetchedAt(now);
            articleRepository.saveAndFlush(revived);
            upsertSteelxQuotes(revived, rows, now);
            return revived;
        }
        SteelArticle article = new SteelArticle();
        article.setId(snowflakeIdGenerator.nextId());
        article.setArticleUrl(datedUrl);
        article.setArticleDate(title.articleDate());
        // 西本无发布时间, 以抓取时刻 HHmm 记录; period 固定上午。
        article.setArticleTime(now.format(java.time.format.DateTimeFormatter.ofPattern("HHmm")));
        article.setTitle(title.fullTitle());
        article.setPeriod(com.leo.erp.market.service.SteelxQuoteSyncService.PERIOD_MORNING);
        article.setRowCount(rows.size());
        article.setMarket(region);
        article.setSource(source);
        article.setFetchedAt(now);
        articleRepository.saveAndFlush(article);
        upsertSteelxQuotes(article, rows, now);
        return article;
    }

    private void upsertSteelxQuotes(SteelArticle article,
                                    List<com.leo.erp.market.steelx.SteelxArticleParser.SteelxQuoteRow> rows,
                                    LocalDateTime scrapedAt) {
        // 西本无品牌: factory 统一空串, 长度并入备注以便溯源(如 12米)。
        String factory = "";
        Map<QuoteKey, SteelQuote> existingByKey = indexExistingQuotes(article);
        Map<QuoteKey, SteelQuote> toSave = new LinkedHashMap<>(rows.size());
        for (com.leo.erp.market.steelx.SteelxArticleParser.SteelxQuoteRow row : rows) {
            QuoteKey key = new QuoteKey(row.breed(), row.spec(), row.material(), factory);
            String remark = row.length() == null ? null : row.length();
            SteelQuote quote = existingByKey.get(key);
            if (quote != null) {
                quote.setDeletedFlag(false);
                quote.setArticleId(article.getId());
                quote.setPrice(row.price());
                quote.setRemark(remark);
                quote.setScrapedAt(scrapedAt);
                toSave.put(key, quote);
                continue;
            }
            SteelQuote created = new SteelQuote();
            created.setId(snowflakeIdGenerator.nextId());
            created.setArticleId(article.getId());
            created.setSource(article.getSource());
            created.setMarket(article.getMarket());
            created.setQuoteDate(article.getArticleDate());
            created.setPeriod(article.getPeriod());
            created.setBreed(row.breed());
            created.setSpec(row.spec());
            created.setMaterial(row.material());
            created.setFactory(factory);
            created.setPrice(row.price());
            created.setRemark(remark);
            created.setScrapedAt(scrapedAt);
            existingByKey.put(key, created);
            toSave.put(key, created);
        }
        quoteRepository.saveAll(toSave.values());
    }

    private Map<QuoteKey, SteelQuote> indexExistingQuotes(SteelArticle article) {
        List<SteelQuote> existing = quoteRepository.findBySourceAndMarketAndQuoteDateAndPeriod(
                article.getSource(), article.getMarket(), article.getArticleDate(), article.getPeriod());
        Map<QuoteKey, SteelQuote> map = new HashMap<>(existing == null ? 0 : existing.size());
        if (existing != null) {
            for (SteelQuote quote : existing) {
                map.put(new QuoteKey(quote.getBreed(), quote.getSpec(), quote.getMaterial(), quote.getFactory()), quote);
            }
        }
        return map;
    }

    private <T> T executeWrite(Supplier<T> action) {
        if (writeTransactionTemplate == null) {
            return action.get();
        }
        return writeTransactionTemplate.execute(status -> action.get());
    }

    private <T> T executeReadOnly(Supplier<T> action) {
        if (readOnlyTransactionTemplate == null) {
            return action.get();
        }
        return readOnlyTransactionTemplate.execute(status -> action.get());
    }

    private static TransactionTemplate createTransactionTemplate(PlatformTransactionManager transactionManager,
                                                                 boolean readOnly) {
        if (transactionManager == null) {
            return null;
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        template.setReadOnly(readOnly);
        return template;
    }

    private record QuoteKey(String breed, String spec, String material, String factory) {
    }
}
