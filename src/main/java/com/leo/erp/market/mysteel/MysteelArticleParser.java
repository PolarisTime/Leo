package com.leo.erp.market.mysteel;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mysteel 行情文章 HTML 解析: 标题时间、加密参数(k/m)、行情表格行。
 * 正则口径与既有 Python 脚本保持一致；同时以机器结构字段（marketTable breed="010101" /
 * publish-time / JSON-LD datePublished / 列表发布时间 / URL 时间戳）兜底，避免编辑修改标题文案导致解析失败。
 */
public final class MysteelArticleParser {

    /** 形如 "2026年9月9日(15:40)杭州市场建筑钢材价格行情"; 括号/冒号兼容全角与半角，允许可选空白。 */
    static final Pattern TITLE_PATTERN = Pattern.compile(
            "(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日\\s*[（(]\\s*(\\d{1,2})\\s*[:：]\\s*(\\d{2})\\s*[)）]"
                    + "\\s*杭州(?:市场)?建筑钢材(?:价格行情|行情价格|报价|价格|行情)");
    /** 标题缺少 (HH:mm) 或措辞微调时的正文兜底模式。 */
    private static final Pattern TITLE_DATE_ONLY_PATTERN = Pattern.compile(
            "(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日[^<\\r\\n\"']{0,24}?杭州(?:市场)?建筑钢材"
                    + "[^<\\r\\n\"']{0,16}?(?:价格行情|行情价格|报价|价格|行情)");
    private static final Pattern FULL_CHINESE_DATE_PATTERN = Pattern.compile(
            "(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日");
    private static final Pattern NUMERIC_DATE_PATTERN = Pattern.compile(
            "(?<!\\d)(\\d{4})\\s*[-/.]\\s*(\\d{1,2})\\s*[-/.]\\s*(\\d{1,2})(?!\\d)");
    private static final Pattern MONTH_DAY_DATE_PATTERN = Pattern.compile(
            "(?<!\\d)(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日");
    private static final Pattern PAREN_TIME_PATTERN = Pattern.compile(
            "[（(]\\s*(\\d{1,2})\\s*[:：.]\\s*(\\d{2})\\s*[)）]");
    private static final Pattern INLINE_TIME_PATTERN = Pattern.compile(
            "(?<!\\d)(\\d{1,2})\\s*[:：]\\s*(\\d{2})(?!\\d)");
    private static final Pattern CHINESE_HOUR_MINUTE_PATTERN = Pattern.compile(
            "(?<!\\d)(\\d{1,2})\\s*[点时]\\s*(\\d{1,2})\\s*分?(?!\\d)");
    private static final Pattern CHINESE_HALF_HOUR_PATTERN = Pattern.compile(
            "(?<!\\d)(\\d{1,2})\\s*[点时]\\s*半");
    private static final Pattern PAREN_CHINESE_HOUR_PATTERN = Pattern.compile(
            "[（(]\\s*(\\d{1,2})\\s*[点时]\\s*整?\\s*[)）]");
    private static final String TIMESTAMP_CAPTURE =
            "(\\d{4})\\s*[-/.年]\\s*(\\d{1,2})\\s*[-/.月]\\s*(\\d{1,2})\\s*日?(?:\\s+|T)"
                    + "(\\d{1,2})\\s*[:：]\\s*(\\d{2})(?:[:：]\\d{2})?";
    /**
     * 文章真实发布时间（高优先级）：页面 publish-time/article-time 节点或 JSON-LD datePublished。
     * 注意不能让 &lt;meta name="publish"&gt; 抢先，因为历史文章重新生成静态页时 meta publish 会变成重生成时间。
     */
    private static final Pattern ARTICLE_PUBLISH_TIMESTAMP_PATTERN = Pattern.compile(
            "(?is)(?:class=[\"'][^\"']*(?:publish-time|article-time|pub-time)[^\"']*[\"']"
                    + "|发布时间|\"datePublished\"\\s*:)[^\\d]{0,40}" + TIMESTAMP_CAPTURE);
    private static final Pattern PUBLISH_CONTEXT_TIMESTAMP_PATTERN = Pattern.compile(
            "(?is)(?:publish|pubtime|pubdate|发布时间|article-time|class=[\"'][^\"']*time[^\"']*[\"']|datetime)"
                    + "[^\\d]{0,40}" + TIMESTAMP_CAPTURE);
    private static final Pattern GENERAL_TIMESTAMP_PATTERN = Pattern.compile(TIMESTAMP_CAPTURE);
    private static final Pattern CONTENT_H1_PATTERN = Pattern.compile(
            "(?is)<h1\\b[^>]*class=[\"'][^\"']*content-title[^\"']*[\"'][^>]*>(.*?)</h1>");
    private static final Pattern H1_PATTERN = Pattern.compile("(?is)<h1\\b[^>]*>(.*?)</h1>");
    private static final Pattern DETAIL_TIT_META_FIRST_PATTERN = Pattern.compile(
            "(?is)<meta\\b[^>]*\\bname=[\"']detailTit[\"'][^>]*\\bcontent=[\"']([^\"']+)[\"'][^>]*>");
    private static final Pattern DETAIL_TIT_CONTENT_FIRST_PATTERN = Pattern.compile(
            "(?is)<meta\\b[^>]*\\bcontent=[\"']([^\"']+)[\"'][^>]*\\bname=[\"']detailTit[\"'][^>]*>");
    private static final Pattern JSON_LD_HEADLINE_PATTERN = Pattern.compile(
            "(?is)\"headline\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern HTML_TITLE_PATTERN = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern URL_TIMESTAMP_PATTERN = Pattern.compile(
            "/[a-z]/(\\d{2})(\\d{2})(\\d{2})(\\d{2})(?:/|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MARKET_TABLE_OPEN_TAG_PATTERN = Pattern.compile(
            "(?is)<table\\b[^>]*\\bid=[\"']marketTable[\"'][^>]*>");
    private static final Pattern BUILDING_STEEL_BREED_ATTR_PATTERN = Pattern.compile(
            "(?i)\\bbreed\\s*=\\s*[\"']010101[\"']");
    private static final String DEFAULT_DISPLAY_TITLE = "杭州市场建筑钢材价格行情";
    private static final List<String> QUOTE_KEYWORDS = List.of("价格行情", "行情价格", "报价", "价格", "行情");
    private static final List<String> EXCLUDED_TITLE_KEYWORDS = List.of(
            "工程采购", "调价", "汇总", "周报", "日报", "月报", "快讯",
            "评述", "分析", "预测", "库存", "成交", "指数", "计划新增", "网价说明");
    private static final int MAX_RAW_TITLE_LENGTH = 120;
    private static final int MAX_STORED_TITLE_LENGTH = 255;
    private static final int MAX_HOUR = 23;
    private static final int MAX_MINUTE = 59;
    private static final int CENTURY_BASE = 2000;
    private static final int GROUP_YEAR = 1;
    private static final int GROUP_MONTH = 2;
    private static final int GROUP_DAY = 3;
    private static final int GROUP_HOUR = 4;
    private static final int GROUP_MINUTE = 5;
    private static final Pattern MARKET_TABLE_PATTERN = Pattern.compile(
            "<table id=\"marketTable\".*?</table>", Pattern.DOTALL);
    private static final Pattern KM_ATTRS_PATTERN = Pattern.compile(
            "\\bk=\"([^\"]+)\"[^>]*\\bm=\"([^\"]+)\"|\\bm=\"([^\"]+)\"[^>]*\\bk=\"([^\"]+)\"");
    private static final Pattern ROW_PATTERN = Pattern.compile(
            "<tr[^>]*data-sort=\"sort\"[^>]*>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern TD_PATTERN = Pattern.compile("<td([^>]*)>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern ENCRYPT_ATTR_PATTERN = Pattern.compile("data-encrypt-v=\"([A-Z-]+)\"");
    private static final Pattern TAG_PATTERN = Pattern.compile("<[^>]+>");
    private static final int BASE_COLUMN_COUNT = 6;
    private static final int REMARK_COLUMN_COUNT = 6;
    private static final int PRICE_COLUMN = 4;
    private static final int CHANGE_COLUMN = 5;

    private MysteelArticleParser() {
    }

    /** 行情行数据。 */
    public record SteelQuoteRow(String breed, String spec, String material, String factory,
                                BigDecimal price, String change, String remark) {
    }

    /** 从标题/元数据解析出的行情时间信息。 */
    public record TitleInfo(LocalDate articleDate, String hhmm, String fullTitle) {
    }

    /** 列表页透传的辅助元数据（展示标题 + 列表机器发布时间，均可为空）。 */
    public record TitleHint(String listTitle, LocalDateTime listPublishedAt) {
    }

    /** 标题中提取出的日期片段(年份可缺省，如列表页标题 "12月18日...")。 */
    record TitleDate(Integer year, int month, int day) {

        boolean matches(LocalDate target) {
            if (year != null && year != target.getYear()) {
                return false;
            }
            return month == target.getMonthValue() && day == target.getDayOfMonth();
        }
    }

    private record TitleCandidate(String text, boolean htmlTitleFallback) {
    }

    private record DateTimeMatch(LocalDate date, String hhmm) {
    }

    /** 解密一篇行情文章的表格行, 无密文或价格非法的行跳过。 */
    public static List<SteelQuoteRow> decryptRows(String articleHtml) {
        MysteelPriceDecryptor decryptor = createDecryptor(articleHtml);
        String table = extractMarketTable(articleHtml);
        List<SteelQuoteRow> rows = new ArrayList<>();
        Matcher rowMatcher = ROW_PATTERN.matcher(table);
        while (rowMatcher.find()) {
            parseRow(rowMatcher.group(1), decryptor).ifPresent(rows::add);
        }
        return rows;
    }

    public static String extractMarketTable(String articleHtml) {
        Matcher tableMatcher = MARKET_TABLE_PATTERN.matcher(articleHtml);
        if (!tableMatcher.find()) {
            throw new IllegalStateException("文章中没有 marketTable 数据表");
        }
        return tableMatcher.group();
    }

    /**
     * 页面是否包含建筑钢材现货行情表（内容结构验真）：
     * 1) marketTable 带 Mysteel 建筑钢材品种编码 {@code breed="010101"}；或
     * 2) marketTable 带 k/m 加密参数且至少有一行 {@code data-sort="sort"} 明细。
     */
    static boolean hasBuildingSteelMarketTable(String articleHtml) {
        if (articleHtml == null || articleHtml.isBlank()) {
            return false;
        }
        Matcher openTag = MARKET_TABLE_OPEN_TAG_PATTERN.matcher(articleHtml);
        if (openTag.find() && BUILDING_STEEL_BREED_ATTR_PATTERN.matcher(openTag.group()).find()) {
            return true;
        }
        Matcher tableMatcher = MARKET_TABLE_PATTERN.matcher(articleHtml);
        if (!tableMatcher.find()) {
            return false;
        }
        String table = tableMatcher.group();
        return KM_ATTRS_PATTERN.matcher(table).find() && ROW_PATTERN.matcher(table).find();
    }

    /**
     * 页面是否已改为「登录可见」：价格/涨跌单元格只有 icon-key/login-key 占位，
     * 且 marketTable 上没有 k/m 加密参数（2026-11-17 起 Mysteel 匿名访问的表现）。
     *
     * <p>这种情况不是风控页，也不应继续走解密解析——直接给出可操作的业务错误，
     * 而不是让 {@link #createDecryptor} 抛 IllegalStateException 变成 500。</p>
     */
    public static boolean requiresLogin(String articleHtml) {
        if (articleHtml == null || articleHtml.isBlank()) {
            return false;
        }
        String table;
        try {
            table = extractMarketTable(articleHtml);
        } catch (IllegalStateException ex) {
            return false;
        }
        if (KM_ATTRS_PATTERN.matcher(table).find()) {
            return false;
        }
        return table.contains("class=\"icon-key\"") || table.contains("class=\"login-key\"");
    }

    public static MysteelPriceDecryptor createDecryptor(String articleHtml) {
        String table = extractMarketTable(articleHtml);
        Matcher kmMatcher = KM_ATTRS_PATTERN.matcher(table);
        if (!kmMatcher.find()) {
            throw new IllegalStateException("marketTable 缺少 k/m 加密参数");
        }
        String first = kmMatcher.group(1) != null ? kmMatcher.group(1) : kmMatcher.group(GROUP_DAY);
        String second = kmMatcher.group(2) != null ? kmMatcher.group(2) : kmMatcher.group(GROUP_HOUR);
        // k 属性以 "==" 结尾的为密钥, 否则第一个为密文
        String key = first.endsWith("==") ? first : second;
        String encryptedMapping = first.endsWith("==") ? second : first;
        return MysteelPriceDecryptor.create(key, encryptedMapping);
    }

    /** 解析标题中的行情日期与发布时间, hhmm 形式如 1540。 */
    public static TitleInfo parseTitle(String articleHtml) {
        return parseTitle(articleHtml, null, null);
    }

    /** 解析行情日期与发布时间，支持文章 URL 时间戳回退。 */
    public static TitleInfo parseTitle(String articleHtml, String articleUrl) {
        return parseTitle(articleHtml, articleUrl, null);
    }

    /**
     * 解析行情日期、发布时间与展示标题, hhmm 形式如 1540。
     *
     * <p>三层兜底策略：</p>
     * <ol>
     *   <li>先排除明确的非现货日报标题（工程采购/调价/汇总/周报等）；</li>
     *   <li>优先解析文章结构化标题节点（h1 / meta detailTit / JSON-LD headline / title），
     *       防止缺失 (HH:mm) 时被侧边栏推荐链接串台；</li>
     *   <li>若编辑将标题改为任意非常规措辞，只要页面通过 {@link #hasBuildingSteelMarketTable} 内容结构验真，
     *       仍可直接从机器字段（publish-time / JSON-LD datePublished / 列表页时间 / URL 时间戳）提取时间，
     *       标题仅作展示存库，不再因标题措辞变化导致同步失败。</li>
     * </ol>
     */
    public static TitleInfo parseTitle(String articleHtml, String articleUrl, TitleHint hint) {
        if (articleHtml == null || articleHtml.isBlank()) {
            throw new IllegalStateException("无法从文章解析行情时间");
        }
        List<TitleCandidate> structuredCandidates = extractStructuredTitleCandidates(articleHtml);
        if (hasExcludedPrimaryTitle(structuredCandidates, hint)) {
            throw buildUnparseableException(articleHtml);
        }

        boolean foundStructuredQuoteTitle = false;
        TitleInfo fallbackCandidateInfo = null;
        for (TitleCandidate candidate : structuredCandidates) {
            if (!matchesCandidateQuoteTitle(candidate)) {
                continue;
            }
            if (!candidate.htmlTitleFallback()) {
                foundStructuredQuoteTitle = true;
            }
            LocalDate articleDate = resolveCandidateDate(candidate.text(), articleHtml, articleUrl, hint);
            if (articleDate == null) {
                continue;
            }
            String storedTitle = truncateTitle(candidate.text());
            String inlineHhmm = extractInlineHhmm(candidate.text());
            if (inlineHhmm != null) {
                return new TitleInfo(articleDate, inlineHhmm, storedTitle);
            }
            if (fallbackCandidateInfo == null) {
                String fallbackHhmm = resolveFallbackHhmm(
                        candidate.text(), articleHtml, articleUrl, hint, articleDate);
                if (fallbackHhmm != null) {
                    fallbackCandidateInfo = new TitleInfo(articleDate, fallbackHhmm, storedTitle);
                }
            }
        }
        if (fallbackCandidateInfo != null) {
            return fallbackCandidateInfo;
        }
        if (!foundStructuredQuoteTitle) {
            TitleInfo bodyMatched = parseFromRawBody(articleHtml, articleUrl, hint);
            if (bodyMatched != null) {
                return bodyMatched;
            }
        }
        TitleInfo structureVerified = parseByContentStructure(structuredCandidates, articleHtml, articleUrl, hint);
        if (structureVerified != null) {
            return structureVerified;
        }
        throw buildUnparseableException(articleHtml);
    }

    /** 是否命中非现货日报文章黑名单（工程采购/调价/汇总/周报等）。 */
    static boolean isExcludedTitle(String title) {
        return title != null && !title.isBlank() && containsAny(title, EXCLUDED_TITLE_KEYWORDS);
    }

    /** 判定标题是否属于杭州建筑钢材现货行情（兼容缺失"市场"、缺失时间和措辞微调，排除非日报/工程采购/调价汇总）。 */
    static boolean isHangzhouQuoteTitle(String title) {
        if (title == null || title.isBlank() || isExcludedTitle(title)) {
            return false;
        }
        return title.contains("杭州") && title.contains("建筑钢材") && containsAny(title, QUOTE_KEYWORDS);
    }

    /** 从标题中提取日期（支持 YYYY年M月D日 / YYYY-MM-DD / M月D日，防止 2月18日 误匹配 12月18日）。 */
    static TitleDate extractDateFromTitle(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher chinese = FULL_CHINESE_DATE_PATTERN.matcher(text);
        if (chinese.find()) {
            LocalDate date = parseDateOrNull(chinese.group(GROUP_YEAR),
                    chinese.group(GROUP_MONTH), chinese.group(GROUP_DAY));
            if (date != null) {
                return new TitleDate(date.getYear(), date.getMonthValue(), date.getDayOfMonth());
            }
        }
        Matcher numeric = NUMERIC_DATE_PATTERN.matcher(text);
        if (numeric.find()) {
            LocalDate date = parseDateOrNull(numeric.group(GROUP_YEAR),
                    numeric.group(GROUP_MONTH), numeric.group(GROUP_DAY));
            if (date != null) {
                return new TitleDate(date.getYear(), date.getMonthValue(), date.getDayOfMonth());
            }
        }
        Matcher monthDay = MONTH_DAY_DATE_PATTERN.matcher(text);
        if (monthDay.find()) {
            int month = parsePositiveInt(monthDay.group(1));
            int day = parsePositiveInt(monthDay.group(2));
            if (isValidMonthDay(month, day)) {
                return new TitleDate(null, month, day);
            }
        }
        return null;
    }

    /** 从 Mysteel 文章 URL (/m/YYMMDDHH/...) 提取发布日期。 */
    static LocalDate extractUrlDate(String articleUrl) {
        if (articleUrl == null || articleUrl.isBlank()) {
            return null;
        }
        Matcher matcher = URL_TIMESTAMP_PATTERN.matcher(articleUrl);
        if (!matcher.find()) {
            return null;
        }
        int year = CENTURY_BASE + parsePositiveInt(matcher.group(GROUP_YEAR));
        int month = parsePositiveInt(matcher.group(GROUP_MONTH));
        int day = parsePositiveInt(matcher.group(GROUP_DAY));
        return parseDateOrNull(String.valueOf(year), String.valueOf(month), String.valueOf(day));
    }

    /** 从 Mysteel 文章 URL (/m/YYMMDDHH/...) 提取与目标日期一致的小时，格式化为 HH00。 */
    static String extractUrlHhmm(String articleUrl, LocalDate expectedDate) {
        if (articleUrl == null || articleUrl.isBlank() || expectedDate == null) {
            return null;
        }
        Matcher matcher = URL_TIMESTAMP_PATTERN.matcher(articleUrl);
        if (!matcher.find()) {
            return null;
        }
        LocalDate urlDate = extractUrlDate(articleUrl);
        if (!expectedDate.equals(urlDate)) {
            return null;
        }
        return parseHhmmOrNull(matcher.group(GROUP_HOUR), "00");
    }

    private static IllegalStateException buildUnparseableException(String articleHtml) {
        String rawTitle = extractRawTitle(articleHtml);
        String detail = rawTitle.isEmpty() ? "" : "，原始标题: " + rawTitle;
        return new IllegalStateException("无法从文章解析行情时间" + detail);
    }

    private static boolean hasExcludedPrimaryTitle(List<TitleCandidate> structuredCandidates, TitleHint hint) {
        for (TitleCandidate candidate : structuredCandidates) {
            if (!candidate.htmlTitleFallback() && isExcludedTitle(candidate.text())) {
                return true;
            }
        }
        return hint != null && isExcludedTitle(hint.listTitle());
    }

    /**
     * 内容结构验真兜底：当页面包含建筑钢材 marketTable 且未命中黑名单时，
     * 即使编辑把标题写成完全非标准文案，也直接从机器发布时间 / 列表时间 / URL 时间戳提取时间。
     */
    private static TitleInfo parseByContentStructure(List<TitleCandidate> structuredCandidates,
                                                     String articleHtml,
                                                     String articleUrl,
                                                     TitleHint hint) {
        if (!hasBuildingSteelMarketTable(articleHtml)) {
            return null;
        }
        String displayTitle = resolveDisplayTitle(structuredCandidates, hint);
        String inlineHhmm = extractInlineHhmm(displayTitle);
        LocalDate titleDate = resolveCandidateDate(displayTitle, articleHtml, articleUrl, hint);
        if (titleDate != null && inlineHhmm != null) {
            return new TitleInfo(titleDate, inlineHhmm, truncateTitle(displayTitle));
        }

        DateTimeMatch articlePublish = extractFirstTimestamp(articleHtml, ARTICLE_PUBLISH_TIMESTAMP_PATTERN);
        if (articlePublish != null) {
            LocalDate resolvedDate = titleDate != null ? titleDate : articlePublish.date();
            String hhmm = resolvedDate.equals(articlePublish.date())
                    ? articlePublish.hhmm()
                    : resolveFallbackHhmm(displayTitle, articleHtml, articleUrl, hint, resolvedDate);
            if (hhmm != null) {
                return new TitleInfo(resolvedDate, hhmm, truncateTitle(displayTitle));
            }
        }
        if (hint != null && hint.listPublishedAt() != null) {
            LocalDateTime listTs = hint.listPublishedAt();
            LocalDate resolvedDate = titleDate != null ? titleDate : listTs.toLocalDate();
            if (resolvedDate.equals(listTs.toLocalDate())) {
                String hhmm = formatHhmm(listTs);
                return new TitleInfo(resolvedDate, hhmm, truncateTitle(displayTitle));
            }
        }
        LocalDate urlDate = extractUrlDate(articleUrl);
        if (urlDate != null) {
            LocalDate resolvedDate = titleDate != null ? titleDate : urlDate;
            String hhmm = resolveFallbackHhmm(displayTitle, articleHtml, articleUrl, hint, resolvedDate);
            if (hhmm != null) {
                return new TitleInfo(resolvedDate, hhmm, truncateTitle(displayTitle));
            }
        }
        DateTimeMatch contextPublish = extractFirstTimestamp(articleHtml, PUBLISH_CONTEXT_TIMESTAMP_PATTERN);
        if (contextPublish != null) {
            LocalDate resolvedDate = titleDate != null ? titleDate : contextPublish.date();
            if (resolvedDate.equals(contextPublish.date())) {
                return new TitleInfo(resolvedDate, contextPublish.hhmm(), truncateTitle(displayTitle));
            }
        }
        return null;
    }

    private static String resolveDisplayTitle(List<TitleCandidate> structuredCandidates, TitleHint hint) {
        for (TitleCandidate candidate : structuredCandidates) {
            if (!candidate.htmlTitleFallback() && !candidate.text().isBlank()) {
                return candidate.text();
            }
        }
        if (hint != null && hint.listTitle() != null && !hint.listTitle().isBlank()) {
            return hint.listTitle().trim();
        }
        for (TitleCandidate candidate : structuredCandidates) {
            if (!candidate.text().isBlank()) {
                return candidate.text();
            }
        }
        return DEFAULT_DISPLAY_TITLE;
    }

    private static TitleInfo parseFromRawBody(String articleHtml, String articleUrl, TitleHint hint) {
        Matcher matcher = TITLE_PATTERN.matcher(articleHtml);
        if (matcher.find()) {
            LocalDate date = parseDateOrNull(matcher.group(GROUP_YEAR),
                    matcher.group(GROUP_MONTH), matcher.group(GROUP_DAY));
            String hhmm = parseHhmmOrNull(matcher.group(GROUP_HOUR), matcher.group(GROUP_MINUTE));
            String matched = matcher.group().trim();
            if (date != null && hhmm != null && !isExcludedTitle(matched)) {
                return new TitleInfo(date, hhmm, truncateTitle(matched));
            }
        }
        Matcher dateOnlyMatcher = TITLE_DATE_ONLY_PATTERN.matcher(articleHtml);
        while (dateOnlyMatcher.find()) {
            String matchedTitle = dateOnlyMatcher.group().trim();
            if (isExcludedTitle(matchedTitle)) {
                continue;
            }
            LocalDate date = parseDateOrNull(dateOnlyMatcher.group(GROUP_YEAR),
                    dateOnlyMatcher.group(GROUP_MONTH), dateOnlyMatcher.group(GROUP_DAY));
            if (date != null) {
                String fallbackHhmm = resolveFallbackHhmm(matchedTitle, articleHtml, articleUrl, hint, date);
                if (fallbackHhmm != null) {
                    return new TitleInfo(date, fallbackHhmm, truncateTitle(matchedTitle));
                }
            }
        }
        return null;
    }

    private static List<TitleCandidate> extractStructuredTitleCandidates(String articleHtml) {
        List<TitleCandidate> candidates = new ArrayList<>();
        addCandidate(candidates, extractTagText(CONTENT_H1_PATTERN, articleHtml), false);
        addAllTagCandidates(candidates, H1_PATTERN, articleHtml, false);
        addCandidate(candidates, extractMetaAttr(DETAIL_TIT_META_FIRST_PATTERN, articleHtml), false);
        addCandidate(candidates, extractMetaAttr(DETAIL_TIT_CONTENT_FIRST_PATTERN, articleHtml), false);
        addCandidate(candidates, extractMetaAttr(JSON_LD_HEADLINE_PATTERN, articleHtml), false);
        addCandidate(candidates, extractTagText(HTML_TITLE_PATTERN, articleHtml), true);
        return candidates;
    }

    private static void addAllTagCandidates(List<TitleCandidate> candidates,
                                            Pattern pattern,
                                            String html,
                                            boolean htmlTitleFallback) {
        Matcher matcher = pattern.matcher(html);
        while (matcher.find()) {
            addCandidate(candidates, cleanText(matcher.group(1)).replaceAll("\\s+", " "), htmlTitleFallback);
        }
    }

    private static void addCandidate(List<TitleCandidate> candidates, String text, boolean htmlTitleFallback) {
        if (text == null || text.isBlank()) {
            return;
        }
        for (TitleCandidate existing : candidates) {
            if (existing.text().equals(text)) {
                return;
            }
        }
        candidates.add(new TitleCandidate(text, htmlTitleFallback));
    }

    private static String extractMetaAttr(Pattern pattern, String html) {
        Matcher matcher = pattern.matcher(html);
        if (!matcher.find()) {
            return "";
        }
        return unescapeEntities(matcher.group(1)).replaceAll("\\s+", " ").trim();
    }

    private static boolean matchesCandidateQuoteTitle(TitleCandidate candidate) {
        if (isHangzhouQuoteTitle(candidate.text())) {
            return true;
        }
        if (!candidate.htmlTitleFallback()) {
            return false;
        }
        String text = candidate.text();
        if (isExcludedTitle(text)) {
            return false;
        }
        boolean hasBreed = text.contains("建筑钢材") || text.contains("螺纹钢") || text.contains("钢筋");
        return text.contains("杭州") && hasBreed && (text.contains("价格行情") || text.contains("报价"));
    }

    private static LocalDate resolveCandidateDate(String candidateTitle,
                                                  String articleHtml,
                                                  String articleUrl,
                                                  TitleHint hint) {
        TitleDate titleDate = extractDateFromTitle(candidateTitle);
        if (titleDate != null) {
            if (titleDate.year() != null) {
                return parseDateOrNull(String.valueOf(titleDate.year()),
                        String.valueOf(titleDate.month()), String.valueOf(titleDate.day()));
            }
            LocalDate resolved = resolveDateByMonthDay(
                    titleDate.month(), titleDate.day(), articleHtml, articleUrl, hint);
            if (resolved != null) {
                return resolved;
            }
        }
        DateTimeMatch publishTs = extractFirstTimestamp(articleHtml, ARTICLE_PUBLISH_TIMESTAMP_PATTERN);
        if (publishTs != null) {
            return publishTs.date();
        }
        if (hint != null && hint.listPublishedAt() != null) {
            return hint.listPublishedAt().toLocalDate();
        }
        return extractUrlDate(articleUrl);
    }

    private static LocalDate resolveDateByMonthDay(int month,
                                                   int day,
                                                   String articleHtml,
                                                   String articleUrl,
                                                   TitleHint hint) {
        for (Pattern pattern : List.of(
                ARTICLE_PUBLISH_TIMESTAMP_PATTERN, PUBLISH_CONTEXT_TIMESTAMP_PATTERN, GENERAL_TIMESTAMP_PATTERN)) {
            Matcher matcher = pattern.matcher(articleHtml);
            while (matcher.find()) {
                LocalDate candidate = parseDateOrNull(matcher.group(GROUP_YEAR),
                        matcher.group(GROUP_MONTH), matcher.group(GROUP_DAY));
                if (candidate != null && candidate.getMonthValue() == month && candidate.getDayOfMonth() == day) {
                    return candidate;
                }
            }
        }
        if (hint != null && hint.listPublishedAt() != null) {
            LocalDate listDate = hint.listPublishedAt().toLocalDate();
            if (listDate.getMonthValue() == month && listDate.getDayOfMonth() == day) {
                return listDate;
            }
        }
        LocalDate urlDate = extractUrlDate(articleUrl);
        if (urlDate != null && urlDate.getMonthValue() == month && urlDate.getDayOfMonth() == day) {
            return urlDate;
        }
        return null;
    }

    private static DateTimeMatch extractFirstTimestamp(String articleHtml, Pattern pattern) {
        Matcher matcher = pattern.matcher(articleHtml);
        while (matcher.find()) {
            LocalDate date = parseDateOrNull(matcher.group(GROUP_YEAR),
                    matcher.group(GROUP_MONTH), matcher.group(GROUP_DAY));
            String hhmm = parseHhmmOrNull(matcher.group(GROUP_HOUR), matcher.group(GROUP_MINUTE));
            if (date != null && hhmm != null) {
                return new DateTimeMatch(date, hhmm);
            }
        }
        return null;
    }

    private static String extractInlineHhmm(String title) {
        if (title == null || title.isBlank()) {
            return null;
        }
        Matcher parenTime = PAREN_TIME_PATTERN.matcher(title);
        if (parenTime.find()) {
            String hhmm = parseHhmmOrNull(parenTime.group(1), parenTime.group(2));
            if (hhmm != null) {
                return hhmm;
            }
        }
        Matcher inlineTime = INLINE_TIME_PATTERN.matcher(title);
        if (inlineTime.find()) {
            String hhmm = parseHhmmOrNull(inlineTime.group(1), inlineTime.group(2));
            if (hhmm != null) {
                return hhmm;
            }
        }
        Matcher chineseHourMinute = CHINESE_HOUR_MINUTE_PATTERN.matcher(title);
        if (chineseHourMinute.find()) {
            String hhmm = parseHhmmOrNull(chineseHourMinute.group(1), chineseHourMinute.group(2));
            if (hhmm != null) {
                return hhmm;
            }
        }
        Matcher chineseHalfHour = CHINESE_HALF_HOUR_PATTERN.matcher(title);
        if (chineseHalfHour.find()) {
            String hhmm = parseHhmmOrNull(chineseHalfHour.group(1), "30");
            if (hhmm != null) {
                return hhmm;
            }
        }
        Matcher chineseHour = PAREN_CHINESE_HOUR_PATTERN.matcher(title);
        if (chineseHour.find()) {
            return parseHhmmOrNull(chineseHour.group(1), "00");
        }
        return null;
    }

    private static String resolveFallbackHhmm(String matchedTitle,
                                              String articleHtml,
                                              String articleUrl,
                                              TitleHint hint,
                                              LocalDate articleDate) {
        String inlineHhmm = extractInlineHhmm(matchedTitle);
        if (inlineHhmm != null) {
            return inlineHhmm;
        }
        String articlePublishHhmm = extractPublishTimestampHhmm(
                articleHtml, articleDate, ARTICLE_PUBLISH_TIMESTAMP_PATTERN);
        if (articlePublishHhmm != null) {
            return articlePublishHhmm;
        }
        if (hint != null && hint.listPublishedAt() != null
                && articleDate.equals(hint.listPublishedAt().toLocalDate())) {
            return formatHhmm(hint.listPublishedAt());
        }
        String publishHhmm = extractPublishTimestampHhmm(articleHtml, articleDate, PUBLISH_CONTEXT_TIMESTAMP_PATTERN);
        if (publishHhmm != null) {
            return publishHhmm;
        }
        String generalHhmm = extractPublishTimestampHhmm(articleHtml, articleDate, GENERAL_TIMESTAMP_PATTERN);
        if (generalHhmm != null) {
            return generalHhmm;
        }
        String periodHhmm = inferHhmmFromPeriodKeywords(matchedTitle);
        if (periodHhmm != null) {
            return periodHhmm;
        }
        String rawTitlePeriodHhmm = inferHhmmFromPeriodKeywords(extractRawTitle(articleHtml));
        if (rawTitlePeriodHhmm != null) {
            return rawTitlePeriodHhmm;
        }
        return extractUrlHhmm(articleUrl, articleDate);
    }

    private static String formatHhmm(LocalDateTime dateTime) {
        return String.format(Locale.ROOT, "%02d%02d", dateTime.getHour(), dateTime.getMinute());
    }

    private static String extractPublishTimestampHhmm(String articleHtml,
                                                      LocalDate expectedDate,
                                                      Pattern pattern) {
        Matcher matcher = pattern.matcher(articleHtml);
        while (matcher.find()) {
            LocalDate candidateDate = parseDateOrNull(matcher.group(GROUP_YEAR),
                    matcher.group(GROUP_MONTH), matcher.group(GROUP_DAY));
            if (!expectedDate.equals(candidateDate)) {
                continue;
            }
            String hhmm = parseHhmmOrNull(matcher.group(GROUP_HOUR), matcher.group(GROUP_MINUTE));
            if (hhmm != null) {
                return hhmm;
            }
        }
        return null;
    }

    private static String inferHhmmFromPeriodKeywords(String title) {
        if (title == null || title.isBlank()) {
            return null;
        }
        if (title.contains("上午") || title.contains("早盘") || title.contains("早间")) {
            return "1000";
        }
        if (title.contains("中午") || title.contains("午盘") || title.contains("午间")) {
            return "1200";
        }
        if (title.contains("下午") || title.contains("午后") || title.contains("尾盘") || title.contains("收盘")) {
            return "1500";
        }
        return null;
    }

    private static boolean containsAny(String text, List<String> keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static String truncateTitle(String title) {
        String trimmed = title.trim();
        if (trimmed.length() <= MAX_STORED_TITLE_LENGTH) {
            return trimmed;
        }
        return trimmed.substring(0, MAX_STORED_TITLE_LENGTH);
    }

    private static int parsePositiveInt(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private static boolean isValidMonthDay(int month, int day) {
        try {
            java.time.MonthDay.of(month, day);
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static LocalDate parseDateOrNull(String year, String month, String day) {
        try {
            return LocalDate.of(Integer.parseInt(year), Integer.parseInt(month), Integer.parseInt(day));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String parseHhmmOrNull(String hourText, String minuteText) {
        try {
            int hour = Integer.parseInt(hourText);
            int minute = Integer.parseInt(minuteText);
            if (hour < 0 || hour > MAX_HOUR || minute < 0 || minute > MAX_MINUTE) {
                return null;
            }
            return String.format(Locale.ROOT, "%02d%02d", hour, minute);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    static String extractRawTitle(String articleHtml) {
        if (articleHtml == null || articleHtml.isBlank()) {
            return "";
        }
        String candidate = extractTagText(CONTENT_H1_PATTERN, articleHtml);
        if (candidate.isEmpty()) {
            candidate = extractTagText(H1_PATTERN, articleHtml);
        }
        if (candidate.isEmpty()) {
            candidate = extractTagText(HTML_TITLE_PATTERN, articleHtml);
        }
        if (candidate.length() > MAX_RAW_TITLE_LENGTH) {
            return candidate.substring(0, MAX_RAW_TITLE_LENGTH) + "...";
        }
        return candidate;
    }

    private static String extractTagText(Pattern pattern, String html) {
        Matcher matcher = pattern.matcher(html);
        if (!matcher.find()) {
            return "";
        }
        return cleanText(matcher.group(1)).replaceAll("\\s+", " ");
    }

    private static java.util.Optional<SteelQuoteRow> parseRow(String rowHtml, MysteelPriceDecryptor decryptor) {
        Matcher tdMatcher = TD_PATTERN.matcher(rowHtml);
        List<String> attrs = new ArrayList<>();
        List<String> contents = new ArrayList<>();
        while (tdMatcher.find()) {
            attrs.add(tdMatcher.group(1));
            contents.add(cleanText(tdMatcher.group(2)));
        }
        if (contents.size() < BASE_COLUMN_COUNT) {
            return java.util.Optional.empty();
        }
        Matcher priceAttr = ENCRYPT_ATTR_PATTERN.matcher(attrs.get(PRICE_COLUMN));
        if (!priceAttr.find()) {
            return java.util.Optional.empty();
        }
        String priceText = decryptor.decryptValue(priceAttr.group(1));
        if (!priceText.matches("\\d+")) {
            return java.util.Optional.empty();
        }
        String change = "";
        if (attrs.size() > CHANGE_COLUMN) {
            Matcher changeAttr = ENCRYPT_ATTR_PATTERN.matcher(attrs.get(CHANGE_COLUMN));
            if (changeAttr.find()) {
                change = decryptor.decryptValue(changeAttr.group(1));
            }
        }
        String remark = contents.size() > REMARK_COLUMN_COUNT ? contents.get(REMARK_COLUMN_COUNT) : "";        return java.util.Optional.of(new SteelQuoteRow(
                contents.get(0), contents.get(1), contents.get(2), contents.get(3),
                new BigDecimal(priceText), change, remark));
    }

    static String cleanText(String html) {
        return unescapeEntities(TAG_PATTERN.matcher(html).replaceAll("")).trim();
    }

    private static String unescapeEntities(String text) {
        return text
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'");
    }
}
