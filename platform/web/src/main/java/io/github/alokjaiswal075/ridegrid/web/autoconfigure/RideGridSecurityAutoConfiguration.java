package io.github.alokjaiswal075.ridegrid.web.autoconfigure;

import io.github.alokjaiswal075.ridegrid.web.security.CallerArgumentResolver;
import io.github.alokjaiswal075.ridegrid.web.security.InternalTokenFilter;
import io.github.alokjaiswal075.ridegrid.web.security.PathAwareBearerTokenResolver;
import io.github.alokjaiswal075.ridegrid.web.security.ProblemSecurityHandler;
import io.github.alokjaiswal075.ridegrid.web.security.RideGridJwt;
import io.github.alokjaiswal075.ridegrid.web.security.RideGridSecurityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Security every RideGrid servlet service gets by default. Two filter chains:
 *
 * <ol>
 *   <li>{@code /internal/**}: service-to-service calls, authenticated by {@code X-Internal-Token} only.</li>
 *   <li>Everything else: a stateless OAuth2 resource server. Tokens are RS256 JWTs from identity-service, checked
 *   against its JWKS. Health and info are public, as are the service's {@code ridegrid.security.public-paths}.
 *   Role rules live on the controllers as {@code @PreAuthorize}.</li>
 * </ol>
 *
 * <p>A service tunes this through {@code ridegrid.security.*}. To replace a chain, define a bean with the same name
 * ({@link #API_CHAIN} or {@link #INTERNAL_CHAIN}). Any other bean here backs off if the service defines one of the
 * same type, which is how identity-service supplies a decoder built from its own key.
 */
@AutoConfiguration(before = {
        ServletWebSecurityAutoConfiguration.class,
        UserDetailsServiceAutoConfiguration.class,
        OAuth2ResourceServerAutoConfiguration.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(RideGridSecurityProperties.class)
@EnableWebSecurity
@EnableMethodSecurity
public class RideGridSecurityAutoConfiguration {

    public static final String INTERNAL_CHAIN = "rideGridInternalSecurityFilterChain";
    public static final String API_CHAIN = "rideGridApiSecurityFilterChain";

    /** Open on every service: probes from Docker and, from P9, Prometheus scrapes inside the compose network. */
    public static final List<String> ALWAYS_PUBLIC =
            List.of("/actuator/health/**", "/actuator/info", "/actuator/prometheus", "/error");

    private static final Logger log = LoggerFactory.getLogger(RideGridSecurityAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    public JwtDecoder jwtDecoder(RideGridSecurityProperties properties) {
        return RideGridJwt.decoderFromJwkSetUri(properties.jwksUri(), properties.issuer());
    }

    @Bean
    @ConditionalOnMissingBean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        return RideGridJwt.authenticationConverter();
    }

    @Bean
    @ConditionalOnMissingBean
    public BearerTokenResolver bearerTokenResolver(RideGridSecurityProperties properties) {
        return new PathAwareBearerTokenResolver(properties.queryTokenPaths());
    }

    @Bean
    @ConditionalOnMissingBean
    public ProblemSecurityHandler problemSecurityHandler() {
        return new ProblemSecurityHandler();
    }

    @Bean(INTERNAL_CHAIN)
    @Order(1)
    @ConditionalOnMissingBean(name = INTERNAL_CHAIN)
    public SecurityFilterChain internalSecurityFilterChain(HttpSecurity http, RideGridSecurityProperties properties,
                                                           ProblemSecurityHandler problems) {
        if (!properties.hasInternalToken()) {
            log.warn("ridegrid.security.internal-token is not set, so every /internal/** call will get a 401");
        }
        stateless(http)
                .securityMatcher("/internal/**")
                .addFilterBefore(new InternalTokenFilter(properties.internalToken()),
                        AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(requests -> requests.anyRequest().hasRole(InternalTokenFilter.ROLE))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(problems).accessDeniedHandler(problems));
        return http.build();
    }

    @Bean(API_CHAIN)
    @Order(2)
    @ConditionalOnMissingBean(name = API_CHAIN)
    public SecurityFilterChain apiSecurityFilterChain(HttpSecurity http, RideGridSecurityProperties properties,
                                                      JwtDecoder decoder, JwtAuthenticationConverter converter,
                                                      BearerTokenResolver tokenResolver,
                                                      ProblemSecurityHandler problems) {
        stateless(http)
                .authorizeHttpRequests(requests -> {
                    requests.requestMatchers(ALWAYS_PUBLIC.toArray(String[]::new)).permitAll();
                    if (!properties.publicPaths().isEmpty()) {
                        requests.requestMatchers(properties.publicPaths().toArray(String[]::new)).permitAll();
                    }
                    requests.anyRequest().authenticated();
                })
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .bearerTokenResolver(tokenResolver)
                        .jwt(jwt -> jwt.decoder(decoder).jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(problems).accessDeniedHandler(problems));
        return http.build();
    }

    @Bean
    public WebMvcConfigurer callerArgumentResolverConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
                resolvers.add(new CallerArgumentResolver());
            }
        };
    }

    /** A token API: no sessions, no cookies (so no CSRF), no login or logout pages, no saved requests. */
    private static HttpSecurity stateless(HttpSecurity http) {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
    }
}
