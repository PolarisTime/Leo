package com.leo.erp.market.mysteel;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mysteel 行情文章 HTML 解析: 标题时间、加密参数(k/m)、行情表格行。
 * 正则口径与既有 Python 脚本保持一致。
 */
public final class MysteelArticleParser {

    /** 形如 "2026年9月9日(15:40)杭州市场建筑钢材价格行情"; 括号/冒号兼容全角与半角，允许可选空白。 */
    static final Pattern TITLE_PATTERN = Pattern.compile(
            "(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日\\s*[（(]\\s*(\\d{1,2})\\s*[:：]\\s*(\\d{2})\\s*[)）]\\s*杭州市场建筑钢材价格行情");
    /** 标题缺少 (HH:mm) 时的宽容日期标题兜底模式。 */
    private static final Pattern TITLE_DATE_ONLY_PATTERN = Pattern.compile(
            "(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日[^<\\r\\n\"']{0,24}?杭州市场建筑钢材[^<\\r\\n\"']{0,16}?价格行情");
    private static final Pattern INLINE_TIME_PATTERN = Pattern.compile("(?<!\\d)(\\d{1,2})\\s*[:：]\\s*(\\d{2})(?!\\d)");
    private static final Pattern PUBLISH_CONTEXT_TIMESTAMP_PATTERN = Pattern.compile(
            "(?is)(?:publish|pubtime|pubdate|发布时间|article-time|class=\"[^\"]*time[^\"]*\"|datetime)[^\\d]{0,40}"
                    + "(\\d{4})\\s*[-/.年]\\s*(\\d{1,2})\\s*[-/.月]\\s*(\\d{1,2})\\s*日?(?:\\s+|T)(\\d{1,2})\\s*[:：]\\s*(\\d{2})(?:[:：]\\d{2})?");
    private static final Pattern GENERAL_TIMESTAMP_PATTERN = Pattern.compile(
            "(\\d{4})\\s*[-/.年]\\s*(\\d{1,2})\\s*[-/.月]\\s*(\\d{1,2})\\s*日?(?:\\s+|T)(\\d{1,2})\\s*[:：]\\s*(\\d{2})(?:[:：]\\d{2})?");
    private static final Pattern H1_PATTERN = Pattern.compile("(?is)<h1[^>]*>(.*?)</h1>");
    private static final Pattern HTML_TITLE_PATTERN = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final int MAX_RAW_TITLE_LENGTH = 120;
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

    /** 从标题解析出的行情时间信息。 */
    public record TitleInfo(java.time.LocalDate articleDate, String hhmm, String fullTitle) {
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
        String first = kmMatcher.group(1) != null ? kmMatcher.group(1) : kmMatcher.group(3);
        String second = kmMatcher.group(2) != null ? kmMatcher.group(2) : kmMatcher.group(4);
        // k 属性以 "==" 结尾的为密钥, 否则第一个为密文
        String key = first.endsWith("==") ? first : second;
        String encryptedMapping = first.endsWith("==") ? second : first;
        return MysteelPriceDecryptor.create(key, encryptedMapping);
    }

    /** 解析标题中的行情日期与发布时间, hhmm 形式如 1540。 */
    public static TitleInfo parseTitle(String articleHtml) {
        if (articleHtml == null || articleHtml.isBlank()) {
            throw new IllegalStateException("无法从文章解析行情时间");
        }
        Matcher matcher = TITLE_PATTERN.matcher(articleHtml);
        if (matcher.find()) {
            java.time.LocalDate date = parseDateOrNull(matcher.group(1), matcher.group(2), matcher.group(3));
            String hhmm = parseHhmmOrNull(matcher.group(4), matcher.group(5));
            if (date != null && hhmm != null) {
                return new TitleInfo(date, hhmm, matcher.group().trim());
            }
        }
        Matcher dateOnlyMatcher = TITLE_DATE_ONLY_PATTERN.matcher(articleHtml);
        if (dateOnlyMatcher.find()) {
            java.time.LocalDate date = parseDateOrNull(
                    dateOnlyMatcher.group(1), dateOnlyMatcher.group(2), dateOnlyMatcher.group(3));
            String matchedTitle = dateOnlyMatcher.group().trim();
            if (date != null) {
                String fallbackHhmm = resolveFallbackHhmm(matchedTitle, articleHtml, date);
                if (fallbackHhmm != null) {
                    return new TitleInfo(date, fallbackHhmm, matchedTitle);
                }
            }
        }
        String rawTitle = extractRawTitle(articleHtml);
        String detail = rawTitle.isEmpty() ? "" : "，原始标题: " + rawTitle;
        throw new IllegalStateException("无法从文章解析行情时间" + detail);
    }

    private static String resolveFallbackHhmm(String matchedTitle, String articleHtml, java.time.LocalDate articleDate) {
        Matcher inlineTime = INLINE_TIME_PATTERN.matcher(matchedTitle);
        if (inlineTime.find()) {
            String hhmm = parseHhmmOrNull(inlineTime.group(1), inlineTime.group(2));
            if (hhmm != null) {
                return hhmm;
            }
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
        return inferHhmmFromPeriodKeywords(extractRawTitle(articleHtml));
    }

    private static String extractPublishTimestampHhmm(String articleHtml,
                                                      java.time.LocalDate expectedDate,
                                                      Pattern pattern) {
        Matcher matcher = pattern.matcher(articleHtml);
        while (matcher.find()) {
            java.time.LocalDate candidateDate = parseDateOrNull(matcher.group(1), matcher.group(2), matcher.group(3));
            if (!expectedDate.equals(candidateDate)) {
                continue;
            }
            String hhmm = parseHhmmOrNull(matcher.group(4), matcher.group(5));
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

    private static java.time.LocalDate parseDateOrNull(String year, String month, String day) {
        try {
            return java.time.LocalDate.of(Integer.parseInt(year), Integer.parseInt(month), Integer.parseInt(day));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String parseHhmmOrNull(String hourText, String minuteText) {
        try {
            int hour = Integer.parseInt(hourText);
            int minute = Integer.parseInt(minuteText);
            if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
                return null;
            }
            return String.format("%02d%02d", hour, minute);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    static String extractRawTitle(String articleHtml) {
        if (articleHtml == null || articleHtml.isBlank()) {
            return "";
        }
        String candidate = extractTagText(H1_PATTERN, articleHtml);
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
