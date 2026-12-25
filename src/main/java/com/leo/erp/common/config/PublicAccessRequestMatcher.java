package com.leo.erp.common.config;

import com.leo.erp.common.web.PublicAccess;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public class PublicAccessRequestMatcher implements RequestMatcher {

    private static final Pattern URI_TEMPLATE_PATTERN = Pattern.compile("\\{[^/]+}");

    private final RequestMatcher delegate;

    public PublicAccessRequestMatcher(
            @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping) {
        List<RequestMatcher> matchers = new ArrayList<>();
        // PathPatternRequestMatcher.withDefaults() 自动剥离 servlet context-path（如 /api），
        // 与 RequestMappingHandlerMapping 注册的应用内相对路径（如 /v2.0/...）一致。
        PathPatternRequestMatcher.Builder matcherBuilder = PathPatternRequestMatcher.withDefaults();
        handlerMapping.getHandlerMethods().forEach((mapping, handlerMethod) -> {
            if (!isPublicAccess(handlerMethod)) {
                return;
            }
            matchers.addAll(buildMatchers(mapping, matcherBuilder));
        });
        this.delegate = matchers.isEmpty()
                ? request -> false
                : new OrRequestMatcher(matchers);
    }

    private static boolean isPublicAccess(HandlerMethod handlerMethod) {
        if (AnnotatedElementUtils.hasAnnotation(handlerMethod.getMethod(), PublicAccess.class)) {
            return true;
        }
        return AnnotatedElementUtils.hasAnnotation(handlerMethod.getBeanType(), PublicAccess.class);
    }

    @Override
    public boolean matches(HttpServletRequest request) {
        return delegate.matches(request);
    }

    private List<RequestMatcher> buildMatchers(
            RequestMappingInfo mapping,
            PathPatternRequestMatcher.Builder matcherBuilder) {
        List<RequestMatcher> matchers = new ArrayList<>();
        Set<String> patterns = mapping.getPatternValues();
        Set<RequestMethod> methods = mapping.getMethodsCondition().getMethods();
        for (String pattern : patterns) {
            String normalizedPattern = normalizePattern(pattern);
            if (methods.isEmpty()) {
                matchers.add(matcherBuilder.matcher(normalizedPattern));
                continue;
            }
            for (RequestMethod method : methods) {
                matchers.add(matcherBuilder.matcher(HttpMethod.valueOf(method.name()), normalizedPattern));
            }
        }
        return matchers;
    }

    private String normalizePattern(String pattern) {
        String normalized = URI_TEMPLATE_PATTERN.matcher(pattern).replaceAll("*");
        return normalized.startsWith("/") ? normalized : "/" + normalized;
    }
}
