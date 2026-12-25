package com.leo.erp.market.service;

import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.market.domain.entity.SteelArticle;
import com.leo.erp.market.domain.entity.SteelQuote;
import com.leo.erp.market.repository.SteelArticleRepository;
import com.leo.erp.market.repository.SteelQuoteRepository;
import com.leo.erp.market.steelx.SteelxArticleParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SteelQuoteStore 批量预加载 + saveAll 与并发冲突后独立只读事务恢复测试（防 PG 25P02）。
 */
@ExtendWith(MockitoExtension.class)
class SteelQuoteStoreTest {

    private static final String AES_KEY = "0123456789abcdef";
    private static final LocalDate DATE = LocalDate.of(2026, 9, 9);

    @Mock
    private SteelArticleRepository articleRepository;

    @Mock
    private SteelQuoteRepository quoteRepository;

    private RecordingTransactionManager txManager;
    private SteelQuoteStore store;

    @BeforeEach
    void setUp() {
        txManager = new RecordingTransactionManager();
        store = new SteelQuoteStore(articleRepository, quoteRepository, new SnowflakeIdGenerator(1), txManager);
    }

    @Test
    void persistArticle_batchPreloadsAndSavesAllOnce() {
        String url = "https://jiancai.mysteel.com/m/26090915/A.html";
        SteelQuote existing = new SteelQuote();
        existing.setId(500L);
        existing.setSource(SteelQuoteStore.SOURCE_MYSTEEL);
        existing.setMarket("杭州");
        existing.setQuoteDate(DATE);
        existing.setPeriod("下午");
        existing.setBreed("螺纹钢");
        existing.setSpec("Φ16-25");
        existing.setMaterial("HRB400E");
        existing.setFactory("中天");
        existing.setPrice(new BigDecimal("3200"));

        when(articleRepository.findBySourceAndArticleUrl(SteelQuoteStore.SOURCE_MYSTEEL, url))
                .thenReturn(Optional.empty());
        when(quoteRepository.findBySourceAndMarketAndQuoteDateAndPeriod(
                SteelQuoteStore.SOURCE_MYSTEEL, "杭州", DATE, "下午"))
                .thenReturn(List.of(existing));

        String html = mysteelHtml("2026年9月9日(15:40)杭州市场建筑钢材价格行情",
                row("螺纹钢", "Φ16-25", "HRB400E", "中天", "3260", "+10", "货少")
                        + row("盘螺", "Φ8-10", "HRB400E", "永钢", "3510", "-5", ""));

        SteelArticle saved = store.persistArticle(url, html, "杭州");

        assertThat(saved.getRowCount()).isEqualTo(2);
        verify(quoteRepository, times(1)).findBySourceAndMarketAndQuoteDateAndPeriod(
                SteelQuoteStore.SOURCE_MYSTEEL, "杭州", DATE, "下午");
        verify(quoteRepository, never())
                .findBySourceAndMarketAndQuoteDateAndPeriodAndBreedAndSpecAndMaterialAndFactoryAndDeletedFlagFalse(
                        anyString(), anyString(), any(), anyString(), anyString(), anyString(), anyString(), anyString());
        verify(quoteRepository, never()).save(any(SteelQuote.class));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<SteelQuote>> savedCaptor = ArgumentCaptor.forClass(Iterable.class);
        verify(quoteRepository, times(1)).saveAll(savedCaptor.capture());
        List<SteelQuote> persisted = new ArrayList<>();
        savedCaptor.getValue().forEach(persisted::add);
        assertThat(persisted).hasSize(2);
        assertThat(existing.getPrice()).isEqualByComparingTo("3260");
        assertThat(txManager.events).containsExactly("begin:write", "commit:write");
    }

    @Test
    void persistArticle_onConflict_recoversInFreshReadOnlyTransactionAfterRollback() {
        String url = "https://jiancai.mysteel.com/m/26090915/RACE.html";
        SteelArticle winner = new SteelArticle();
        winner.setId(999L);
        winner.setArticleUrl(url);

        when(articleRepository.findBySourceAndArticleUrl(SteelQuoteStore.SOURCE_MYSTEEL, url))
                .thenReturn(Optional.empty());
        when(articleRepository.saveAndFlush(any(SteelArticle.class)))
                .thenThrow(new DataIntegrityViolationException("uk_steel_article_source_url"));
        when(articleRepository.findBySourceAndArticleUrlAndDeletedFlagFalse(SteelQuoteStore.SOURCE_MYSTEEL, url))
                .thenAnswer(invocation -> {
                    // 关键断言: 冲突后的回查必须发生在独立只读事务中, 且原写事务已回滚(避免 PG 25P02)
                    assertThat(txManager.events).containsExactly("begin:write", "rollback:write", "begin:readOnly");
                    return Optional.of(winner);
                });

        String html = mysteelHtml("2026年9月9日(15:40)杭州市场建筑钢材价格行情",
                row("螺纹钢", "Φ16-25", "HRB400E", "中天", "3260", "-", ""));

        SteelArticle recovered = store.persistArticle(url, html, "杭州");

        assertThat(recovered).isSameAs(winner);
        assertThat(txManager.events)
                .containsExactly("begin:write", "rollback:write", "begin:readOnly", "commit:readOnly");
    }

    @Test
    void persistSteelxArticle_batchPreloadsAndRecoversCleanlyOnConflict() {
        String url = "https://www.96369.net/indices/63";
        String datedUrl = url + "#" + DATE;
        SteelxArticleParser.TitleInfo title = new SteelxArticleParser.TitleInfo(DATE, "杭州", "2026年9月9日西本杭州报价");
        List<SteelxArticleParser.SteelxQuoteRow> rows = List.of(
                new SteelxArticleParser.SteelxQuoteRow("螺纹钢", "Φ16", "HRB400E", new BigDecimal("3300"), "9米"),
                new SteelxArticleParser.SteelxQuoteRow("盘螺", "Φ8", "HRB400E", new BigDecimal("3520"), "-")
        );

        when(articleRepository.findBySourceAndArticleUrlAndDeletedFlagFalse(SteelQuoteStore.SOURCE_STEELX, datedUrl))
                .thenReturn(Optional.empty());
        when(articleRepository.findBySourceAndArticleUrl(SteelQuoteStore.SOURCE_STEELX, datedUrl))
                .thenReturn(Optional.empty());
        when(quoteRepository.findBySourceAndMarketAndQuoteDateAndPeriod(
                SteelQuoteStore.SOURCE_STEELX, "杭州", DATE, SteelxQuoteSyncService.PERIOD_MORNING))
                .thenReturn(List.of());

        SteelArticle saved = store.persistSteelxArticle(url, title, "杭州", rows, SteelQuoteStore.SOURCE_STEELX);

        assertThat(saved.getRowCount()).isEqualTo(2);
        verify(quoteRepository, times(1)).findBySourceAndMarketAndQuoteDateAndPeriod(
                SteelQuoteStore.SOURCE_STEELX, "杭州", DATE, SteelxQuoteSyncService.PERIOD_MORNING);
        verify(quoteRepository, never())
                .findBySourceAndMarketAndQuoteDateAndPeriodAndBreedAndSpecAndMaterialAndFactory(
                        anyString(), anyString(), any(), anyString(), anyString(), anyString(), anyString(), anyString());
        verify(quoteRepository, times(1)).saveAll(any());
        assertThat(txManager.events).containsExactly("begin:write", "commit:write");
    }

    @Test
    void persistSteelxArticle_onConflict_recoversInFreshReadOnlyTransaction() {
        String url = "https://www.96369.net/indices/63";
        String datedUrl = url + "#" + DATE;
        SteelxArticleParser.TitleInfo title = new SteelxArticleParser.TitleInfo(DATE, "杭州", "2026年9月9日西本杭州报价");
        List<SteelxArticleParser.SteelxQuoteRow> rows = List.of(
                new SteelxArticleParser.SteelxQuoteRow("螺纹钢", "Φ16", "HRB400E", new BigDecimal("3300"), "9米")
        );
        SteelArticle winner = new SteelArticle();
        winner.setId(888L);
        winner.setArticleUrl(datedUrl);

        when(articleRepository.findBySourceAndArticleUrlAndDeletedFlagFalse(SteelQuoteStore.SOURCE_STEELX, datedUrl))
                .thenReturn(Optional.empty());
        when(articleRepository.findBySourceAndArticleUrl(SteelQuoteStore.SOURCE_STEELX, datedUrl))
                .thenReturn(Optional.empty())
                .thenAnswer(invocation -> {
                    assertThat(txManager.events).containsExactly("begin:write", "rollback:write", "begin:readOnly");
                    return Optional.of(winner);
                });
        when(articleRepository.saveAndFlush(any(SteelArticle.class)))
                .thenThrow(new DataIntegrityViolationException("uk_steel_article_source_url"));

        SteelArticle recovered = store.persistSteelxArticle(url, title, "杭州", rows, SteelQuoteStore.SOURCE_STEELX);

        assertThat(recovered).isSameAs(winner);
        assertThat(txManager.events)
                .containsExactly("begin:write", "rollback:write", "begin:readOnly", "commit:readOnly");
    }

    private static final class RecordingTransactionManager implements PlatformTransactionManager {

        private final List<String> events = new ArrayList<>();

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            assertThat(definition.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            String kind = definition.isReadOnly() ? "readOnly" : "write";
            events.add("begin:" + kind);
            return new TaggedStatus(kind);
        }

        @Override
        public void commit(TransactionStatus status) {
            events.add("commit:" + ((TaggedStatus) status).kind);
        }

        @Override
        public void rollback(TransactionStatus status) {
            events.add("rollback:" + ((TaggedStatus) status).kind);
        }
    }

    private static final class TaggedStatus extends SimpleTransactionStatus {
        private final String kind;

        private TaggedStatus(String kind) {
            this.kind = kind;
        }
    }

    private String mysteelHtml(String title, String rowsHtml) {
        String mapping = "0-A,1-B,2-C,3-D,4-E,5-F,6-G,7-H,8-I,9-J";
        String encryptedMapping = aesCbcBase64(padWithTab(mapping));
        return """
                <h1>%s</h1>
                <table id="marketTable" k="%s" m="%s">
                  <tbody>%s</tbody>
                </table>
                """.formatted(title,
                Base64.getEncoder().encodeToString(AES_KEY.getBytes(StandardCharsets.UTF_8)),
                encryptedMapping,
                rowsHtml);
    }

    private String row(String breed, String spec, String material, String factory,
                       String price, String change, String remark) {
        return """
                <tr data-sort="sort">
                  <td>%s</td><td>%s</td><td>%s</td><td>%s</td>
                  <td data-encrypt-v="%s">x</td><td data-encrypt-v="%s">x</td><td>%s</td>
                </tr>
                """.formatted(breed, spec, material, factory, cipher(price), cipher(change), remark);
    }

    private String cipher(String plain) {
        String reversed = new StringBuilder(plain).reverse().toString();
        StringBuilder mapped = new StringBuilder(reversed.length());
        for (int i = 0; i < reversed.length(); i++) {
            char ch = reversed.charAt(i);
            mapped.append(ch >= '0' && ch <= '9' ? (char) ('A' + (ch - '0')) : ch);
        }
        return mapped.reverse().toString();
    }

    private String aesCbcBase64(byte[] data) {
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(AES_KEY.getBytes(StandardCharsets.UTF_8), "AES"),
                    new IvParameterSpec("abcdefghijklmnop".getBytes(StandardCharsets.UTF_8)));
            return Base64.getEncoder().encodeToString(cipher.doFinal(data));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private byte[] padWithTab(String plain) {
        int blockSize = 16;
        int paddedLength = Math.max(((plain.length() + blockSize - 1) / blockSize) * blockSize, blockSize);
        byte[] result = new byte[paddedLength];
        byte[] plainBytes = plain.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(plainBytes, 0, result, 0, plainBytes.length);
        Arrays.fill(result, plainBytes.length, paddedLength, (byte) '\t');
        return result;
    }
}
