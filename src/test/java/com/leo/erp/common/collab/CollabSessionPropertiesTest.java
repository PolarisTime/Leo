package com.leo.erp.common.collab;

import com.leo.erp.attachment.config.AttachmentProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.tomcat.autoconfigure.TomcatServerProperties;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 实时协作配置生产 fail-fast 校验与生产安全/磁盘防耗尽配置契约测试。
 */
class CollabSessionPropertiesTest {

    private static MockEnvironment environment(String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        return env;
    }

    @Test
    void prod_rejectsDevDefaultSecret() {
        CollabSessionProperties props = new CollabSessionProperties();
        props.setUrl("wss://erp.example.com/collab");
        props.setJwtSecret(CollabSessionProperties.DEV_INSECURE_JWT_SECRET);

        assertThatThrownBy(() -> props.validate(environment("prod")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CollabSessionProperties.JWT_SECRET_ENV);
    }

    @Test
    void prod_rejectsBlankSecret() {
        CollabSessionProperties props = new CollabSessionProperties();
        props.setUrl("wss://erp.example.com/collab");
        props.setJwtSecret("   ");

        assertThatThrownBy(() -> props.validate(environment("prod")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CollabSessionProperties.JWT_SECRET_ENV);
    }

    @Test
    void prod_rejectsLoopbackOrBlankUrls() {
        for (String badUrl : new String[]{
                "",
                "   ",
                "ws://127.0.0.1:11212/collab",
                "wss://localhost:11212/collab",
                "WS://LOCALHOST/collab",
                "ws://[::1]:11212/collab",
                "ws://0.0.0.0:11212/collab"
        }) {
            CollabSessionProperties props = new CollabSessionProperties();
            props.setJwtSecret("super-strong-prod-secret-value-at-least-32-bytes");
            props.setUrl(badUrl);

            assertThatThrownBy(() -> props.validate(environment("prod")))
                    .as("url=%s must fail fast in prod", badUrl)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(CollabSessionProperties.URL_ENV);
        }
    }

    @Test
    void prod_acceptsStrongSecretAndNonLoopbackUrl() {
        CollabSessionProperties props = new CollabSessionProperties();
        props.setJwtSecret("super-strong-prod-secret-value-at-least-32-bytes");
        props.setUrl("wss://erp.example.com/collab");

        assertThatCode(() -> props.validate(environment("prod"))).doesNotThrowAnyException();

        props.setUrl("wss://localhost.example.com/collab");
        assertThatCode(() -> props.validate(environment("prod"))).doesNotThrowAnyException();

        props.setUrl("wss://127.0.0.1.example.com/collab");
        assertThatCode(() -> props.validate(environment("prod"))).doesNotThrowAnyException();
    }

    @Test
    void prod_skipsValidationWhenCollabDisabled() {
        CollabSessionProperties props = new CollabSessionProperties();
        props.setEnabled(false);
        props.setJwtSecret("");
        props.setUrl("");

        assertThatCode(() -> props.validate(environment("prod"))).doesNotThrowAnyException();
    }

    @Test
    void devAndTestProfilesAllowZeroConfigDefaults() {
        CollabSessionProperties props = new CollabSessionProperties();

        assertThatCode(() -> props.validate(environment("dev"))).doesNotThrowAnyException();
        assertThatCode(() -> props.validate(environment("test"))).doesNotThrowAnyException();
        assertThatCode(() -> props.validate(environment())).doesNotThrowAnyException();
    }

    @Test
    void prodYamlEnforcesCollabFailFastAndDiskHardeningSettings() throws IOException {
        StandardEnvironment prodWithoutEnv = loadEnvironment(true, Map.of());
        CollabSessionProperties collab = bind(prodWithoutEnv, "leo.collab", CollabSessionProperties.class);
        assertThat(collab.isEnabled()).isFalse();
        assertThatCode(() -> collab.validate(prodWithoutEnv)).doesNotThrowAnyException();

        StandardEnvironment prodEnabledWithoutSecrets = loadEnvironment(true, Map.of(
                "LEO_COLLAB_ENABLED", "true"
        ));
        CollabSessionProperties enabledCollabWithoutSecrets = bind(
                prodEnabledWithoutSecrets, "leo.collab", CollabSessionProperties.class);
        assertThat(enabledCollabWithoutSecrets.isEnabled()).isTrue();
        assertThatThrownBy(() -> enabledCollabWithoutSecrets.validate(prodEnabledWithoutSecrets))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CollabSessionProperties.JWT_SECRET_ENV);

        TomcatServerProperties prodTomcat = bind(prodWithoutEnv, "server.tomcat", TomcatServerProperties.class);
        assertThat(prodTomcat.getAccesslog().isEnabled()).isTrue();
        assertThat(prodTomcat.getAccesslog().getMaxDays()).isEqualTo(30);

        AttachmentProperties prodAttachment = bind(prodWithoutEnv, "leo.attachment", AttachmentProperties.class);
        assertThat(prodAttachment.getStorage().getLocal().getPath())
                .isNotEqualTo("/tmp/leo/uploads")
                .isEqualTo("/var/lib/leo/uploads");

        StandardEnvironment prodWithEnv = loadEnvironment(true, Map.of(
                "LEO_COLLAB_ENABLED", "true",
                "COLLAB_JWT_SECRET", "prod-secret-value-1234567890abcdef",
                "LEO_COLLAB_URL", "wss://erp.example.com/collab"
        ));
        CollabSessionProperties validProdCollab = bind(prodWithEnv, "leo.collab", CollabSessionProperties.class);
        assertThat(validProdCollab.isEnabled()).isTrue();
        assertThatCode(() -> validProdCollab.validate(prodWithEnv)).doesNotThrowAnyException();

        StandardEnvironment mainEnv = loadEnvironment(false, Map.of());
        TomcatServerProperties mainTomcat = bind(mainEnv, "server.tomcat", TomcatServerProperties.class);
        assertThat(mainTomcat.getAccesslog().getMaxDays()).isEqualTo(30);
    }

    @Test
    void logbackProdProfileDisablesRedundantJsonConsoleAppender() throws IOException {
        String xml = new ClassPathResource("logback-spring.xml")
                .getContentAsString(StandardCharsets.UTF_8);
        int prodStart = xml.indexOf("<springProfile name=\"prod\">");
        assertThat(prodStart).isGreaterThan(0);
        int prodEnd = xml.indexOf("</springProfile>", prodStart);
        String prodBlock = xml.substring(prodStart, prodEnd);

        assertThat(prodBlock).contains("appender-ref ref=\"JSON_FILE\"");
        assertThat(prodBlock).contains("appender-ref ref=\"JSON_ERROR_FILE\"");
        assertThat(prodBlock).doesNotContain("JSON_CONSOLE");
    }

    private static StandardEnvironment loadEnvironment(boolean withProdProfile,
                                                       Map<String, Object> envVars) throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        if (withProdProfile) {
            environment.setActiveProfiles("prod");
        }
        MutablePropertySources sources = environment.getPropertySources();
        sources.addFirst(new MapPropertySource("simulatedEnv", envVars));
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        if (withProdProfile) {
            loader.load("prod", new ClassPathResource("application-prod.yml")).forEach(sources::addLast);
        }
        loader.load("main", new ClassPathResource("application.yml")).forEach(sources::addLast);
        return environment;
    }

    private static <T> T bind(StandardEnvironment environment, String prefix, Class<T> type) {
        Binder binder = new Binder(
                ConfigurationPropertySources.get(environment),
                new PropertySourcesPlaceholdersResolver(environment));
        return binder.bind(prefix, Bindable.of(type))
                .orElseThrow(() -> new AssertionError("无法绑定配置前缀: " + prefix));
    }
}
