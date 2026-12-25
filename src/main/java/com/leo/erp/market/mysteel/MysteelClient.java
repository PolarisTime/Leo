package com.leo.erp.market.mysteel;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.retry.TransientCallException;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mysteel 行情来源: 列表页查找文章、下载文章。
 * 传输由 {@link MysteelFetcher} 负责; 本类负责缓存与页面解析, 缓存用于同一轮批量补数复用。
 *
 * <p><b>为什么必须按日期查询而不是读列表页第 1 页:</b>列表页每页固定 50 篇，
 * 第 1 页只覆盖最近约 17 个交易日；更早的日期在第 1 页上根本不存在，补数会直接报「未找到行情文章」。
 * 站点支持 {@code ?startTime=yyyy-MM-dd&endTime=yyyy-MM-dd} 过滤（实测可用），
 * 因此这里按目标日期查询，让任意历史日期都可定位，且无需翻页。</p>
 *
 * <p><b>为什么列表页优先按 {@code <ul class="nlist">} 结构化取数而不强依赖标题文案:</b>
 * 该列表 URL 本身是 Mysteel 杭州建筑钢材专属频道，且按日过滤。{@code nlist} 内的 {@code <li>}
 * 已带机器发布的 {@code <span class="date">} 时间戳；按结构字段 + 排除词筛选，
 * 即使编辑手打标题缺少时间/城市/标准措辞也能稳定收录，并把列表发布时间透传给正文解析作兜底。</p>
 */
@Component
public class MysteelClient {

    /** 过滤后的有效页面长度下限：低于它说明拿到的不是正常列表页（被截断/异常页），值得重试。 */
    private static final int MIN_VALID_HTML_LENGTH = 10000;
    /** 同一日期的列表页短时缓存，供同一轮批量处理复用。 */
    private static final long LIST_CACHE_MILLIS = 60_000L;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final Pattern NLIST_PATTERN = Pattern.compile(
            "(?is)<ul\\b[^>]*class=[\"'][^\"']*\\bnlist\\b[^\"']*[\"'][^>]*>(.*?)</ul>");
    private static final Pattern LIST_ITEM_PATTERN = Pattern.compile("(?is)<li\\b[^>]*>(.*?)</li>");
    private static final Pattern LIST_ITEM_TIMESTAMP_PATTERN = Pattern.compile(
            "(?is)<span\\b[^>]*class=[\"'][^\"']*\\bdate\\b[^\"']*[\"'][^>]*>\\s*"
                    + "(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})(?:\\s+(\\d{1,2})[:：](\\d{2})(?:[:：]\\d{2})?)?");
    private static final Pattern ANCHOR_TAG_PATTERN = Pattern.compile("(?is)<a\\b([^>]+)>");
    private static final Pattern HREF_ATTR_PATTERN = Pattern.compile("(?is)\\bhref\\s*=\\s*([\"'])([^\"']+)\\1");
    private static final Pattern TITLE_ATTR_PATTERN = Pattern.compile("(?is)\\btitle\\s*=\\s*([\"'])([^\"']+)\\1");
    private static final Pattern ARTICLE_URL_PATTERN = Pattern.compile(
            "(?i)^(?:https?:)?//jiancai\\.mysteel\\.com/m/[^\\s\"']+$");
    private static final Pattern ALLOWED_MYSTEEL_HOST_PATTERN = Pattern.compile("^[a-z0-9-]+\\.mysteel\\.com$");
    private static final Pattern ALLOWED_ARTICLE_PATH_PATTERN = Pattern.compile("^/[a-zA-Z0-9/_-]+\\.html$");
    private static final int MAX_ANCHOR_TEXT_SCAN = 200;
    private static final int MAX_MANUAL_URL_LENGTH = 255;
    private static final int HTTP_DEFAULT_PORT = 80;
    private static final int HTTPS_DEFAULT_PORT = 443;
    private static final int GROUP_YEAR = 1;
    private static final int GROUP_MONTH = 2;
    private static final int GROUP_DAY = 3;
    private static final int GROUP_HOUR = 4;
    private static final int GROUP_MINUTE = 5;

    /** 列表页提取的文章条目：URL + 列表展示标题 + 列表项机器发布时间（可空）。 */
    public record ArticleEntry(String url, String listTitle, LocalDateTime listPublishedAt) {

        public MysteelArticleParser.TitleHint toTitleHint() {
            if ((listTitle == null || listTitle.isBlank()) && listPublishedAt == null) {
                return null;
            }
            return new MysteelArticleParser.TitleHint(listTitle, listPublishedAt);
        }
    }

    private record ListItemTime(LocalDate date, LocalDateTime publishedAt) {
    }

    private final MysteelProperties properties;
    private final MysteelFetcher fetcher;

    private volatile String cachedListHtml;
    private volatile LocalDate cachedListDate;
    private volatile long cachedListAt;

    public MysteelClient(MysteelProperties properties, MysteelFetcher fetcher) {
        this.properties = properties;
        this.fetcher = fetcher;
    }

    /** 在列表页查找指定日期最新一篇杭州建筑钢材价格行情文章。 */
    public Optional<String> findLatestArticleUrl(LocalDate date) {
        return findArticleUrls(date).stream().findFirst();
    }

    /** 在列表页查找指定日期当天所有杭州建筑钢材价格行情文章 URL(按列表顺序, 新→旧)。 */
    public List<String> findArticleUrls(LocalDate date) {
        return findArticles(date).stream().map(ArticleEntry::url).toList();
    }

    /** 在列表页查找指定日期当天所有杭州建筑钢材价格行情文章及其列表元数据(按列表顺序, 新→旧)。 */
    public List<ArticleEntry> findArticles(LocalDate date) {
        String listHtml = listHtml(date);
        Map<String, ArticleEntry> entries = new LinkedHashMap<>();
        Matcher nlistMatcher = NLIST_PATTERN.matcher(listHtml);
        if (nlistMatcher.find()) {
            Matcher itemMatcher = LIST_ITEM_PATTERN.matcher(nlistMatcher.group(1));
            while (itemMatcher.find()) {
                String itemHtml = itemMatcher.group(1);
                ListItemTime itemTime = extractListItemTime(itemHtml);
                collectMatchingEntries(itemHtml, itemTime, true, date, entries);
            }
        } else {
            collectMatchingEntries(listHtml, null, false, date, entries);
        }
        return new ArrayList<>(entries.values());
    }

    /** 下载行情文章 HTML。 */
    public String fetchArticle(String articleUrl) {
        return fetcher.fetch(articleUrl, "行情文章");
    }

    /**
     * 校验并归一化人工输入的 Mysteel 文章链接（防 SSRF 并去重跟踪参数，保证入库幂等）。
     * 仅允许 {@code https://<subdomain>.mysteel.com/*.html} 且不含用户信息、非标准端口或路径穿越。
     */
    public static String validateArticleUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "请填写有效的我的钢铁网行情文章链接");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.length() > MAX_MANUAL_URL_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "行情文章链接过长");
        }
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "行情文章链接格式不正确");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "行情文章链接必须使用 http/https 协议");
        }
        if (uri.getUserInfo() != null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "行情文章链接不允许包含用户信息");
        }
        String host = uri.getHost();
        if (host == null || !ALLOWED_MYSTEEL_HOST_PATTERN.matcher(host.toLowerCase(Locale.ROOT)).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "仅支持导入我的钢铁网(*.mysteel.com)的行情文章链接");
        }
        int port = uri.getPort();
        if (port != -1 && port != HTTP_DEFAULT_PORT && port != HTTPS_DEFAULT_PORT) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "行情文章链接不允许指定非标准端口");
        }
        String path = uri.getPath();
        if (path == null || path.contains("..") || !ALLOWED_ARTICLE_PATH_PATTERN.matcher(path).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "行情文章链接路径无效，请粘贴完整的我的钢铁网 .html 文章地址");
        }
        return "https://" + host.toLowerCase(Locale.ROOT) + path;
    }

    private static void collectMatchingEntries(String htmlFragment,
                                               ListItemTime itemTime,
                                               boolean insideDedicatedList,
                                               LocalDate targetDate,
                                               Map<String, ArticleEntry> entries) {
        Matcher anchorMatcher = ANCHOR_TAG_PATTERN.matcher(htmlFragment);
        while (anchorMatcher.find()) {
            String attrs = anchorMatcher.group(1);
            String href = normalizeArticleUrl(extractAttribute(HREF_ATTR_PATTERN, attrs));
            if (href == null) {
                continue;
            }
            String title = extractAttribute(TITLE_ATTR_PATTERN, attrs);
            if (title.isEmpty()) {
                title = extractAnchorInnerText(htmlFragment, anchorMatcher.end());
            } else {
                title = MysteelArticleParser.cleanText(title);
            }
            LocalDate itemDate = itemTime != null ? itemTime.date() : null;
            LocalDateTime itemPublishedAt = itemTime != null ? itemTime.publishedAt() : null;
            if (matchesTargetQuote(href, title, itemDate, insideDedicatedList, targetDate)) {
                entries.putIfAbsent(href, new ArticleEntry(href, title, itemPublishedAt));
            }
        }
    }

    private static boolean matchesTargetQuote(String articleUrl,
                                              String title,
                                              LocalDate itemDate,
                                              boolean insideDedicatedList,
                                              LocalDate targetDate) {
        if (MysteelArticleParser.isExcludedTitle(title)) {
            return false;
        }
        if (!insideDedicatedList && !MysteelArticleParser.isHangzhouQuoteTitle(title)) {
            return false;
        }
        MysteelArticleParser.TitleDate titleDate = MysteelArticleParser.extractDateFromTitle(title);
        if (titleDate != null) {
            return titleDate.matches(targetDate);
        }
        if (targetDate.equals(itemDate)) {
            return true;
        }
        return targetDate.equals(MysteelArticleParser.extractUrlDate(articleUrl));
    }

    private static ListItemTime extractListItemTime(String itemHtml) {
        Matcher matcher = LIST_ITEM_TIMESTAMP_PATTERN.matcher(itemHtml);
        if (!matcher.find()) {
            return null;
        }
        try {
            LocalDate date = LocalDate.of(
                    Integer.parseInt(matcher.group(GROUP_YEAR)),
                    Integer.parseInt(matcher.group(GROUP_MONTH)),
                    Integer.parseInt(matcher.group(GROUP_DAY)));
            String hourText = matcher.group(GROUP_HOUR);
            String minuteText = matcher.group(GROUP_MINUTE);
            if (hourText != null && minuteText != null) {
                LocalTime time = LocalTime.of(Integer.parseInt(hourText), Integer.parseInt(minuteText));
                return new ListItemTime(date, LocalDateTime.of(date, time));
            }
            return new ListItemTime(date, null);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String extractAttribute(Pattern pattern, String attrs) {
        Matcher matcher = pattern.matcher(attrs);
        return matcher.find() ? matcher.group(2).trim() : "";
    }

    private static String extractAnchorInnerText(String html, int contentStart) {
        int endLimit = Math.min(html.length(), contentStart + MAX_ANCHOR_TEXT_SCAN);
        String window = html.substring(contentStart, endLimit);
        int closeIndex = window.toLowerCase(Locale.ROOT).indexOf("</a>");
        if (closeIndex < 0) {
            return "";
        }
        int nextOpenIndex = window.toLowerCase(Locale.ROOT).indexOf("<a");
        if (nextOpenIndex >= 0 && nextOpenIndex < closeIndex) {
            return "";
        }
        return MysteelArticleParser.cleanText(window.substring(0, closeIndex));
    }

    private static String normalizeArticleUrl(String href) {
        if (href == null || href.isEmpty() || !ARTICLE_URL_PATTERN.matcher(href).matches()) {
            return null;
        }
        if (href.startsWith("//")) {
            return "https:" + href;
        }
        if (href.startsWith("http://")) {
            return "https://" + href.substring("http://".length());
        }
        return href;
    }

    /** 按日期过滤的列表页地址; 站点对未编码的冒号等字符兼容, 这里仍做最小化编码。 */
    static String urlFor(String baseUrl, LocalDate date) {
        String day = URLEncoder.encode(date.format(DAY), StandardCharsets.UTF_8);
        String separator = baseUrl.contains("?") ? "&" : "?";
        return baseUrl + separator + "startTime=" + day + "&endTime=" + day;
    }

    private String listHtml(LocalDate date) {
        long now = System.currentTimeMillis();
        String html = cachedListHtml;
        if (html != null && date.equals(cachedListDate) && now - cachedListAt < LIST_CACHE_MILLIS) {
            return html;
        }
        String fetched = fetcher.fetch(urlFor(properties.getListUrl(), date), "行情列表页",
                this::requireIntactPage);
        cachedListHtml = fetched;
        cachedListDate = date;
        cachedListAt = now;
        return fetched;
    }

    /**
     * 列表页内容校验：页面被截断时抛可重试的瞬时失败，在传输层同一个重试预算内重试。
     *
     * <p>注意「该日无行情文章」**不是**这里的失败：节假日页面结构完整、只是没有链接，
     * 由调用方按文章数为 0 判定并记为跳过。</p>
     */
    private void requireIntactPage(String html) {
        if (html.length() < MIN_VALID_HTML_LENGTH) {
            throw new TransientCallException("列表页内容不完整(长度 " + html.length() + "), 疑似被截断");
        }
    }
}
