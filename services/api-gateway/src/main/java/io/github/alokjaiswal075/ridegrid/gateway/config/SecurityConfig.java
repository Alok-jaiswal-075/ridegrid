package io.github.alokjaiswal075.ridegrid.gateway.config;

import io.github.alokjaiswal075.ridegrid.security.RideGridJwt;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.web.server.authentication.ServerBearerTokenAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.web.server.WebFilter;

/**
 * The gateway checks every token before routing: signature against identity-service's JWKS, expiry, issuer, and the
 * same claim rules as the services (ridegrid-security). The token is then forwarded unchanged, and each service
 * checks it again (defense in depth).
 */
@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
@EnableConfigurationProperties(GatewaySecurityProperties.class)
public class SecurityConfig {

    /** A browser EventSource can't set headers, so only the SSE stream may carry the token in the query string. */
    static final String QUERY_TOKEN_PATH = "/api/notifications/stream";

    /** Actuator paths are only served on the unpublished management port, for health checks and Prometheus. */
    static final String[] PUBLIC_PATHS = {"/api/auth/**", "/.well-known/**", "/actuator/health/**", "/actuator/info",
        "/actuator/prometheus"};

    @Bean
    public ReactiveJwtDecoder jwtDecoder(GatewaySecurityProperties properties) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(properties.jwksUri())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(RideGridJwt.validator(properties.issuer()));
        return decoder;
    }

    @Bean
    public WebFilter requestIdFilter() {
        return new RequestIdFilter();
    }

    @Bean
    public WebFilter internalPathBlocker() {
        return new InternalPathBlocker();
    }

    @Bean
    public GatewayErrorHandler gatewayErrorHandler() {
        return new GatewayErrorHandler();
    }

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, ReactiveJwtDecoder decoder) {
        ServerAuthenticationEntryPoint unauthorized = (exchange, failure) -> {
            exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            return failure instanceof InvalidBearerTokenException
                    ? GatewayProblems.write(exchange, HttpStatus.UNAUTHORIZED, "INVALID_TOKEN",
                            "The access token is invalid or has expired.")
                    : GatewayProblems.write(exchange, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                            "This endpoint needs authentication.");
        };
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(PUBLIC_PATHS).permitAll()
                        .anyExchange().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .bearerTokenConverter(bearerTokenConverter())
                        .jwt(jwt -> jwt.jwtDecoder(decoder))
                        .authenticationEntryPoint(unauthorized))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized))
                .build();
    }

    private static ServerAuthenticationConverter bearerTokenConverter() {
        var headerOnly = new ServerBearerTokenAuthenticationConverter();
        var headerOrQuery = new ServerBearerTokenAuthenticationConverter();
        headerOrQuery.setAllowUriQueryParameter(true);
        return exchange -> QUERY_TOKEN_PATH.equals(exchange.getRequest().getPath().value())
                ? headerOrQuery.convert(exchange)
                : headerOnly.convert(exchange);
    }
}
