package io.github.alokjaiswal075.ridegrid.web.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Authenticates service-to-service calls on {@code /internal/**} by the shared {@code X-Internal-Token} header.
 *
 * <p>It only ever grants: a matching token makes the caller {@code ROLE_INTERNAL}. A missing or wrong token leaves the
 * request anonymous, and the filter chain's authorization rule then answers 401 in the usual way.
 * The comparison is constant-time, so response timing doesn't leak how much of a guess was right.
 */
public class InternalTokenFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Internal-Token";
    public static final String ROLE = "INTERNAL";
    public static final String PRINCIPAL = "internal-service";

    private final byte[] expected;
    private final SecurityContextHolderStrategy contexts = SecurityContextHolder.getContextHolderStrategy();

    /** @param expectedToken the configured token; null or blank means no call can ever match */
    public InternalTokenFilter(String expectedToken) {
        this.expected = expectedToken == null || expectedToken.isBlank()
                ? null
                : expectedToken.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String presented = request.getHeader(HEADER);
        if (expected != null && presented != null
                && MessageDigest.isEqual(expected, presented.getBytes(StandardCharsets.UTF_8))) {
            var authentication = new PreAuthenticatedAuthenticationToken(PRINCIPAL, null,
                    AuthorityUtils.createAuthorityList("ROLE_" + ROLE));
            SecurityContext context = contexts.createEmptyContext();
            context.setAuthentication(authentication);
            contexts.setContext(context);
        }
        chain.doFilter(request, response);
    }
}
