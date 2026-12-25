package com.leo.erp.common.config;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import tools.jackson.databind.DefaultTyping;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import tools.jackson.databind.jsontype.PolymorphicTypeValidator;
import tools.jackson.databind.jsontype.impl.DefaultTypeResolverBuilder;

import java.time.Duration;

@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(CacheConfig.class);

    public static final String CACHE_STATIC = "static";
    public static final String CACHE_OPTIONS = "options";
    /**
     * 项目下拉选项专用 region。
     *
     * <p>其 key 形如 {@code leo:project:all:{customerId}}，无法精确逐条失效，
     * 因此项目写入需要 {@code allEntries = true}。若与其他主数据共用 {@code options} region，
     * 一次项目改动就会把供应商/客户/物流商/仓库等全部 options 缓存一并清空，
     * 造成大面积缓存穿透。单独分 region 后影响面收敛到项目自身。</p>
     */
    public static final String CACHE_PROJECT_OPTIONS = "project-options";
    public static final String CACHE_KEY_PREFIX = "leo:cache:v5:";
    static final int CACHE_CLEAR_SCAN_BATCH_SIZE = 256;
    private static final String TYPE_HINT_PROPERTY = "@class";

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory,
                                          JsonMapper jsonMapper,
                                          RedisTuningProperties redisTuningProperties) {
        GenericJacksonJsonRedisSerializer serializer = redisValueSerializer(jsonMapper);

        RedisCacheConfiguration staticConfig = cacheConfiguration(
                redisTuningProperties.getCache().getStaticTtl(),
                serializer
        );
        RedisCacheConfiguration optionsConfig = cacheConfiguration(
                redisTuningProperties.getCache().getOptionsTtl(),
                serializer
        );

        // 禁止默认 BatchStrategies.keys() 在清缓存时发阻塞式 Redis KEYS *，统一走增量 SCAN(256)。
        RedisCacheWriter cacheWriter = RedisCacheWriter.nonLockingRedisCacheWriter(
                connectionFactory,
                BatchStrategies.scan(CACHE_CLEAR_SCAN_BATCH_SIZE)
        );
        return RedisCacheManager.builder(cacheWriter)
                .withCacheConfiguration(CACHE_STATIC, staticConfig)
                .withCacheConfiguration(CACHE_OPTIONS, optionsConfig)
                .withCacheConfiguration(CACHE_PROJECT_OPTIONS, optionsConfig)
                .transactionAware()
                .build();
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            @Override
            public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
                log.warn("缓存读取失败，降级为直查数据源: cache={}, key={}, err={}",
                        cache.getName(), key, exception.toString());
            }

            @Override
            public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
                log.warn("缓存写入失败，忽略并继续: cache={}, key={}, err={}",
                        cache.getName(), key, exception.toString());
            }

            @Override
            public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
                log.warn("缓存失效失败，忽略并继续: cache={}, key={}, err={}",
                        cache.getName(), key, exception.toString());
            }

            @Override
            public void handleCacheClearError(RuntimeException exception, Cache cache) {
                log.warn("缓存清空失败，忽略并继续: cache={}, err={}",
                        cache.getName(), exception.toString());
            }
        };
    }

    static GenericJacksonJsonRedisSerializer redisValueSerializer(JsonMapper jsonMapper) {
        JsonMapper redisJsonMapper = jsonMapper.rebuild()
                .setDefaultTyping(new RedisCacheTypeResolverBuilder(redisCacheTypeValidator()))
                .build();
        return new GenericJacksonJsonRedisSerializer(redisJsonMapper);
    }

    private static PolymorphicTypeValidator redisCacheTypeValidator() {
        return BasicPolymorphicTypeValidator.builder()
                .allowIfSubType("com.leo.erp.")
                .allowIfSubType("java.lang.")
                .allowIfSubType("java.math.")
                .allowIfSubType("java.time.")
                .allowIfSubType("java.util.")
                .build();
    }

    static RedisCacheConfiguration cacheConfiguration(Duration ttl,
                                                      GenericJacksonJsonRedisSerializer serializer) {
        return RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(ttl)
                .prefixCacheNameWith(CACHE_KEY_PREFIX)
                .disableCachingNullValues()
                .serializeKeysWith(
                        RedisSerializationContext.SerializationPair.fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(serializer));
    }

    /**
     * Jackson 3 移除了 {@code DefaultTyping.EVERYTHING}；{@link DefaultTyping#NON_FINAL_AND_RECORDS}
     * 覆盖业务 DTO（含 Java record）与可变集合，但不会为 {@code Stream.toList()} / {@code List.of()}
     * 返回的 {@code final} 不可变集合写外层类型包装。显式纳入容器类型，保证 {@code @Cacheable}
     * 列表返回值在 {@link GenericJacksonJsonRedisSerializer} 下可无损反序列化。
     */
    private static final class RedisCacheTypeResolverBuilder extends DefaultTypeResolverBuilder {

        private static final long serialVersionUID = 1L;

        private RedisCacheTypeResolverBuilder(PolymorphicTypeValidator validator) {
            super(
                    validator,
                    DefaultTyping.NON_FINAL_AND_RECORDS,
                    JsonTypeInfo.As.PROPERTY,
                    JsonTypeInfo.Id.CLASS,
                    TYPE_HINT_PROPERTY
            );
        }

        @Override
        public boolean useForType(JavaType type) {
            return super.useForType(type) || type.isContainerType();
        }
    }
}
