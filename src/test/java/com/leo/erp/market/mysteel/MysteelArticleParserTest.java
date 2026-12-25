package com.leo.erp.market.mysteel;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MysteelArticleParserTest {

    private static final String AES_KEY = "0123456789abcdef";

    @Test
    void decryptRows_parsesTableRowsAndSkipsInvalid() {
        String html = articleHtml("2026年9月9日(15:40)杭州市场建筑钢材价格行情", """
                <tr data-sort="sort">
                  <td>螺纹钢</td><td>Φ16-25</td><td>HRB400E</td><td>中天</td>
                  <td data-encrypt-v="%s">x</td><td data-encrypt-v="%s">x</td><td>货少</td>
                </tr>
                <tr data-sort="sort">
                  <td>盘螺</td><td>Φ8-10</td><td>HRB400E</td><td>中天</td>
                  <td data-encrypt-v="%s">x</td><td data-encrypt-v="%s">x</td><td>Φ6:3540</td>
                </tr>
                <tr>
                  <td>表头行不解析</td><td></td><td></td><td></td><td></td><td></td>
                </tr>
                <tr data-sort="sort">
                  <td>高线</td><td>Φ8-10</td><td>HPB300</td><td>亚新</td>
                  <td>x</td><td>x</td><td></td>
                </tr>
                """.formatted(
                priceCipher("3260"), priceCipher("-"),
                priceCipher("3510"), priceCipher("-5"),
                "no-attr"));

        List<MysteelArticleParser.SteelQuoteRow> rows = MysteelArticleParser.decryptRows(html);

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).breed()).isEqualTo("螺纹钢");
        assertThat(rows.get(0).spec()).isEqualTo("Φ16-25");
        assertThat(rows.get(0).material()).isEqualTo("HRB400E");
        assertThat(rows.get(0).factory()).isEqualTo("中天");
        assertThat(rows.get(0).price()).isEqualByComparingTo("3260");
        assertThat(rows.get(0).change()).isEqualTo("-");
        assertThat(rows.get(0).remark()).isEqualTo("货少");
        assertThat(rows.get(1).spec()).isEqualTo("Φ8-10");
        assertThat(rows.get(1).price()).isEqualByComparingTo("3510");
        assertThat(rows.get(1).change()).isEqualTo("-5");
        assertThat(rows.get(1).remark()).isEqualTo("Φ6:3540");
    }

    @Test
    void decryptRows_skipsNonNumericPrice() {
        String html = articleHtml("2026年9月9日(10:30)杭州市场建筑钢材价格行情", """
                <tr data-sort="sort">
                  <td>螺纹钢</td><td>Φ16</td><td>HRB400E</td><td>中天</td>
                  <td data-encrypt-v="%s">x</td><td></td><td></td>
                </tr>
                """.formatted(priceCipher("0-12")));

        assertThat(MysteelArticleParser.decryptRows(html)).isEmpty();
    }

    @Test
    void decryptRows_unescapesEntities() {
        String html = articleHtml("2026年9月9日(10:30)杭州市场建筑钢材价格行情", """
                <tr data-sort="sort">
                  <td>螺纹钢</td><td>Φ16</td><td>HRB400E</td><td>中天&nbsp;钢铁</td>
                  <td data-encrypt-v="%s">x</td><td></td><td>A&amp;B</td>
                </tr>
                """.formatted(priceCipher("3260")));

        MysteelArticleParser.SteelQuoteRow row = MysteelArticleParser.decryptRows(html).get(0);
        assertThat(row.factory()).isEqualTo("中天 钢铁");
        assertThat(row.remark()).isEqualTo("A&B");
    }

    @Test
    void parseTitle_extractsDateAndTime() {
        String html = articleHtml("2026年9月9日(15:40)杭州市场建筑钢材价格行情", "");
        MysteelArticleParser.TitleInfo title = MysteelArticleParser.parseTitle(html);
        assertThat(title.articleDate()).isEqualTo(LocalDate.of(2026, 9, 9));
        assertThat(title.hhmm()).isEqualTo("1540");
        assertThat(title.fullTitle()).isEqualTo("2026年9月9日(15:40)杭州市场建筑钢材价格行情");
    }

    @Test
    void parseTitle_supportsFullwidthParentheses() {
        String html = articleHtml("2026年9月10日（9:30）杭州市场建筑钢材价格行情", "");
        MysteelArticleParser.TitleInfo title = MysteelArticleParser.parseTitle(html);
        assertThat(title.articleDate()).isEqualTo(LocalDate.of(2026, 9, 10));
        assertThat(title.hhmm()).isEqualTo("0930");
        assertThat(title.fullTitle()).isEqualTo("2026年9月10日（9:30）杭州市场建筑钢材价格行情");
    }

    @Test
    void parseTitle_supportsFullwidthColonAndWhitespace() {
        String html = articleHtml("2026年 9月 10日 （ 15 ： 40 ） 杭州市场建筑钢材价格行情", "");
        MysteelArticleParser.TitleInfo title = MysteelArticleParser.parseTitle(html);
        assertThat(title.articleDate()).isEqualTo(LocalDate.of(2026, 9, 10));
        assertThat(title.hhmm()).isEqualTo("1540");
        assertThat(title.fullTitle()).contains("杭州市场建筑钢材价格行情");
    }

    @Test
    void parseTitle_fallsBackToPublishTimestampWhenTimeMissingInTitle() {
        String html = """
                <h1>2026年9月10日杭州市场建筑钢材价格行情</h1>
                <span class="article-time">发布时间：2026-09-10 13:20:05</span>
                """;
        MysteelArticleParser.TitleInfo title = MysteelArticleParser.parseTitle(html);
        assertThat(title.articleDate()).isEqualTo(LocalDate.of(2026, 9, 10));
        assertThat(title.hhmm()).isEqualTo("1320");
        assertThat(title.fullTitle()).isEqualTo("2026年9月10日杭州市场建筑钢材价格行情");
    }

    @Test
    void parseTitle_fallsBackToPeriodKeywordsWhenTimestampMissing() {
        assertThat(MysteelArticleParser.parseTitle("<h1>2026年9月10日杭州市场建筑钢材早盘价格行情</h1>").hhmm())
                .isEqualTo("1000");
        assertThat(MysteelArticleParser.parseTitle("<h1>2026年9月10日(午盘)杭州市场建筑钢材价格行情</h1>").hhmm())
                .isEqualTo("1200");
        assertThat(MysteelArticleParser.parseTitle("<h1>2026年9月10日杭州市场建筑钢材下午价格行情</h1>").hhmm())
                .isEqualTo("1500");
    }

    @Test
    void parseTitle_parsesRealDec18MorningArticleWithoutTimeInTitle() {
        String html = """
                <head>
                  <meta name="publish" content="published at 2026-12-18 15:10:04 from unknown" />
                  <title>杭州钢筋|螺纹钢|圆钢|盘螺|高线今日价格、价格行情、最新报价（2026年12月18日）-我的钢铁网</title>
                  <meta name="detailTit" content="2026年12月18日杭州市场建筑钢材价格行情" />
                  <script type="application/ld+json">
                    {"headline": "2026年12月18日杭州市场建筑钢材价格行情", "datePublished": "2026-12-18T09:40:00+08:00"}
                  </script>
                </head>
                <body>
                  <h1 class="content-title">2026年12月18日杭州市场建筑钢材价格行情</h1>
                  <span class="content-info-text publish-time">2026-12-18 09:40</span>
                  <aside>
                    <a href="https://jiancai.mysteel.com/m/26121715/X.html">2026年12月17日(15:35)杭州市场建筑钢材价格行情</a>
                  </aside>
                </body>
                """;
        MysteelArticleParser.TitleInfo title = MysteelArticleParser.parseTitle(
                html, "https://jiancai.mysteel.com/m/26121809/B0F16B99446FE5D5.html");
        assertThat(title.articleDate()).isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(title.hhmm()).isEqualTo("0940");
        assertThat(title.fullTitle()).isEqualTo("2026年12月18日杭州市场建筑钢材价格行情");
    }

    @Test
    void parseTitle_supportsEditorialTitleVariantsAndUrlFallback() {
        String omittedMarketAndYear = """
                <h1 class="content-title">12月18日杭州建筑钢材价格行情（更新）</h1>
                <span class="content-info-text publish-time">2026-12-18 09:40</span>
                """;
        MysteelArticleParser.TitleInfo variant = MysteelArticleParser.parseTitle(omittedMarketAndYear);
        assertThat(variant.articleDate()).isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(variant.hhmm()).isEqualTo("0940");
        assertThat(variant.fullTitle()).isEqualTo("12月18日杭州建筑钢材价格行情（更新）");

        assertThat(MysteelArticleParser.parseTitle("<h1>2026年12月18日（9点30分）杭州市场建筑钢材价格行情</h1>").hhmm())
                .isEqualTo("0930");
        assertThat(MysteelArticleParser.parseTitle("<h1>2026年12月18日(9点半)杭州市场建筑钢材价格行情</h1>").hhmm())
                .isEqualTo("0930");

        MysteelArticleParser.TitleInfo urlFallback = MysteelArticleParser.parseTitle(
                "<h1>2026年12月18日杭州市场建筑钢材价格行情</h1>",
                "https://jiancai.mysteel.com/m/26121809/B0F16B99446FE5D5.html");
        assertThat(urlFallback.articleDate()).isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(urlFallback.hhmm()).isEqualTo("0900");
    }

    @Test
    void parseTitle_fallsBackToContentStructureWhenEditorialTitleIsArbitrary() {
        String html = """
                <h1 class="content-title">杭城早盘最新报价</h1>
                <span class="content-info-text publish-time">2026-12-26 09:35</span>
                <table id="marketTable" class="table" breed="010101"></table>
                """;
        MysteelArticleParser.TitleInfo info = MysteelArticleParser.parseTitle(
                html, "https://jiancai.mysteel.com/m/26122609/WEIRD.html");
        assertThat(info.articleDate()).isEqualTo(LocalDate.of(2026, 12, 26));
        assertThat(info.hhmm()).isEqualTo("0935");
        assertThat(info.fullTitle()).isEqualTo("杭城早盘最新报价");

        String noTimestampHtml = """
                <h1 class="content-title">早盘最新价格</h1>
                <table id="marketTable" class="table" breed="010101"></table>
                """;
        MysteelArticleParser.TitleHint hint = new MysteelArticleParser.TitleHint(
                "早盘最新价格", java.time.LocalDateTime.of(2026, 12, 26, 9, 38));
        MysteelArticleParser.TitleInfo fromHint = MysteelArticleParser.parseTitle(
                noTimestampHtml, "https://jiancai.mysteel.com/m/26122609/WEIRD2.html", hint);
        assertThat(fromHint.articleDate()).isEqualTo(LocalDate.of(2026, 12, 26));
        assertThat(fromHint.hhmm()).isEqualTo("0938");
        assertThat(fromHint.fullTitle()).isEqualTo("早盘最新价格");
    }

    @Test
    void parseTitle_rejectsNonDailyQuoteTitle() {
        String html = """
                <h1 class="content-title">2026年12月18日杭州市场建筑钢材工程采购价格行情</h1>
                <span class="content-info-text publish-time">2026-12-18 09:40</span>
                <table id="marketTable" class="table" breed="010101"></table>
                """;
        assertThatThrownBy(() -> MysteelArticleParser.parseTitle(
                html, "https://jiancai.mysteel.com/m/26121809/ENG.html"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("无法从文章解析行情时间")
                .hasMessageContaining("工程采购");
    }

    @Test
    void parseTitle_rejectsMissingTitleAndIncludesRawTitle() {
        String html = articleHtml("其他文章标题", "");
        assertThatThrownBy(() -> MysteelArticleParser.parseTitle(html))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("无法从文章解析行情时间")
                .hasMessageContaining("其他文章标题");
    }

    @Test
    void requiresLogin_detectsPlaceholderPriceCells() {
        String loginHtml = """
                <table id="marketTable" class="table">
                  <tr data-sort="sort">
                    <td>螺纹钢</td><td>Φ16-25</td><td>HRB400E</td><td>中天</td>
                    <td data-type="price"><a class="icon-key"></a></td>
                    <td data-type="raise"><a class="icon-key"></a></td>
                    <td></td>
                  </tr>
                </table>
                """;
        assertThat(MysteelArticleParser.requiresLogin(loginHtml)).isTrue();
        // 正常的 k/m 加密页不能被误判成登录页
        assertThat(MysteelArticleParser.requiresLogin(articleHtml("标题", ""))).isFalse();
    }

    @Test
    void decryptRows_rejectsMissingTable() {
        assertThatThrownBy(() -> MysteelArticleParser.decryptRows("<p>no table</p>"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("marketTable");
    }

    // ---------------------------------------------------------------- fixtures

    private String articleHtml(String title, String tableRows) {
        String mapping = "0-A,1-B,2-C,3-D,4-E,5-F,6-G,7-H,8-I,9-J";
        String encryptedMapping = aesCbcBase64(padWithTab(mapping));
        return """
                <h1>%s</h1>
                <table id="marketTable" k="%s" m="%s">
                  <tbody>
                  %s
                  </tbody>
                </table>
                """.formatted(title,
                Base64.getEncoder().encodeToString(AES_KEY.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                encryptedMapping, tableRows);
    }

    /** 数字->大写字母密文: 反转 -> 替换 -> 反转。 */
    private String priceCipher(String price) {
        String reversed = new StringBuilder(price).reverse().toString();
        StringBuilder mapped = new StringBuilder(reversed.length());
        for (int i = 0; i < reversed.length(); i++) {
            char ch = reversed.charAt(i);
            if (ch >= '0' && ch <= '9') {
                mapped.append((char) ('A' + (ch - '0')));
            } else {
                mapped.append(ch);
            }
        }
        return mapped.reverse().toString();
    }

    private String aesCbcBase64(byte[] data) {
        try {
            javax.crypto.Cipher cipher = javax.crypto.Cipher.getInstance("AES/CBC/NoPadding");
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,
                    new javax.crypto.spec.SecretKeySpec(AES_KEY.getBytes(java.nio.charset.StandardCharsets.UTF_8), "AES"),
                    new javax.crypto.spec.IvParameterSpec(MysteelPriceDecryptor.FIXED_IV));
            return Base64.getEncoder().encodeToString(cipher.doFinal(data));
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private byte[] padWithTab(String plain) {
        int blockSize = 16;
        int paddedLength = Math.max(((plain.length() + blockSize - 1) / blockSize) * blockSize, blockSize);
        byte[] result = new byte[paddedLength];
        byte[] plainBytes = plain.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        System.arraycopy(plainBytes, 0, result, 0, plainBytes.length);
        java.util.Arrays.fill(result, plainBytes.length, paddedLength, (byte) '\t');
        return result;
    }
}
