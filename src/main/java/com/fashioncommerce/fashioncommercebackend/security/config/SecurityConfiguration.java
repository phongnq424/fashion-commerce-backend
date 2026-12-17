package com.fashioncommerce.fashioncommercebackend.security.config;

import com.fashioncommerce.fashioncommercebackend.security.exception.SecurityErrorHandler;
import com.fashioncommerce.fashioncommercebackend.security.jwt.RevokedAccessTokenRepository;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.filter.CorsFilter;

import java.util.List;
import java.util.UUID;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfiguration {
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityErrorHandler errors,
                                           RevokedAccessTokenRepository revokedAccessTokens,
                                           CorsConfigurationSource corsConfigurationSource) throws Exception {
        CorsFilter corsFilter = new CorsFilter(corsConfigurationSource);
        DefaultCorsProcessor processor = new DefaultCorsProcessor() {
            @Override protected void rejectRequest(ServerHttpResponse response) { response.setStatusCode(HttpStatus.FORBIDDEN); }
        };
        corsFilter.setCorsProcessor((configuration, request, response) -> {
            boolean allowed = processor.processRequest(configuration, request, response);
            if (!allowed) errors.handle(request, response, new AccessDeniedException("Origin denied"));
            return allowed;
        });
        return http
                .csrf(csrf -> csrf.disable()) // Only Authorization-header bearer tokens; no cookie authentication.
                .cors(cors -> cors.disable())
                .addFilterBefore(corsFilter, CsrfFilter.class)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .authorizeHttpRequests(requests -> requests
                        // Internal error dispatch must preserve the original API error instead of replacing it with a 401.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/register/otp",
                                "/api/v1/auth/register/verify",
                                "/api/v1/auth/password-reset/otp", "/api/v1/auth/password-reset/verify",
                                "/api/v1/auth/password-reset",
                                "/api/v1/auth/login", "/api/v1/auth/refresh").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/catalog/**", "/api/v1/products", "/api/v1/products/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/shops/*/public", "/api/v1/shops/*/reviews").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/shipping/webhooks/ghn-staging").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                .oauth2ResourceServer(resource -> resource
                        .authenticationEntryPoint(errors).accessDeniedHandler(errors)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(token -> {
                            UUID userId = UUID.fromString(token.getSubject());
                            UUID tokenId = UUID.fromString(token.getId());
                            if (!revokedAccessTokens.isAuthenticationValid(tokenId, userId)) {
                                throw new OAuth2AuthenticationException("invalid_token");
                            }
                            return new JwtAuthenticationToken(token, List.of(), token.getSubject());
                        })))
                .build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(SecurityProperties properties) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(properties.corsOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Device-Label"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }
}
