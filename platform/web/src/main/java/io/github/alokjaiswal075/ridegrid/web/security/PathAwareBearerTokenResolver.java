package io.github.alokjaiswal075.ridegrid.web.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.util.List;

/**
 * Reads the bearer token from the {@code Authorization} header everywhere, and also from {@code ?access_token=} on the
 * few paths configured for it. A browser {@code EventSource} can't send headers, so the SSE stream needs the query
 * form, but allowing it everywhere would put tokens in more URLs and logs than necessary.
 */
public class PathAwareBearerTokenResolver implements BearerTokenResolver {

    private final DefaultBearerTokenResolver headerOnly = new DefaultBearerTokenResolver();
    private final DefaultBearerTokenResolver headerOrQuery = new DefaultBearerTokenResolver();
    private final List<RequestMatcher> queryTokenPaths;

    public PathAwareBearerTokenResolver(List<String> queryTokenPatterns) {
        headerOrQuery.setAllowUriQueryParameter(true);
        this.queryTokenPaths = queryTokenPatterns.stream()
                .<RequestMatcher>map(pattern -> PathPatternRequestMatcher.withDefaults().matcher(pattern))
                .toList();
    }

    @Override
    public String resolve(HttpServletRequest request) {
        boolean queryAllowed = queryTokenPaths.stream().anyMatch(matcher -> matcher.matches(request));
        return queryAllowed ? headerOrQuery.resolve(request) : headerOnly.resolve(request);
    }
}
