package com.leo.erp.common.collab;

import com.leo.erp.common.config.ProdCorsStartupValidator;
import jakarta.annotation.PostConstruct;
import jakarta.validation.constraints.Positive;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.validation.annotation.Validated;

/**
 * 实时协作（Node 边车 {@code leo/collab-server}）的票据配置，被所有协作房间共用
 * （供应商价格表 {@code supplier-price-list:<listId>}、报单比价 {@code quote-sheet:<sheetId>} …）。
 *
 * <p>三个值都必须与边车对齐，否则浏览器拿到的票据连不上：</p>
 * <ul>
 *   <li>{@code url}：下发给前端的 WebSocket 接入地址，边车默认监听 {@code 11212}；</li>
 *   <li>{@code jwt-secret}：HS256 共享密钥，边车用同一个值验签（环境变量同为
 *       {@code COLLAB_JWT_SECRET}）；</li>
 *   <li>{@code token-ttl-seconds}：短票据有效期，过期后前端重新 POST 取票即可，不需要续期接口。</li>
 * </ul>
 *
 * <p><b>开发态兜底密钥</b>与边车 {@code DEV_INSECURE_JWT_SECRET} 取同一个字面量：本地两个人
 * clone 下来不配任何环境变量也能联调通。生产环境（{@code prod} profile 且协作启用时）必须显式配置
 * 强密钥 {@code COLLAB_JWT_SECRET} 与非回环地址 {@code LEO_COLLAB_URL}，否则启动即 fail-fast；
 * 非生产环境仍保持 warn 提醒以支持零配置开发与单测。</p>
 */
@Slf4j
@Validated
@ConfigurationProperties(prefix = "leo.collab")
public class CollabSessionProperties implements EnvironmentAware {

    /**
     * 开发态固定密钥，必须与边车 {@code collab-server/src/config.ts} 的
     * {@code DEV_INSECURE_JWT_SECRET} 完全一致，否则开发环境下 Java 签的票据边车验不过。
     */
    public static final String DEV_INSECURE_JWT_SECRET = "leo-collab-dev-insecure-secret";

    public static final String JWT_SECRET_ENV = "COLLAB_JWT_SECRET";
    public static final String URL_ENV = "LEO_COLLAB_URL";

    private static final Pattern IPV4_LOOPBACK_HOST = Pattern.compile("^127(?:\\.\\d{1,3}){3}$");

    /** 是否启用实时协作能力（默认启用；生产若未部署协作边车可显式置为 false 关闭校验）。 */
    private boolean enabled = true;

    /** 边车 WebSocket 接入地址（浏览器直连或经 nginx 反代）。 */
    private String url = "ws://127.0.0.1:11212/collab";

    /** HS256 共享密钥；改它就等于让所有在线票据失效。 */
    private String jwtSecret = DEV_INSECURE_JWT_SECRET;

    /** 短票据有效期（秒）。默认 600 秒 = 10 分钟。 */
    @Positive
    private long tokenTtlSeconds = 600;

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    /** 生产环境启动门禁：拒绝空密钥、开发态默认密钥以及回环 WS 地址；非生产仅告警。 */
    @PostConstruct
    void validateStartupConfiguration() {
        validate(environment);
    }

    void validate(Environment activeEnvironment) {
        if (!enabled) {
            return;
        }
        String normalizedSecret = jwtSecret == null ? "" : jwtSecret.trim();
        String normalizedUrl = url == null ? "" : url.trim();
        boolean isProd = activeEnvironment != null && ProdCorsStartupValidator.isProdProfile(activeEnvironment);
        if (isProd) {
            if (normalizedSecret.isEmpty() || DEV_INSECURE_JWT_SECRET.equals(normalizedSecret)) {
                throw new IllegalStateException(
                        "生产环境实时协作密钥配置不安全: 必须设置非空且非开发默认值的 "
                                + JWT_SECRET_ENV + "（禁止使用 " + DEV_INSECURE_JWT_SECRET + "）");
            }
            if (normalizedUrl.isEmpty() || isLoopbackUrl(normalizedUrl)) {
                throw new IllegalStateException(
                        "生产环境实时协作 WebSocket 地址配置不安全: 必须将 " + URL_ENV
                                + " 配置为公网/内网真实接入地址，禁止为空或指向回环地址（127.0.0.1 / localhost）: "
                                + (normalizedUrl.isEmpty() ? "<empty>" : normalizedUrl));
            }
            return;
        }
        if (normalizedSecret.isEmpty()) {
            throw new IllegalStateException("leo.collab.jwt-secret 不能为空");
        }
        if (DEV_INSECURE_JWT_SECRET.equals(normalizedSecret)) {
            log.warn("leo.collab.jwt-secret 使用开发态固定密钥，生产环境必须配置 " + JWT_SECRET_ENV
                    + " 并保证与协作边车一致");
        }
    }

    static boolean isLoopbackUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return false;
        }
        String trimmed = rawUrl.trim();
        String host = null;
        try {
            host = URI.create(trimmed).getHost();
        } catch (IllegalArgumentException ignored) {
            // 非标准 URI 形态回退到 authority 解析
        }
        if (host == null) {
            String normalized = trimmed.toLowerCase(Locale.ROOT);
            int schemeEnd = normalized.indexOf("://");
            if (schemeEnd >= 0) {
                String remainder = normalized.substring(schemeEnd + 3);
                int pathStart = remainder.indexOf('/');
                String authority = pathStart >= 0 ? remainder.substring(0, pathStart) : remainder;
                if (authority.startsWith("[")) {
                    int closingBracket = authority.indexOf(']');
                    host = closingBracket >= 0 ? authority.substring(0, closingBracket + 1) : authority;
                } else {
                    host = authority.split(":", 2)[0];
                }
            }
        }
        if (host == null || host.isBlank()) {
            return false;
        }
        String lowerHost = host.toLowerCase(Locale.ROOT);
        return "localhost".equals(lowerHost)
                || "[::1]".equals(lowerHost)
                || "::1".equals(lowerHost)
                || "0.0.0.0".equals(lowerHost)
                || IPV4_LOOPBACK_HOST.matcher(lowerHost).matches();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getJwtSecret() {
        return jwtSecret;
    }

    public void setJwtSecret(String jwtSecret) {
        this.jwtSecret = jwtSecret;
    }

    public long getTokenTtlSeconds() {
        return tokenTtlSeconds;
    }

    public void setTokenTtlSeconds(long tokenTtlSeconds) {
        this.tokenTtlSeconds = tokenTtlSeconds;
    }
}
