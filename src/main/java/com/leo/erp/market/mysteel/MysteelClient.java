package com.leo.erp.market.mysteel;

import com.leo.erp.common.retry.TransientCallException;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
    private static final Pattern LIST_ITEM_DATE_PATTERN = Pattern.compile(
            "(?is)<span\\b[^>]*class=[\"'][^\"']*\\bdate\\b[^\"']*[\"'][^>]*>\\s*"
                    + "(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})");
    private static final Pattern ANCHOR_TAG_PATTERN = Pattern.compile("(?is)<a\\b([^>]+)>");
    private static final Pattern HREF_ATTR_PATTERN = Pattern.compile("(?is)\\bhref\\s*=\\s*([\"'])([^\"']+)\\1");
    private static final Pattern TITLE_ATTR_PATTERN = Pattern.compile("(?is)\\btitle\\s*=\\s*([\"'])([^\"']+)\\1");
    private static final Pattern ARTICLE_URL_PATTERN = Pattern.compile(
            "(?i)^(?:https?:)?//jiancai\\.mysteel\\.com/m/[^\\s\"']+$");
    private static final int MAX_ANCHOR_TEXT_SCAN = 200;
    private static final int GROUP_YEAR = 1;
    private static final int GROUP_MONTH = 2;
    private static final int GROUP_DAY = 3;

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

    /** 在列表页查找指定日期当天所有杭州建筑钢材价格行情文章(按列表顺序, 新→旧)。 */
    public List<String> findArticleUrls(LocalDate date) {
        String listHtml = listHtml(date);
        Set<String> urls = new LinkedHashSet<>();
        Matcher nlistMatcher = NLIST_PATTERN.matcher(listHtml);
        if (nlistMatcher.find()) {
            Matcher itemMatcher = LIST_ITEM_PATTERN.matcher(nlistMatcher.group(1));
            while (itemMatcher.find()) {
                String itemHtml = itemMatcher.group(1);
                LocalDate itemDate = extractListItemDate(itemHtml);
                collectMatchingUrls(itemHtml, itemDate, date, urls);
            }
        } else {
            collectMatchingUrls(listHtml, null, date, urls);
        }
        return new ArrayList<>(urls);
    }

    /** 下载行情文章 HTML。 */
    public String fetchArticle(String articleUrl) {
        return fetcher.fetch(articleUrl, "行情文章");
    }

    private static void collectMatchingUrls(String htmlFragment,
                                            LocalDate itemDate,
                                            LocalDate targetDate,
                                            Set<String> urls) {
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
            if (matchesTargetQuote(href, title, itemDate, targetDate)) {
                urls.add(href);
            }
        }
    }

    private static boolean matchesTargetQuote(String articleUrl,
                                              String title,
                                              LocalDate itemDate,
                                              LocalDate targetDate) {
        if (!MysteelArticleParser.isHangzhouQuoteTitle(title)) {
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

    private static LocalDate extractListItemDate(String itemHtml) {
        Matcher matcher = LIST_ITEM_DATE_PATTERN.matcher(itemHtml);
        if (!matcher.find()) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(matcher.group(GROUP_YEAR)),
                    Integer.parseInt(matcher.group(GROUP_MONTH)),
                    Integer.parseInt(matcher.group(GROUP_DAY)));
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
        int closeIndex = window.toLowerCase(java.util.Locale.ROOT).indexOf("</a>");
        if (closeIndex < 0) {
            return "";
        }
        int nextOpenIndex = window.toLowerCase(java.util.Locale.ROOT).indexOf("<a");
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
